package fr.matournee.alpha

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalTime
import kotlin.math.*

internal data class PendingPoint(val token: Long, val candidate: Candidate, val loadingAddress: Boolean, val purpose: String = "stop")
internal data class PlannerUi(
    val pending: PendingPoint? = null,
    val saving: Boolean = false,
    val selectedId: Long? = null,
    val notice: String? = null,
    val completedTour:Boolean=false,
    val returnPending:Boolean=false,
    val rememberedEntranceId:Long?=null,
    val searching: Boolean = false,
    val results: List<Candidate> = emptyList(),
    val searchError: String? = null,
    val plan: PlannedTour? = null,
    val navigationForecast:NavigationForecast?=null,
    val optimizing: String? = null,
    val preparing:Boolean=false,
    val preparedCount:Int=0,
    val preparationHint:String?=null,
    val planningOrigin: GpsFix? = null,
    val committing: Boolean = false,
    val departure: Candidate? = null,
    val end: Candidate? = null,
    val picking: String = "stop",
    val defaultService: Int = 2,
    val postcodeFilter: String = "",
    val guidance: Guidance? = null,
    val lastMark: Long? = null,
    val processing: Boolean = false,
    val muted: Boolean = true,
    val zones: List<List<GeoPoint>> = emptyList(),
    val drawing: List<GeoPoint>? = null,
    val editingZone:Int?=null,
    val favorites: List<Candidate> = emptyList()
)
internal data class AccountUi(val email:String?=null,val verifiedPending:String?=null,val busy:Boolean=false,val ready:Boolean=false,val message:String="",val checkedAt:Long=0,val auto:Boolean=false,val firstName:String="")
internal class PlannerViewModel(app: Application) : AndroidViewModel(app) {
    private val eta=AdaptiveEta()
    private val account=NativeAccount.saved(app)
    private val storeScope=account?.let{sha256(it.uid)}?:"guest"
    private val dao = HentDatabase.get(app,storeScope).stops()
    private val prefs = CloudSettings.prefs(app,storeScope)
    private val cloud=account?.let{NativeCloud(app,it.uid)}
    private val _account=MutableStateFlow(AccountUi(email=account?.email,auto=prefs.getBoolean("autoCloud",false),firstName=prefs.getString("firstName","").orEmpty()))
    val accountUi=_account.asStateFlow()
    private var pendingSession:NativeSession?=null
    private var lastEmailSent=0L
    private var accountJob:Job?=null
    val stops = dao.observe().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val history = dao.history().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private fun savedPoint(key:String):Candidate? {
        val s=prefs.getString(key,null)?:return null
        return runCatching { val j=org.json.JSONObject(s);val p=GeoPoint(j.getDouble("lat"),j.getDouble("lon"));if(p.valid)Candidate(p,j.optString("label",p.label()))else null }.getOrNull()
    }
    private fun savePoint(key:String,p:Candidate?) {
        val e=prefs.edit()
        if(p==null)e.remove(key)else e.putString(key,org.json.JSONObject().put("lat",p.point.latitude).put("lon",p.point.longitude).put("label",p.name).toString())
        e.apply()
    }
    private fun savedZones():List<List<GeoPoint>> = runCatching {
        val a=org.json.JSONArray(prefs.getString("zones","[]"))
        (0 until minOf(a.length(),12)).mapNotNull{ i->
            val row=a.getJSONArray(i);val poly=(0 until minOf(row.length(),160)).map{j->val p=row.getJSONArray(j);GeoPoint(p.getDouble(0),p.getDouble(1))}
            poly.takeIf(ZoneMath::valid)
        }
    }.getOrDefault(emptyList())
    private fun saveZones(zones:List<List<GeoPoint>>){
        val a=org.json.JSONArray();zones.forEach{poly->val row=org.json.JSONArray();poly.forEach{row.put(org.json.JSONArray().put(it.latitude).put(it.longitude))};a.put(row)}
        prefs.edit().putString("zones",a.toString()).apply()
    }
    private val _ui = MutableStateFlow(PlannerUi(departure=savedPoint("departure"),end=savedPoint("end"),returnPending=prefs.getBoolean("returnPending",false)&&savedPoint("end")!=null,
        defaultService=prefs.getInt("defaultService",2).coerceIn(0,180),postcodeFilter=prefs.getString("postcodeFilter","").orEmpty(),muted=prefs.getBoolean("muted",true),zones=savedZones(),favorites=runCatching{LocalPlaces.decode(org.json.JSONArray(prefs.getString("favorites","[]")))}.getOrDefault(emptyList())))
    val ui = _ui.asStateFlow()
    private val _appearance=MutableStateFlow(HentPalette.normalize(prefs.getString("appearanceTheme","auto")))
    val appearance=_appearance.asStateFlow()
    private val _display=MutableStateFlow(DeliveryPrefs(
        showProcessed=prefs.getBoolean("showProcessed",true),
        labels=prefs.getString("mapLabels","auto")?.takeIf{it in listOf("auto","names","numbers-only")}?: "auto",
        defaultColor=prefs.getString("defaultColor",DELIVERY_GREEN)?.takeIf{it in STOP_COLORS}?:DELIVERY_GREEN,
        flat=prefs.getBoolean("mapFlat",true),speedLimit=prefs.getBoolean("speedLimit",false),arrivalMode=prefs.getBoolean("arrivalMode",true)
    ))
    val display=_display.asStateFlow()
    fun display(value:DeliveryPrefs){
        if(value.labels !in listOf("auto","names","numbers-only")||value.defaultColor !in STOP_COLORS)return
        prefs.edit().putBoolean("showProcessed",value.showProcessed).putString("mapLabels",value.labels)
            .putString("defaultColor",value.defaultColor).putBoolean("mapFlat",value.flat).putBoolean("speedLimit",value.speedLimit).putBoolean("arrivalMode",value.arrivalMode).apply()
        _display.value=value
        saveVisual()
        if(!value.speedLimit)clearLimit()
    }
    fun appearance(key:String){
        val value=HentPalette.normalize(key)
        prefs.edit().putString("appearanceTheme",value).apply()
        _appearance.value=value
        saveVisual()
    }
    private fun saveVisual(){prefs.edit().putString("visualSettings",VisualSettings(_appearance.value,_display.value).encode().toString()).apply()}
    fun moveStop(id:Long,delta:Int){
        if(_ui.value.guidance!=null||_ui.value.optimizing!=null||delta !in listOf(-1,1))return
        write(true){
            val order=dao.snapshot().filter{it.status=="pending"}.map{it.id}
            val index=order.indexOf(id);val destination=index+delta
            if(index>=0&&destination in order.indices){
                val next=order.toMutableList();next.add(destination,next.removeAt(index));dao.setManualOrder(order,next)
            }
        }
    }
    fun moveStopTo(id:Long,target:Long){
        if(_ui.value.guidance!=null||_ui.value.optimizing!=null||id==target)return
        write(true){
            val order=dao.snapshot().filter{it.status=="pending"}.map{it.id}
            val next=ManualOrder.move(order,id,target)
            if(next!=order)dao.setManualOrder(order,next)
        }
    }
    fun putFirst(id:Long){
        if(_ui.value.guidance!=null||_ui.value.optimizing!=null)return
        write(true){
            val order=dao.snapshot().filter{it.status=="pending"}.map{it.id}
            if(id in order&&order.firstOrNull()!=id)dao.setManualOrder(order,listOf(id)+order.filter{it!=id})
        }
    }
    fun goNow(id:Long,fix:GpsFix?){
        val current=_ui.value
        if(current.optimizing!=null||current.processing||current.committing||current.saving||current.guidance==null)return
        val f=recent(latestFix)?:recent(fix)
        if(f==null){_ui.update{it.copy(notice="Attends une position GPS précise avant de lancer le guidage.")};return}
        _ui.update{it.copy(processing=true)}
        viewModelScope.launch{
            try{
                val target=writes.withLock{
                    val order=dao.snapshot().filter{it.status=="pending"}
                    val stop=order.firstOrNull{it.id==id}?:return@withLock null
                    val ids=order.map{it.id}
                    if(ids.firstOrNull()!=id)dao.setManualOrder(ids,listOf(id)+ids.filter{it!=id})
                    stop
                }?:return@launch
                invalidatePlan();setReturnPending(false)
                _ui.update{it.copy(selectedId=null,guidance=Guidance(target.id))}
                val fresh=recent(latestFix)?:recent(f)
                if(fresh!=null)loadLeg(target,fresh)
                else _ui.update{it.copy(guidance=it.guidance?.copy(busy=false,message="Actualisation GPS…"))}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){_ui.update{it.copy(notice="Impossible de modifier l’ordre des arrêts.")}}
            finally{_ui.update{it.copy(processing=false)}}
        }
    }
    fun reuseArchive(id:Long,archiveCurrent:Boolean=false){
        if(_ui.value.guidance!=null||_ui.value.optimizing!=null||_ui.value.committing)return
        if(_ui.value.processing)return
        _ui.update{it.copy(processing=true)};invalidatePlan()
        viewModelScope.launch{
            var restored=false
            try{
                val ids=writes.withLock{dao.reuseArchive(id,archiveCurrent);dao.snapshot().map{it.id}}
                setReturnPending(false)
                saveZones(emptyList());_ui.update{it.copy(zones=emptyList(),drawing=null,editingZone=null,lastMark=null,selectedId=null,notice=null)}
                // Wait for Room's observable list to reflect the committed transaction.
                withTimeoutOrNull(2500L){stops.first{rows->rows.map{it.id}==ids}}
                restored=true
            }
            catch(e:CancellationException){throw e}
            catch(e:Exception){_ui.update{it.copy(notice=e.message?.takeIf{it.length<150}?:"Impossible de reprendre cette tournée. Les données sont conservées.")}}
            finally{
                _ui.update{it.copy(processing=false)}
                if(restored)prepareLoadedTour()else startPreparation()
            }
        }
    }
    fun changeStopStatus(id:Long,status:String){
        if(_ui.value.guidance!=null||_ui.value.optimizing!=null||status !in listOf("pending","delivered","absent"))return
        write(true){if(status=="pending"){dao.undo(id);setReturnPending(false)}else dao.mark(id,status)}
    }

    private var pointToken = 0L
    private var reverseJob: Job? = null
    private var searchJob: Job? = null
    private var searchToken = 0L
    private var optimizationJob: Job? = null
    private val tourCache=TourRoadCache({SystemClock.elapsedRealtime()})
    private val preparationBudget=PreparationBudget({SystemClock.elapsedRealtime()})
    private var preparationJob:Job?=null
    private var preparationGeneration=0L
    private val preparationEpoch=PreparationEpoch()
    private data class ActivePreparation(val input:TourInput,val epoch:Long,
        val completion:CompletableDeferred<TourSolution?> = CompletableDeferred(),
        val promoted:java.util.concurrent.atomic.AtomicBoolean = java.util.concurrent.atomic.AtomicBoolean(false),
        val remainingRequests:java.util.concurrent.atomic.AtomicInteger = java.util.concurrent.atomic.AtomicInteger())
    private var activePreparation:ActivePreparation?=null
    private var plannerVisible=false
    private var prepared:TourSolution?=null
    private var lastPrepAttempt=0L
    private var lastPrepInput:TourInput?=null
    private var prepRetryAfter=0L
    private var prepServerLimited=false
    private var prepFailures=0
    private var loadedPreparation=true
    fun plannerVisible(value:Boolean){
        plannerVisible=value
        if(value)startPreparation()else stopPreparation()
    }
    private fun stopPreparation(){
        ++preparationGeneration
        preparationEpoch.changed()
        activePreparation?.completion?.complete(null);activePreparation=null
        preparationJob?.cancel();preparationJob=null
        _ui.update{it.copy(preparing=false,preparedCount=0,preparationHint=null)}
    }
    private fun prepareLoadedTour(){
        stopPreparation()
        // Loaded tours start straight away; provider backoff is retained.
        loadedPreparation=true;lastPrepInput=null;lastPrepAttempt=0L
        startPreparation()
    }
    private fun startPreparation(){
        if(!plannerVisible||_ui.value.guidance!=null||_ui.value.plan!=null||preparationJob?.isActive==true)return
        val generation=++preparationGeneration
        preparationJob=viewModelScope.launch{
            var observed:TourInput?=null;var changedAt=0L
            while(isActive){
                delay(250)
                val state=_ui.value
                if(!_account.value.ready||state.guidance!=null||state.plan!=null||state.optimizing!=null||state.processing||state.saving||state.committing||_account.value.busy)continue
                val rows=stops.value.filter{it.status=="pending"}
                if(rows.isEmpty()){
                    _ui.update{it.copy(preparedCount=0,preparationHint=null)}
                    continue
                }
                val sample=recent(latestFix)
                val actualOrigin=state.departure?.point?:sample?.point
                // With no accurate fix, precompute the links between clients
                // from the first recorded stop. This is never a confirmed GPS
                // departure and must be checked before manual validation.
                val origin=state.departure?.point?:prepared?.input?.origin?.takeIf{sample!=null&&PreparedDeparturePolicy.sameStationarySpot(it,sample,fixAge(sample))}
                    ?:actualOrigin?:rows.first().point
                val input=tourInput(rows,state,origin);val now=SystemClock.elapsedRealtime()
                if(observed?.sameStops(input)!=true||observed?.origin?.let{distanceMeters(it,origin)>35}!=false){observed=input;changedAt=now}
                if(actualOrigin!=null&&PreparedDeparturePolicy.reusableInput(prepared,tourInput(rows,state,actualOrigin),minuteNow(),now,sample,sample?.let(::fixAge)?:Long.MAX_VALUE,state.departure==null)!=null){
                    _ui.update{it.copy(preparedCount=input.ids.size,preparationHint="Tournée préparée")}
                    continue
                }
                if(actualOrigin==null&&prepared?.let{it.fullyCompared&&it.reusableFor(input,minuteNow(),now)}==true){
                    _ui.update{it.copy(preparedCount=0,preparationHint="Clients préparés · départ GPS à vérifier")}
                    continue
                }
                val decision=PreparationLaunchPolicy.decide(loadedPreparation,lastPrepInput?.sameStops(input)==true&&lastPrepInput?.origin==input.origin,
                    lastPrepAttempt,changedAt,now,prepRetryAfter,preparationBudget.available())
                if(decision!=PreparationLaunchPolicy.Decision.START){
                    val hint=when(decision){
                        PreparationLaunchPolicy.Decision.NETWORK_LIMIT->{
                            val seconds=((preparationBudget.untilAvailableMs()+999)/1000).coerceAtLeast(1)
                            "Préparation · prochain lot dans ${seconds} s"
                        }
                        PreparationLaunchPolicy.Decision.RETRY->if(prepServerLimited)"Serveur routier temporairement limité · reprise automatique"else"Préparation · nouvelle tentative en attente"
                        else->"Préparation de la tournée…"
                    }
                    _ui.update{it.copy(preparedCount=0,preparationHint=hint)}
                    continue
                }
                lastPrepInput=input;lastPrepAttempt=now
                val pass=ActivePreparation(input,preparationEpoch.current())
                activePreparation=pass
                val limit=PreparationLaunchPolicy.batchLimit(true)
                var used=0
                var finished:TourSolution?=null
                _ui.update{it.copy(preparing=true,preparedCount=0,preparationHint="Préparation de la tournée…")}
                fun checkCurrent(){
                    preparationEpoch.check(pass.epoch)
                    // Room may publish a committed edit slightly after the
                    // UI operation. Never fetch the next obsolete portion.
                    val currentRows=stops.value.filter{it.status=="pending"}
                    val currentState=_ui.value
                    if(!input.sameStops(tourInput(currentRows,currentState,input.origin))||currentState.processing||currentState.saving)
                        throw PreparationObsolete()
                }
                try{
                    val solution=calculateTour(input,rows,minuteNow(),true,{
                        checkCurrent()
                        if(pass.promoted.get())pass.remainingRequests.incrementAndGet()
                        else{
                            if(used>=limit||!preparationBudget.take())throw PreparationPaused()
                            used++
                        }
                    },checkpoint={preparationEpoch.check(pass.epoch)}){message->
                        checkCurrent()
                        if(generation==preparationGeneration)_ui.update{
                            if(pass.promoted.get()&&it.optimizing!=null)it.copy(optimizing=message)
                            else it.copy(preparationHint=message.replace("Optimisation en cours","Préparation"))
                        }
                    }
                    checkCurrent()
                    prepServerLimited=false;prepFailures=0
                    if(generation==preparationGeneration){
                        prepared=solution;finished=solution
                        val live=recent(latestFix)
                        val currentOrigin=_ui.value.departure?.point?:live?.point
                        val ready=currentOrigin!=null&&PreparedDeparturePolicy.reusableInput(solution,tourInput(rows,_ui.value,currentOrigin),minuteNow(),SystemClock.elapsedRealtime(),
                            live,live?.let(::fixAge)?:Long.MAX_VALUE,_ui.value.departure==null)!=null
                        _ui.update{it.copy(preparedCount=if(ready)input.ids.size else 0,
                            preparationHint=if(ready)"Tournée préparée"else if(solution.fullyCompared)"Clients préparés · départ à vérifier"else"Préparation partielle · suite en cours")}
                    }
                }catch(e:CancellationException){throw e}
                catch(_:PreparationObsolete){if(generation==preparationGeneration)_ui.update{it.copy(preparationHint="Préparation · liste actualisée")}}
                catch(_:PreparationPaused){if(generation==preparationGeneration)_ui.update{it.copy(preparationHint="Préparation partielle · suite en cours")}}
                catch(e:Exception){if(generation==preparationGeneration){
                    prepFailures++
                    prepRetryAfter=maxOf(SystemClock.elapsedRealtime()+PreparationLaunchPolicy.retryDelay(prepFailures),(e as? RoutingFailure)?.retryAtElapsed?:0L)
                    prepServerLimited=e is RoutingFailure&&e.status==429
                    _ui.update{it.copy(preparationHint=if(prepServerLimited)"Serveur routier temporairement limité · reprise automatique"else"Préparation · nouvelle tentative en attente")}}}
                finally{
                    pass.completion.complete(finished)
                    if(activePreparation===pass)activePreparation=null
                    if(generation==preparationGeneration)_ui.update{it.copy(preparing=false)}
                }
            }
        }
    }
    private fun minuteNow()=LocalTime.now().let{it.hour*60.0+it.minute+it.second/60.0}
    private fun tourInput(rows:List<StopEntity>,state:PlannerUi,origin:GeoPoint)=TourInput(rows.map{it.id},
        rows.map{WorkStop(it.point,it.fromMinute,it.toMinute,it.serviceMinutes?:state.defaultService,it.lunchClosed,it.priority,ZoneMath.group(state.zones,it.point))},
        origin,state.end?.point)
    /** Identical planning logic for speculative and explicit optimization; never
     * write to the database until the explicit request has been validated. */
    private suspend fun calculateTour(input:TourInput,rows:List<StopEntity>,depart:Double,preparing:Boolean,
        beforeFetch:()->Unit={},checkpoint:()->Unit={},progress:(String)->Unit):TourSolution{
        val points=input.points;val work=input.work;val returnIndex=input.returnIndex
        val now=SystemClock.elapsedRealtime()
        val previousAny=prepared
        val previous=previousAny?.takeIf{it.reusableFor(input,depart,now)}
        checkpoint()
        suspend fun verify(order:List<Int>):Pair<RoadRoute,Schedule>{
            val route=try{
                Routing.tour(listOf(input.origin)+order.map{work[it].point}+listOfNotNull(input.end),tourCache,preparing,beforeFetch,progress)
            }catch(e:RoutingFailure){
                val edge=e.legIndex?:throw e
                val labels=listOf("Départ")+order.map{rows[it].label}+listOfNotNull(input.end?.let{"Arrivée"})
                val before=labels.getOrNull(edge)?.take(42)?:"Départ";val after=labels.getOrNull(edge+1)?.take(42)?:"Arrivée"
                throw RoutingFailure("Trajet introuvable : $before → $after. Vérifie ces points sur la carte.",e.status,e.canSplit,edge)
            }
            return route to TourEngine.evaluate(order,Routing.verifiedMatrix(order,route,points.size,returnIndex),work,depart,returnIndex)
        }
        // A completed preparation for the exact departure and inputs can be
        // reused without network or database changes. Re-evaluate the clock.
        fun evaluate(order:List<Int>,route:RoadRoute)=TourEngine.evaluate(order,Routing.verifiedMatrix(order,route,points.size,returnIndex),work,depart,returnIndex)
        if(previous?.fullyCompared==true&&previous.input.origin==input.origin){
            val current=evaluate(previous.order,previous.route)
            val competitor=previous.otherOrder?.let{o->previous.otherRoute?.let{r->evaluate(o,r)}}
            if(competitor!=null&&TourEngine.better(competitor,current)){
                return TourSolution(input,previous.otherOrder!!,previous.otherRoute!!,competitor,depart,previous.at,previous.route,current,previous.order)
            }
            return previous.copy(input=input,schedule=current,departure=depart,otherSchedule=competitor)
        }
        val raw=withContext(Dispatchers.Default){Routing.estimateMatrix(points).minutes}
        val estimate=withContext(Dispatchers.Default){tourCache.measured(points)?.let{TourEngine.refineEstimates(raw,it)}?:raw}
        progress("Recherche d’un ordre de passage…")
        // If only the GPS origin moved, keep the already optimized client
        // sequence and revalidate the changed starting portion.
        if(previous?.fullyCompared==true){
            val result=try{verify(previous.order)}catch(e:RoutingFailure){if(e.legIndex==null)throw e;null}
            if(result!=null&&result.second.feasible&&result.second.lateCount<=previous.schedule.lateCount&&result.second.lateMinutes<=previous.schedule.lateMinutes+1)
                return TourSolution(input,previous.order,result.first,result.second,depart,now)
        }
        val proposed=withContext(Dispatchers.Default){
            val context=currentCoroutineContext()
            TourEngine.optimize(estimate,work,depart,returnIndex,preferred=previous?.order?:IncrementalOrder.preferred(previousAny,input,estimate,depart)){context.ensureActive();checkpoint()}
        }
        val baseline=work.indices.sortedBy{TourEngine.rank(work[it])}
        var failure:RoutingFailure?=null
        val proposal=try{verify(proposed)}catch(e:RoutingFailure){if(e.legIndex==null||proposed==baseline)throw e;failure=e;null}
        val alternativeOrder=if(proposal==null)baseline else withContext(Dispatchers.Default){
            val context=currentCoroutineContext()
            val measured=tourCache.measured(points)?:Routing.verifiedMatrix(proposed,proposal.first,points.size,returnIndex)
            val refined=TourEngine.refineEstimates(raw,measured)
            val candidate=TourEngine.optimize(refined,work,depart,returnIndex,preferred=proposed){context.ensureActive();checkpoint()}
            val predicted=TourEngine.evaluate(candidate,refined,work,depart,returnIndex,false)
            val before=TourEngine.evaluate(proposed,refined,work,depart,returnIndex,false)
            val material=predicted.lateCount<before.lateCount||predicted.lateMinutes+1<before.lateMinutes||
                (before.end-predicted.end)>=maxOf(1.0,before.drive*.04)
            when{
                candidate!=proposed&&TourEngine.better(predicted,before)&&material->candidate
                proposal.second.lateCount>0&&baseline!=proposed->baseline
                else->null
            }
        }
        var fullyCompared=true
        val alternative=if(alternativeOrder!=null&&alternativeOrder!=proposed){
            progress("Vérification d’un ordre routier alternatif…")
            try{verify(alternativeOrder)}catch(e:CancellationException){throw e}catch(e:PreparationObsolete){throw e}catch(e:PreparationPaused){
                // If the first order is fully measured, preserve it as partial
                // instead of throwing away that solution when the optional
                // comparison runs out of the speculative allowance.
                if(proposal==null)throw e
                fullyCompared=false
                null
            }catch(e:RoutingFailure){
                if(preparing&&e.status==429)throw e
                if(proposal==null)throw e
                fullyCompared=false
                null
            }catch(e:Exception){
                if(proposal==null)throw e
                fullyCompared=false
                null
            }
        }else null
        val useAlternative=alternative!=null&&(proposal==null||TourEngine.better(alternative.second,proposal.second))
        val chosen=if(useAlternative)alternative!! else proposal?:throw(failure?:RoutingFailure("Aucun ordre routier complet disponible."))
        val order=if(useAlternative)alternativeOrder!! else proposed
        val other=if(useAlternative)proposal else alternative
        check(chosen.second.feasible)
        return TourSolution(input,order,chosen.first,chosen.second,depart,SystemClock.elapsedRealtime(),other?.first,other?.second,
            if(other==null)null else if(useAlternative)proposed else alternativeOrder,fullyCompared)
    }
    private val returnArrival=ReturnArrival()
    private fun setReturnPending(value:Boolean){
        prefs.edit().putBoolean("returnPending",value).apply()
        _ui.update{it.copy(returnPending=value)}
    }
    private fun completeTour(){
        setReturnPending(false)
        stopNavigation()
        _ui.update{it.copy(completedTour=true)}
    }
    private fun confirmReturn(g:Guidance,fix:GpsFix,progress:Progress?):Boolean{
        val destination=g.returnDestination?.point?:return false
        if(_ui.value.processing||!g.isReturn||!returnArrival.accept(fix,destination,progress,g.route!=null,fixAge(fix)))return false
        completeTour()
        return true
    }
    private var routeJob: Job? = null
    private var trafficJob:Job?=null
    private var lastTrafficRequest=0L
    private var trafficDay=java.time.LocalDate.now()
    private var trafficRequests=0
    private var manualRoute=false
    private var entryMemory=EntranceMemory.decode(prefs.getString("entranceMemory","[]").orEmpty())
    fun rememberEntrance(){
        val g=_ui.value.guidance?:return
        val stop=stops.value.firstOrNull{it.id==g.targetId&&it.status=="pending"}?:return
        val fix=recent(latestFix)?:return
        if(!EntranceMemory.canRemember(fix,stop.point,fixAge(fix)))return
        entryMemory=EntranceMemory.save(entryMemory,stop,fix.point)
        prefs.edit().putString("entranceMemory",EntranceMemory.encode(entryMemory)).apply()
        _ui.update{it.copy(rememberedEntranceId=stop.id)}
    }
    private fun refreshTraffic(g:Guidance,fix:GpsFix,p:Progress){
        val now=SystemClock.elapsedRealtime();val today=java.time.LocalDate.now()
        if(today!=trafficDay){trafficDay=today;trafficRequests=0}
        if(trafficJob?.isActive==true||manualRoute||g.route?.engine!="tomtom"||
            !TrafficRefreshPolicy.shouldRequest(now-lastTrafficRequest,trafficRequests,p,fix))return
        val destination=g.destination(stops.value)?:return
        val token=routeToken;lastTrafficRequest=now;trafficRequests++
        trafficJob=viewModelScope.launch{
            try{
                val reply=TomTomRelay.routes(fix.point,destination)
                val route=reply.routes.firstOrNull()?:return@launch
                val active=_ui.value.guidance?:return@launch
                val fresh=recent(latestFix)?:return@launch
                if(token!=routeToken||active.session!=g.session||active.route!==g.route||manualRoute||
                    active.busy||active.progress?.toNext?.let{it<260}!=false||distanceMeters(fix.point,fresh.point)>220)return@launch
                val nextTracker=withContext(Dispatchers.Default){RouteTracker(route)}
                if(token!=routeToken||manualRoute||_ui.value.guidance?.route!==g.route)return@launch
                val matched=nextTracker.project(fresh.point,null,heading=fresh.bearing?.toDouble())
                if(!TrafficRefreshPolicy.accept(fresh,matched))return@launch
                tracker=nextTracker;lastAlong=matched.along;eta.reset();offRoute=0;offRouteSince=0
                _ui.update{it.copy(guidance=it.guidance?.copy(routes=RouteChoice.visible(reply.routes),selected=0,progress=matched,
                    speedLimit=null,estimatedSeconds=null,message="GPS actif",trafficUpdatedAt=System.currentTimeMillis()))}
                onFix(fresh)
            }catch(e:CancellationException){throw e}catch(_:Exception){/* Keep the active road route on failure. */}
        }
    }
    private var routeToken=0L
    private var revision=0L
    private var latestFix:GpsFix?=null
    private var tracker:RouteTracker?=null
    private var offRoute=0
    private var offRouteSince=0L
    private var lastAlong: Double?=null
    private var lastRequestAt=0L
    private val limits=RoadLimits()
    private var limitJob:Job?=null
    private var limitCandidate:Int?=null
    private var limitHits=0
    private var limitPoint:GeoPoint?=null
    private fun clearLimit(){
        limitJob?.cancel();limitJob=null;limitCandidate=null;limitHits=0;limitPoint=null
        if(_ui.value.guidance?.speedLimit!=null)_ui.update{it.copy(guidance=it.guidance?.copy(speedLimit=null))}
    }
    private fun updateLimit(fix:GpsFix,p:Progress,g:Guidance){
        if(!_display.value.speedLimit||fix.accuracy>18||fix.bearing==null||p.cross>12||p.routeBearing==null){clearLimit();return}
        if(g.route?.engine=="tomtom"){
            limitJob?.cancel();limitJob=null
            val limit=g.route?.speedAt(p.along)
            _ui.update{it.copy(guidance=it.guidance?.copy(speedLimit=limit))}
            return
        }
        if(limitPoint?.let{distanceMeters(it,fix.point)>25}!=false&&_ui.value.guidance?.speedLimit!=null)_ui.update{it.copy(guidance=it.guidance?.copy(speedLimit=null))}
        if(limitJob?.isActive==true)return
        limitJob=viewModelScope.launch{
            val found=limits.lookup(fix,p)
            val current=_ui.value.guidance;val fresh=recent(latestFix)
            if(current?.session!=g.session||current.selected!=g.selected||current.progress==null||!_display.value.speedLimit||fresh==null||distanceMeters(fix.point,fresh.point)>35){limitCandidate=null;limitHits=0;_ui.update{it.copy(guidance=it.guidance?.copy(speedLimit=null))};return@launch}
            if(found==null){limitCandidate=null;limitHits=0}
            else if(limitCandidate==found)limitHits++ else{limitCandidate=found;limitHits=1}
            limitPoint=if(found!=null&&limitHits>=2)fix.point else null
            _ui.update{it.copy(guidance=it.guidance?.copy(speedLimit=found?.takeIf{limitHits>=2}))}
        }
    }
    private val writes = Mutex()
    init {
        TomTomRelay.initialize(app,account?.uid)
        Geocoding.initialize(app)
        viewModelScope.launch(Dispatchers.IO){delay(1000);LocalPoiIndex.count(app)}
        viewModelScope.launch{
            try{writes.withLock{recoverCloudSettings()};_account.update{it.copy(ready=true)};prepareLoadedTour()}catch(e:Exception){_account.update{it.copy(message="Récupération des réglages en attente. Redémarre Hent Mat; les données sont conservées.")}}
            while(isActive){delay(45000);if(_account.value.ready&&_account.value.auto&&cloud!=null&&!_account.value.busy&&_ui.value.guidance==null&&!_ui.value.processing&&!_ui.value.saving&&!_ui.value.committing)syncCloud(false)}
        }
    }
    private fun refreshCloudSettings(s:CloudSettings){
        invalidatePlan();_ui.update{it.copy(departure=s.departure,end=s.end,defaultService=s.service,postcodeFilter=s.postcodes,muted=s.muted,zones=s.zones,favorites=s.favorites,selectedId=null,lastMark=null,pending=null,drawing=null)}
        _account.update{it.copy(firstName=s.firstName)}
        s.visual?.let{_appearance.value=it.theme;_display.value=it.display}
    }
    private suspend fun recoverCloudSettings(){
        val record=dao.cloudRecord()?:return;val pending=record.pendingSettings?:return
        val settings=CloudSettings.decode(org.json.JSONObject(pending))
        withContext(Dispatchers.IO){settings.save(prefs)};dao.finishCloudSettings();refreshCloudSettings(settings)
    }
    private fun accountTask(block:suspend ()->Unit){
        if(_account.value.busy||!_account.value.ready)return
        _account.update{it.copy(busy=true,message="")}
        accountJob=viewModelScope.launch{
            try{block()}catch(e:CancellationException){throw e}catch(e:Exception){_account.update{it.copy(message=cloudMessage(e))}}
            finally{_account.update{it.copy(busy=false)}}
        }
    }
    private suspend fun finishLogin(s:NativeSession,restart:()->Unit){
        if(s.verified){NativeAccount.activate(getApplication(),s);pendingSession=null;restart()}
        else{pendingSession=s;_account.update{it.copy(verifiedPending=s.email,message="Confirme ton adresse e-mail, puis appuie sur Vérifier.")}}
    }
    fun login(email:String,password:String,create:Boolean,restart:()->Unit){
        if(account!=null||email.isBlank()||password.isBlank())return
        accountTask{val s=FirebaseAuthRest.signIn(email,password,create);finishLogin(s,restart);if(create&&!s.verified){FirebaseAuthRest.verify(s);lastEmailSent=SystemClock.elapsedRealtime();_account.update{it.copy(message="E-mail de vérification envoyé. Consulte ta boîte de réception.")}}}
    }
    fun googleLogin(token:String,restart:()->Unit){if(account==null)accountTask{finishLogin(FirebaseAuthRest.google(token),restart)}}
    fun googleFailure(){_account.update{it.copy(message="Connexion Google indisponible sur cette version de test. L’enregistrement Android et le SHA du paquet Bêta peuvent être nécessaires.")}}
    fun resetPassword(email:String){if(account!=null||email.isBlank())return;accountTask{if(SystemClock.elapsedRealtime()-lastEmailSent<60000&&lastEmailSent>0){_account.update{it.copy(message="Attends une minute avant un nouvel envoi.")};return@accountTask};try{FirebaseAuthRest.reset(email)}catch(e:CloudFailure){if(e.code!="EMAIL_NOT_FOUND")throw e};lastEmailSent=SystemClock.elapsedRealtime();_account.update{it.copy(message="Si ce compte existe, un lien de réinitialisation a été envoyé.")}}}
    fun verifyEmail(resend:Boolean,restart:()->Unit){val pending=pendingSession?:return;accountTask{
        val fresh=FirebaseAuthRest.refresh(pending);if(fresh.verified){finishLogin(fresh,restart);return@accountTask};pendingSession=fresh
        if(resend){if(lastEmailSent>0&&SystemClock.elapsedRealtime()-lastEmailSent<60000){_account.update{it.copy(message="Attends une minute avant un nouvel envoi.")};return@accountTask};FirebaseAuthRest.verify(fresh);lastEmailSent=SystemClock.elapsedRealtime()}
        _account.update{it.copy(message=if(resend)"E-mail envoyé."else"Adresse pas encore vérifiée. Consulte le lien reçu.")}
    }}
    fun cancelPendingEmail(){if(!_account.value.busy){pendingSession=null;_account.update{it.copy(verifiedPending=null,message="")}}}
    fun logout(restart:()->Unit){if(account==null||_ui.value.guidance!=null)return;accountTask{NativeAccount.signOut(getApplication());restart()}}
    fun setFirstName(name:String){if(account==null||_account.value.busy)return;val clean=name.trim().take(80);prefs.edit().putString("firstName",clean).apply();_account.update{it.copy(firstName=clean)}}
    fun setAutoCloud(enabled:Boolean){if(account==null||_account.value.busy)return;prefs.edit().putBoolean("autoCloud",enabled).apply();_account.update{it.copy(auto=enabled)}}
    private suspend fun localCloud():CloudSnapshot{val (rows,trips)=dao.cloudRows();return CloudSnapshot(rows,trips,CloudSettings.read(prefs))}
    private fun canCloud():Boolean=_ui.value.guidance==null&&!_ui.value.processing&&!_ui.value.saving&&!_ui.value.committing&&_ui.value.optimizing==null
    fun syncCloud(manual:Boolean=true){val remote=cloud?:return;if(!canCloud())return;accountTask{
        val pair=writes.withLock{recoverCloudSettings();localCloud() to dao.cloudRecord()};val local=pair.first;val record=pair.second
        val h=remote.header();val fingerprint=local.fingerprint()
        if(h!=null&&(record==null||record.revision!=h.revision||record.fingerprint!=h.fingerprint)){
            _account.update{it.copy(message=if(local.empty()||record?.fingerprint==fingerprint)"Sauvegarde V30 distante disponible. Utilise Restaurer."else"Conflit entre appareils : données locales conservées. Aucun remplacement.")};return@accountTask}
        if(h==null&&!manual&&record==null)return@accountTask
        if(h==null&&local.empty()&&record==null&&remote.legacyExists())throw CloudFailure("LEGACY_EXISTS")
        val saved=remote.publish(local,record,h)
        writes.withLock{dao.recordCloud(CloudRecord(revision=saved.revision,fingerprint=saved.fingerprint,legacyRevision=saved.legacyRevision))}
        _account.update{it.copy(message="Sauvegarde V30 à jour · révision ${saved.revision}",checkedAt=System.currentTimeMillis())}
    }}
    fun restoreCloud(legacy:Boolean){val remote=cloud?:return;if(!canCloud())return;accountTask{
        val (local,record)=writes.withLock{recoverCloudSettings();localCloud() to dao.cloudRecord()};val fingerprint=local.fingerprint()
        if(!local.empty()&&(legacy||record?.fingerprint!=fingerprint))throw CloudFailure("LOCAL_DIRTY")
        if(legacy&&record!=null)throw CloudFailure("LOCAL_DIRTY")
        val next:CloudSnapshot;val meta:CloudRecord
        if(legacy){val (snapshot,rev)=remote.legacySnapshot();next=snapshot;meta=CloudRecord(legacyRevision=rev,pendingSettings=next.settings.encode().toString())}
        else{val h=remote.header()?:throw CloudFailure("NO_NATIVE");val snapshot=remote.nativeSnapshot(h);next=snapshot.snapshot;meta=CloudRecord(revision=h.revision,fingerprint=h.fingerprint,legacyRevision=h.legacyRevision,pendingSettings=next.settings.encode().toString())}
        writes.withLock{
            checkData(canCloud());if(localCloud().fingerprint()!=fingerprint||dao.cloudRecord()!=record)throw CloudFailure("CONFLICT")
            // Room journals the settings with the imported rows before changing preferences.
            dao.restoreCloud(next.stops,next.archives,meta)
            try{recoverCloudSettings()}catch(e:Exception){_account.update{it.copy(ready=false)};throw e}
        }
        setReturnPending(false)
        prepareLoadedTour()
        _account.update{it.copy(message="${if(legacy)"Copie V29.3 importée"else"Sauvegarde V30 restaurée"} : ${next.stops.size} arrêts, ${next.archives.size} tournées, ${next.settings.favorites.size} favoris. La V29.3 est intacte.",checkedAt=System.currentTimeMillis())}
    }}
    private fun invalidatePlan() {
        revision++
        if(!_ui.value.committing) {
            loadedPreparation=false
            // Preserve a road batch already on the wire. The checkpoint
            // stops the obsolete pass after that result has been cached.
            preparationEpoch.changed()
            optimizationJob?.cancel(); _ui.update{it.copy(plan=null,optimizing=null,preparedCount=0,preparationHint="Préparation · liste actualisée",navigationForecast=if(it.guidance!=null)it.navigationForecast else null)};startPreparation()
        }
    }
    fun startZone(){if(_ui.value.zones.size<12&&_ui.value.guidance==null&&!_ui.value.committing)_ui.update{it.copy(drawing=emptyList(),editingZone=null,selectedId=null,picking="stop")}}
    fun zoneVertex(point:GeoPoint){if(point.valid)_ui.update{it.copy(drawing=it.drawing?.let{v->if(v.size<160)v+point else v})}}
    fun zoneMove(index:Int,point:GeoPoint){if(!point.valid)return;_ui.update{state->state.copy(drawing=state.drawing?.mapIndexed{i,p->if(i==index)point else p})}}
    fun editZone(index:Int){val state=_ui.value;if(state.guidance!=null||state.committing||index !in state.zones.indices)return;_ui.update{it.copy(drawing=state.zones[index],editingZone=index,selectedId=null,picking="stop")}}
    fun reorderZone(index:Int,delta:Int){val state=_ui.value;if(state.committing||state.drawing!=null||index !in state.zones.indices||index+delta !in state.zones.indices)return;val zones=state.zones.toMutableList().apply{add(index+delta,removeAt(index))};invalidatePlan();saveZones(zones);_ui.update{it.copy(zones=zones)}}
    fun deleteZone(index:Int){if(_ui.value.committing||index !in _ui.value.zones.indices)return;val zones=_ui.value.zones.filterIndexed{i,_->i!=index};invalidatePlan();saveZones(zones);_ui.update{it.copy(zones=zones,drawing=null,editingZone=null)}}
    fun undoVertex(){_ui.update{it.copy(drawing=it.drawing?.dropLast(1))}}
    fun cancelZone(){_ui.update{it.copy(drawing=null,editingZone=null)}}
    fun finishZone(){
        val polygon=_ui.value.drawing?:return
        if(!ZoneMath.valid(polygon)){_ui.update{it.copy(notice="Choisis au moins trois points distincts.")};return}
        val index=_ui.value.editingZone
        invalidatePlan();val zones=if(index!=null&&index in _ui.value.zones.indices)_ui.value.zones.mapIndexed{i,p->if(i==index)polygon else p}else _ui.value.zones+listOf(polygon)
        saveZones(zones);_ui.update{it.copy(zones=zones,drawing=null,editingZone=null)}
    }
    fun clearZones(){if(_ui.value.committing)return;invalidatePlan();saveZones(emptyList());_ui.update{it.copy(zones=emptyList(),drawing=null,editingZone=null)}}
    fun removeLastZone(){if(_ui.value.committing)return;invalidatePlan();val zones=_ui.value.zones.dropLast(1);saveZones(zones);_ui.update{it.copy(zones=zones)}}
    fun choosePoint(purpose:String) { if(purpose in listOf("stop","departure","end")) _ui.update{it.copy(picking=purpose,selectedId=null)} }
    fun clearPoint(purpose:String) {
        if(purpose !in listOf("departure","end")||_ui.value.committing)return
        invalidatePlan();savePoint(purpose,null)
        if(purpose=="end"){if(_ui.value.guidance?.isReturn==true)stopNavigation();setReturnPending(false)}
        _ui.update{if(purpose=="departure")it.copy(departure=null,picking="stop")else it.copy(end=null,picking="stop")}
    }
    fun settings(service:Int,postcodes:String) {
        if(service !in 0..180||_ui.value.committing)return
        val codes=postcodes.split(',', ' ', ';').map{it.trim()}.filter{it.matches(Regex("\\d{5}"))}.distinct().take(4000).joinToString(",")
        invalidatePlan();prefs.edit().putInt("defaultService",service).putString("postcodeFilter",codes).apply()
        _ui.update{it.copy(defaultService=service,postcodeFilter=codes)}
    }
    fun preview(point:GeoPoint) {
        if(!point.valid||_ui.value.saving||_ui.value.committing)return
        val token=++pointToken;val purpose=_ui.value.picking
        reverseJob?.cancel()
        _ui.update{it.copy(pending=PendingPoint(token,Candidate(point,point.label()),true,purpose),selectedId=null,notice=null)}
        reverseJob=viewModelScope.launch{
            val label=try{Geocoding.reverse(point)}catch(e:CancellationException){throw e}catch(_:Exception){null}
            _ui.update{val p=it.pending;if(p?.token==token&&!it.saving)it.copy(pending=p.copy(candidate=p.candidate.copy(name=label?:p.candidate.name),loadingAddress=false))else it}
        }
    }
    fun preview(candidate:Candidate){
        if(!candidate.point.valid||_ui.value.saving||_ui.value.committing)return
        reverseJob?.cancel()
        _ui.update{it.copy(pending=PendingPoint(++pointToken,candidate,false,it.picking),selectedId=null,notice=null)}
    }
    fun cancelPoint(){if(_ui.value.saving)return;reverseJob?.cancel();_ui.update{it.copy(pending=null,picking="stop")}}
    fun confirmPoint(){
        val p=_ui.value.pending?:return
        if(_ui.value.saving||_ui.value.committing)return
        reverseJob?.cancel();invalidatePlan();_ui.update{it.copy(saving=true)}
        viewModelScope.launch{
            try{
                if(p.purpose=="stop"){
                    writes.withLock{dao.add(p.candidate,_display.value.defaultColor)}
                    if(_ui.value.returnPending){if(_ui.value.guidance?.isReturn==true)stopNavigation();setReturnPending(false)}
                }else {
                    if(p.purpose=="end"&&_ui.value.guidance?.isReturn==true)stopNavigation()
                    savePoint(p.purpose,p.candidate)
                }
                _ui.update{it.copy(pending=null,saving=false,picking="stop",notice=null,
                    departure=if(p.purpose=="departure")p.candidate else it.departure,
                    end=if(p.purpose=="end")p.candidate else it.end)}
            }catch(e:CancellationException){throw e}catch(_:Exception){_ui.update{it.copy(saving=false,notice="Ajout impossible : vérifie la limite et le stockage.")}}
        }
    }
    fun select(id:Long?){if(!_ui.value.saving&&!_ui.value.committing)_ui.update{it.copy(selectedId=id)}}
    fun kind(id:Long,kind:String){if(kind in setOf("delivery","pickup"))write(false){
        val s=dao.snapshot().firstOrNull{it.id==id}
        if(s!=null&&s.kind!=kind){
            dao.setKind(id,kind)
            if(kind=="pickup"&&s.color==_display.value.defaultColor)dao.setColor(id,PICKUP_COLOR)
            else if(kind=="delivery"&&s.color==PICKUP_COLOR)dao.setColor(id,_display.value.defaultColor)
        }
    }}
    fun color(id:Long,color:String){if(color in STOP_COLORS)write(false){dao.setColor(id,color)}}
    fun priority(id:Long,priority:String){if(priority in setOf("first","auto","last"))write(true){dao.setPriority(id,priority)}}
    fun constraints(id:Long,from:Int?,to:Int?,service:Int?,lunch:Boolean){
        if((from!=null&&from !in 0..1439)||(to!=null&&to !in 0..1439)||(from!=null&&to!=null&&from>to)||(service!=null&&service !in 0..180)){
            _ui.update{it.copy(notice="Vérifie les horaires et la durée.")};return
        }
        write(true){dao.constraints(id,from,to,service,lunch)}
    }
    fun delete(id:Long){if(_ui.value.guidance==null)write(true){dao.delete(id);if(_ui.value.selectedId==id)select(null)}}
    private fun write(impact:Boolean,block:suspend ()->Unit){
        if(_ui.value.committing||_ui.value.processing)return
        if(impact)invalidatePlan()
        viewModelScope.launch {try{writes.withLock{block()}}catch(e:CancellationException){throw e}catch(_:Exception){_ui.update{it.copy(notice="Modification non enregistrée.")}}}
    }
    fun toggleFavorite(stop:StopEntity){
        val candidate=Candidate(stop.point,stop.label,localLabel="Favori")
        val rows=_ui.value.favorites
        val next=if(rows.any{LocalPlaces.same(it,candidate)})rows.filterNot{LocalPlaces.same(it,candidate)}else (listOf(candidate)+rows).take(1000)
        prefs.edit().putString("favorites",LocalPlaces.encode(next)).apply();_ui.update{it.copy(favorites=next)}
    }
    fun closeCompletion(){_ui.update{it.copy(completedTour=false)}}
    fun clearNotice(){_ui.update{it.copy(notice=null)}}
    fun search(query:String,mode:String,center:GeoPoint?,extendZone:Boolean=false){
        val token=++searchToken;searchJob?.cancel()
        _ui.update{it.copy(results=emptyList(),searching=query.trim().length>=3,searchError=null)}
        searchJob=viewModelScope.launch{
            val allowed=if(extendZone)emptySet() else _ui.value.postcodeFilter.split(',').filter{it.length==5}.toSet().ifEmpty{SearchZone.bretagne}
            val bias=stops.value.lastOrNull{it.status=="pending"}?.point?:center
            val savedEntrances=entryMemory
            val local=withContext(Dispatchers.Default){SearchRank.deduplicate(query,EntranceMemory.suggestions(savedEntrances,query,allowed,mode)+LocalPlaces.suggestions(_ui.value.favorites,history.value,query.trim(),bias,allowed,mode)+Geocoding.cachedSuggestions(query,bias,allowed,mode)+Geocoding.regionalSuggestions(query,bias,allowed,mode),bias)}
            if(token!=searchToken)return@launch
            _ui.update{it.copy(results=local)}
            if(query.trim().length<3)return@launch
            delay(350)
            try{
                val found=Geocoding.search(query,mode,bias,allowed){partial->
                    withContext(Dispatchers.Main.immediate){
                        if(token==searchToken)_ui.update{it.copy(results=SearchRank.deduplicate(query,local+EntranceMemory.apply(savedEntrances,partial),bias))}
                    }
                }
                if(token==searchToken)_ui.update{it.copy(results=SearchRank.deduplicate(query,local+EntranceMemory.apply(savedEntrances,found),bias),searching=false)}
            }catch(e:CancellationException){throw e}catch(_:Exception){if(token==searchToken)_ui.update{it.copy(searching=false,searchError="Recherche réseau indisponible. Résultats locaux conservés.")}}
        }
    }
    fun closeSearch(){++searchToken;searchJob?.cancel();_ui.update{it.copy(results=emptyList(),searching=false,searchError=null)}}
    private fun fixAge(fix:GpsFix)=(SystemClock.elapsedRealtimeNanos()-fix.elapsedNanos)/1_000_000L
    private fun recent(fix:GpsFix?):GpsFix?=fix?.takeIf{FixPolicy.precise(fixAge(it),it.accuracy)}
    private fun forPlanning(fix:GpsFix?):GpsFix?=fix?.takeIf{FixPolicy.planning(fixAge(it),it.accuracy)}
    fun cancelPlanningOrigin(){_ui.update{it.copy(planningOrigin=null)}}
    fun confirmPlanningOrigin(){
        val chosen=_ui.value.planningOrigin?:return
        cancelPlanningOrigin()
        optimize(chosen,approvedPlanning=true)
    }
    fun optimize(fix:GpsFix?,fromCurrent:Boolean=false,approvedPlanning:Boolean=false,waitForGps:Boolean=true){
        val state=_ui.value
        if(state.optimizing!=null||state.processing||state.saving)return
        val precise=recent(latestFix)?:recent(fix)
        val coarse=forPlanning(latestFix)?:forPlanning(fix)
        val confirmed=if(approvedPlanning)forPlanning(fix)?.point else null
        val origin=if(!fromCurrent) (state.departure?.point?:precise?.point?:confirmed) else precise?.point
        if(origin==null){
            if(!fromCurrent&&state.guidance==null&&coarse!=null){
                _ui.update{it.copy(planningOrigin=coarse)};return
            }
            if(waitForGps){
                val token=++revision
                _ui.update{it.copy(optimizing="Actualisation de la position GPS…",selectedId=null)}
                optimizationJob=viewModelScope.launch{
                    val refreshed=withTimeoutOrNull(12_000L){
                        while(recent(latestFix)==null){delay(250L)}
                        recent(latestFix)
                    }
                    if(revision==token){
                        _ui.update{it.copy(optimizing=null)}
                        optimize(refreshed?:latestFix?:fix,fromCurrent,waitForGps=false)
                    }
                }
                return
            }
            val detail=if(fix!=null)" (±${fix.accuracy.toInt()} m)"else""
            _ui.update{it.copy(notice=if(fromCurrent)"GPS précis indisponible$detail. Arrête-toi en sécurité et attends une meilleure position."else"Position GPS indisponible ou trop approximative$detail. Choisis un départ fixe sur la carte ou réessaie à l’extérieur.")};return
        }
        val running=activePreparation
        if(running==null)stopPreparation()
        val started=SystemClock.elapsedRealtime()
        val token=++revision
        _ui.update{it.copy(optimizing="Préparation de la tournée…",selectedId=null)}
        optimizationJob=viewModelScope.launch{
            try{
                val pending=writes.withLock{dao.snapshot().filter{it.status=="pending"}}
                check(pending.isNotEmpty()){ "Aucun arrêt restant" }
                val requested=tourInput(pending,state,origin)
                // Promote a matching preparation instead of cancelling its
                // HTTP request and starting the same calculation over.
                val canJoin=running!=null&&running.epoch==preparationEpoch.current()&&
                    PreparedDeparturePolicy.canPromote(running.input,requested,precise,precise?.let(::fixAge)?:Long.MAX_VALUE,
                        !fromCurrent&&!approvedPlanning&&state.departure==null)
                var joinedResult:TourSolution?=null
                if(canJoin){
                    val joined=running!!
                    joined.promoted.set(true)
                    _ui.update{it.copy(optimizing="Finalisation du calcul en cours…")}
                    try{joinedResult=joined.completion.await()}finally{joined.promoted.set(false)}
                }
                val promotedRequests=if(canJoin)running!!.remainingRequests.get() else 0
                stopPreparation()
                val depart=minuteNow();val now=SystemClock.elapsedRealtime()
                val reuse=PreparedDeparturePolicy.reusableInput(prepared,requested,depart,now,precise,precise?.let(::fixAge)?:Long.MAX_VALUE,
                    state.departure==null&&!fromCurrent&&!approvedPlanning)
                val input=reuse?:requested
                var batches=promotedRequests
                if(reuse!=null)_ui.update{it.copy(optimizing="Validation de la tournée préparée")}
                val solution=calculateTour(input,pending,depart,false,{batches++}){message->if(revision==token)_ui.update{it.copy(optimizing=message)}}
                val route=solution.route;val schedule=solution.schedule
                currentCoroutineContext().ensureActive()
                val ids=solution.order.map{pending[it].id}
                val savedMeters=solution.otherRoute?.let{it.distance-route.distance}?.takeIf{it>0}
                val savedMinutes=solution.otherSchedule?.let{it.drive-schedule.drive}?.takeIf{it>0}
                writes.withLock{
                    check(revision==token){"Tournée modifiée"}
                    _ui.update{it.copy(committing=true,optimizing="Enregistrement de la tournée")}
                    dao.setOrder(pending.map{it.id},ids)
                }
                prepared=solution
                _ui.update{it.copy(plan=PlannedTour(ids,route,schedule,solution.otherSchedule?.drive?:Double.NaN,input.origin,input.end,
                    comparisonMeters=savedMeters,comparisonMinutes=savedMinutes,
                    optimizationMs=SystemClock.elapsedRealtime()-started,verificationBatches=batches,reusedPreparation=reuse!=null&&batches==0&&!canJoin,continuedPreparation=joinedResult!=null),navigationForecast=NavigationForecast.from(ids,pending,route),optimizing=null,committing=false,preparedCount=0)}
                if(_ui.value.guidance!=null)restartNavigation()
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(revision==token)_ui.update{it.copy(optimizing=null,committing=false,notice=e.message?.takeIf{it.length<140}?:"Optimisation impossible. Les arrêts sont conservés.")}
            }finally{if(revision==token)_ui.update{it.copy(optimizing=null,committing=false)};startPreparation()}
        }
    }
    fun cancelOptimization(){if(_ui.value.committing)return;++revision;optimizationJob?.cancel();_ui.update{it.copy(optimizing=null,committing=false)};startPreparation()}
    fun startNavigation(fix:GpsFix?){
        if(_ui.value.optimizing!=null||_ui.value.processing||_ui.value.committing||_ui.value.saving)return
        if(_ui.value.plan==null&&!(_ui.value.returnPending&&_ui.value.end!=null&&stops.value.isNotEmpty()&&stops.value.none{it.status=="pending"})){_ui.update{it.copy(notice="Optimise la tournée avant de lancer le GPS.")};return}
        val f=recent(latestFix)?:recent(fix)
        if(f==null){_ui.update{it.copy(notice="Attends une position GPS précise avant de lancer le guidage.")};return}
        latestFix=f
        viewModelScope.launch{restartNavigation()}
    }
    private suspend fun restartNavigation(){
        val rows=writes.withLock{dao.snapshot()}
        val target=rows.firstOrNull{it.status=="pending"}
        val destination=if(target==null&&rows.isNotEmpty())_ui.value.end else null
        if(target==null&&destination==null){completeTour();return}
        stopPreparation()
        setReturnPending(destination!=null)
        val newGuidance=if(target!=null)Guidance(target.id)else Guidance(RETURN_TARGET_ID,returnDestination=destination)
        returnArrival.reset()
        _ui.update{it.copy(guidance=newGuidance,selectedId=null,completedTour=false)}
        val f=recent(latestFix)
        if(f==null){_ui.update{it.copy(guidance=it.guidance?.copy(busy=false,message="Recherche GPS…"))};return}
        val point=target?.point?:destination!!.point
        loadLeg(newGuidance.targetId,point,f,destination)
    }
    private fun loadLeg(target:StopEntity,fix:GpsFix)=loadLeg(target.id,target.point,fix)
    private fun loadLeg(targetId:Long,point:GeoPoint,fix:GpsFix,returnDestination:Candidate?=null){
        returnArrival.reset();eta.reset();val token=++routeToken;routeJob?.cancel();trafficJob?.cancel();manualRoute=false;tracker=null;offRoute=0;offRouteSince=0;lastAlong=null;clearLimit();lastRequestAt=SystemClock.elapsedRealtime();lastTrafficRequest=lastRequestAt
        val old=_ui.value.guidance
        val follow=old?.following?:true
        val session=old?.takeIf{it.targetId==targetId}?.session?:java.util.UUID.randomUUID().toString()
        _ui.update{it.copy(guidance=Guidance(targetId,message="Calcul du parcours…",following=follow,session=session,returnDestination=returnDestination))}
        routeJob=viewModelScope.launch{
            try{
                val routes=Routing.leg(fix.point,point)
                if(routeToken!=token||_ui.value.guidance?.targetId!=targetId)return@launch
                tracker=withContext(Dispatchers.Default){RouteTracker(routes[0])};if(routeToken!=token)return@launch;_ui.update{it.copy(guidance=it.guidance?.copy(routes=routes,selected=0,busy=false,message="GPS actif",trafficUpdatedAt=if(routes[0].engine=="tomtom")System.currentTimeMillis()else null))}
                recent(latestFix)?.let{onFix(it)}
                // The first real route is displayed before fetching an optional alternative.
                val alternative=if(routes.size<2)Routing.alternative(fix.point,point,routes.first())else null
                if(alternative!=null&&routeToken==token&&_ui.value.guidance?.targetId==targetId)
                    _ui.update{it.copy(guidance=it.guidance?.copy(routes=routes+alternative))}
            }catch(e:CancellationException){throw e}catch(e:Exception){
                val message=(e as? RoutingFailure)?.messageSafe?:"Itinéraire indisponible. Réessaie."
                if(routeToken==token)_ui.update{it.copy(guidance=it.guidance?.copy(busy=false,message=message))}
            }
        }
    }
    fun selectAlternative(index:Int){
        val g=_ui.value.guidance?:return
        val route=g.routes.getOrNull(index)?:return
        if(g.selected==index)return
        returnArrival.reset();manualRoute=true;trafficJob?.cancel();eta.reset();tracker=RouteTracker(route);offRoute=0;offRouteSince=0;lastAlong=null;clearLimit()
        _ui.update{it.copy(guidance=g.copy(selected=index,progress=null,speedLimit=null,estimatedSeconds=null))}
        recent(latestFix)?.let{onFix(it)}
    }
    fun toggleMute(){val next=!_ui.value.muted;prefs.edit().putBoolean("muted",next).apply();_ui.update{it.copy(muted=next)}}
    fun notificationAction(target:Long,token:String?,status:String?) { if(DeliveryAction.valid(_ui.value.guidance,target,token,status)&&status!=null)mark(status) }
    fun setFollow(follow:Boolean){_ui.update{it.copy(guidance=it.guidance?.copy(following=follow))}}
    fun retryNavigation(){val g=_ui.value.guidance?:return;val f=recent(latestFix)?:return
        val point=g.destination(stops.value)?:return;loadLeg(g.targetId,point,f,g.returnDestination)}
    fun onFix(fix:GpsFix){
        latestFix=fix
        val g=_ui.value.guidance?:return
        if(recent(fix)==null){returnArrival.reset();clearLimit();_ui.update{it.copy(guidance=it.guidance?.copy(progress=null,estimatedSeconds=null,message="Précision GPS insuffisante"))};return}
        if(g.isReturn&&g.route==null&&confirmReturn(g,fix,null))return
        if(g.busy)return
        if(g.route==null){
            if(SystemClock.elapsedRealtime()-lastRequestAt>10000){
                g.destination(stops.value)?.let{loadLeg(g.targetId,it,fix,g.returnDestination)}
            }
            return
        }
        val progress=tracker?.project(fix.point,lastAlong,max(250.0,(fix.speed?:0f)*10.0+100),fix.bearing?.toDouble()?.takeIf{(fix.speed?:0f)>3f&&fix.accuracy<25})?:return
        val inaccurate=progress.cross>max(24.0,fix.accuracy*1.6)
        val contrary=progress.cross>10&&progress.toNext>45&&(fix.speed?:0f)>4&&fix.accuracy<20&&fix.bearing!=null&&progress.routeBearing!=null&&DisplayLocation.headingDelta(fix.bearing.toDouble(),progress.routeBearing)>110
        if(inaccurate||contrary){
            returnArrival.reset()
            val now=SystemClock.elapsedRealtime()
            if(offRoute==0)offRouteSince=now
            offRoute++;clearLimit()
            _ui.update{it.copy(guidance=it.guidance?.copy(progress=null,estimatedSeconds=null,message="Vérification de la route…"))}
            if(offRoute>=2&&now-offRouteSince>=(if(fix.accuracy<=20&&progress.cross>45)650L else 850L)&&now-lastRequestAt>3500&&fix.accuracy<=40){
                g.destination(stops.value)?.let{loadLeg(g.targetId,it,fix,g.returnDestination)}
            }
        }else{
            offRoute=0;offRouteSince=0;lastAlong=progress.along
            if(g.isReturn&&confirmReturn(g,fix,progress))return
            val estimate=eta.update(g.route?.seconds?:0.0,tracker?.total?:0.0,progress,fix.elapsedNanos,g.route?.engine=="tomtom")
            _ui.update{it.copy(guidance=it.guidance?.copy(progress=progress,estimatedSeconds=estimate,message="GPS actif",speedLimit=it.guidance?.speedLimit?.takeIf{_display.value.speedLimit&&fix.accuracy<=18&&progress.cross<=12}))}
            updateLimit(fix,progress,g)
            refreshTraffic(g,fix,progress)
        }
    }
    fun gpsUnavailable(){returnArrival.reset();latestFix=null;clearLimit();_ui.update{it.copy(guidance=it.guidance?.copy(progress=null,estimatedSeconds=null,message="Actualisation GPS…"))}}
    fun mark(status:String){
        val g=_ui.value.guidance?:return
        if(g.isReturn||status !in listOf("delivered","absent")||_ui.value.processing||_ui.value.committing)return
        _ui.update{it.copy(processing=true)}
        viewModelScope.launch{
            try{
                val count=writes.withLock{dao.mark(g.targetId,status)}
                check(count==1)
                invalidatePlan();_ui.update{it.copy(lastMark=g.targetId,processing=false)}
                restartNavigation()
            }catch(e:CancellationException){throw e}catch(_:Exception){_ui.update{it.copy(processing=false,notice="Statut non enregistré.")}}
        }
    }
    fun undo(){
        val id=_ui.value.lastMark?:return
        if(_ui.value.processing)return
        _ui.update{it.copy(processing=true)}
        viewModelScope.launch{
            try{writes.withLock{dao.undo(id)};setReturnPending(false);invalidatePlan();_ui.update{it.copy(lastMark=null,processing=false)};if(_ui.value.guidance!=null)restartNavigation()}
            catch(e:CancellationException){throw e}catch(_:Exception){_ui.update{it.copy(processing=false,notice="Annulation non enregistrée.")}}
        }
    }
    fun stopNavigation(){returnArrival.reset();eta.reset();clearLimit();++routeToken;routeJob?.cancel();trafficJob?.cancel();tracker=null;offRoute=0;_ui.update{it.copy(guidance=null,selectedId=null)};startPreparation()}
    fun archive(){
        if(_ui.value.processing||_ui.value.committing)return
        stopNavigation();invalidatePlan();stopPreparation();tourCache.clear();prepared=null;_ui.update{it.copy(processing=true,completedTour=false)}
        viewModelScope.launch{
            try{writes.withLock{dao.archive()};setReturnPending(false);saveZones(emptyList());_ui.update{it.copy(processing=false,lastMark=null,selectedId=null,zones=emptyList(),drawing=null)}}
            catch(e:CancellationException){throw e}catch(_:Exception){_ui.update{it.copy(processing=false,notice="Archivage impossible, la tournée est conservée.")}}
            finally{startPreparation()}
        }
    }
}

