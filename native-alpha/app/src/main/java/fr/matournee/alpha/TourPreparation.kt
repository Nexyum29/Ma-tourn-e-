package fr.matournee.alpha

/** A road batch is reusable only for the exact ordered, directed coordinates.
 * Its individual leg times can also inform estimates, never invent geometry.
 * This cache is memory-only, scoped to one planner/account. */
internal class TourRoadCache(private val clock:()->Long,private val ttl:Long=900_000L,
                             private val maxEntries:Int=96,private val maxVertices:Int=140_000){
    private data class Entry(val route:RoadRoute,val at:Long)
    private val rows=LinkedHashMap<List<GeoPoint>,Entry>(32,.75f,true)
    private var vertices=0
    @Synchronized private fun expire(){
        val now=clock()
        val it=rows.entries.iterator()
        while(it.hasNext()){val e=it.next();if(now-e.value.at !in 0L..ttl){vertices-=e.value.route.points.size;it.remove()}}
    }
    @Synchronized fun get(points:List<GeoPoint>):RoadRoute?{expire();return rows[points]?.route}
    @Synchronized fun put(points:List<GeoPoint>,route:RoadRoute){
        if(points.size<2||route.legs.size!=points.size-1||route.points.size<2||route.points.size>maxVertices||
            route.legs.any{!it.seconds.isFinite()||it.seconds<0||!it.distance.isFinite()||it.distance<0})return
        expire()
        rows.remove(points)?.let{vertices-=it.route.points.size}
        rows[points.toList()]=Entry(route,clock());vertices+=route.points.size
        while(rows.size>maxEntries||vertices>maxVertices){val it=rows.entries.iterator();val e=it.next();vertices-=e.value.route.points.size;it.remove()}
    }
    @Synchronized fun longest(points:List<GeoPoint>,start:Int,maxLegs:Int):Int{
        expire()
        for(n in minOf(maxLegs,points.lastIndex-start) downTo 1)
            if(rows.containsKey(points.subList(start,start+n+1)))return n
        return 0
    }
    /** Keep unchanged chunks intact, even if an insertion changes their original indices. */
    fun ranges(points:List<GeoPoint>,maxLegs:Int):List<IntRange>{
        val result=ArrayList<IntRange>();var at=0
        while(at<points.lastIndex){
            val cached=longest(points,at,maxLegs)
            // First link is deliberately independent: GPS departure may move a few metres.
            val cap=if(at==0)1 else minOf(maxLegs,points.lastIndex-at)
            val length=if(cached>0)cached else (1 until cap).firstOrNull{longest(points,at+it,maxLegs)>0}?:cap
            result.add(at..at+length);at+=length
        }
        return result
    }
    @Synchronized fun measured(points:List<GeoPoint>):Array<DoubleArray>?{
        expire()
        val indices=points.indices.groupBy{points[it]}
        val result=Array(points.size){DoubleArray(points.size){Double.POSITIVE_INFINITY}}
        var known=false
        // Newest actual measurements win; repeated clients retain separate indices.
        for((path,entry) in rows.entries.sortedBy{it.value.at}){
            for(i in entry.route.legs.indices){
                for(a in indices[path[i]].orEmpty())for(b in indices[path[i+1]].orEmpty())if(a!=b){
                    result[a][b]=entry.route.legs[i].seconds/60.0;known=true
                }
            }
        }
        return result.takeIf{known}
    }
    @Synchronized fun clear(){rows.clear();vertices=0}
}
internal class PreparationPaused:Exception("Préparation en pause")
internal class PreparationObsolete:Exception("Liste actualisée")
/** Only a finished batch may be added to the cache. An edit invalidates the
 * intention to fetch the next batch; it does not cancel the HTTP response
 * that is already on its way. */
internal class PreparationEpoch{
    private val revision=java.util.concurrent.atomic.AtomicLong()
    fun current()=revision.get()
    fun changed(){revision.incrementAndGet()}
    fun check(token:Long){if(token!=current())throw PreparationObsolete()}
}
/** Local speculative-request allowance, not a provider quota. A bounded burst
 * refills smoothly (one request per five seconds at steady state), with the
 * separate shared provider pacing and Retry-After always enforced. */
internal class PreparationBudget(private val clock:()->Long,private val limit:Int=42,private val window:Long=210_000L){
    init{require(limit>0&&window>0)}
    private var balance=limit.toDouble()
    private var updatedAt=clock()
    private fun refill(){
        val now=clock()
        if(now<=updatedAt)return
        balance=minOf(limit.toDouble(),balance+(now-updatedAt).toDouble()*limit/window)
        updatedAt=now
    }
    private fun threshold(reserve:Int)=reserve.coerceIn(0,limit-1)+1.0
    @Synchronized fun available(reserve:Int=0):Boolean{
        refill();return balance+1e-9>=threshold(reserve)
    }
    @Synchronized fun take(reserve:Int=0):Boolean{
        refill();if(balance+1e-9<threshold(reserve))return false
        balance=(balance-1).coerceAtLeast(0.0);return true
    }
    @Synchronized fun untilAvailableMs(reserve:Int=0):Long{
        refill()
        return kotlin.math.ceil(((threshold(reserve)-balance-1e-9).coerceAtLeast(0.0))*window/limit).toLong()
    }
}
internal data class TourInput(val ids:List<Long>,val work:List<WorkStop>,val origin:GeoPoint,val end:GeoPoint?){
    val points get()=listOf(origin)+work.map{it.point}+listOfNotNull(end)
    val returnIndex get()=if(end==null)null else work.size+1
    val hasTimeConstraints get()=work.any{it.earliest!=null||it.latest!=null||it.lunchClosed}
    fun sameStops(other:TourInput)=ids==other.ids&&work==other.work&&end==other.end
}
internal data class TourSolution(val input:TourInput,val order:List<Int>,val route:RoadRoute,val schedule:Schedule,
    val departure:Double,val at:Long,val otherRoute:RoadRoute?=null,val otherSchedule:Schedule?=null,val otherOrder:List<Int>?=null,val fullyCompared:Boolean=true){
    fun reusableFor(next:TourInput,departureNow:Double,now:Long):Boolean{
        if(!input.sameStops(next)||now-at !in 0..600_000L||distanceMeters(input.origin,next.origin)>35)return false
        if(!next.hasTimeConstraints)return true
        val shift=kotlin.math.abs(departureNow-departure)
        if(shift<1.0)return true
        // The minute ticking over is not a change to the client constraints.
        // Re-evaluate the exact verified roads; keep the order only when the
        // new departure does not produce new missed windows or a closure wait.
        if(shift>10.0)return false
        fun stillGood(order:List<Int>,route:RoadRoute,old:Schedule):Boolean{
            val updated=TourEngine.evaluate(order,Routing.verifiedMatrix(order,route,input.points.size,input.returnIndex),input.work,departureNow,input.returnIndex,false)
            return updated.feasible&&updated.lateCount<=old.lateCount&&updated.lateMinutes<=old.lateMinutes+1e-6&&updated.wait<=old.wait+1.0
        }
        // Compare both previously measured orders at the new clock. A still
        // compatible alternative can become the preferred order at validation.
        return stillGood(order,route,schedule)||
            (otherOrder!=null&&otherRoute!=null&&otherSchedule!=null&&stillGood(otherOrder,otherRoute,otherSchedule))
    }

}

/** No reserve or lengthy debounce after an edit. A small same-input cooldown
 * avoids repeatedly running a locally incomplete or impossible order. */
internal object PreparationLaunchPolicy{
    enum class Decision{START,DEBOUNCE,COOLDOWN,RETRY,NETWORK_LIMIT}
    const val SETTLE_MS=500L
    fun settled(loaded:Boolean,quietMs:Long)=loaded||quietMs>=SETTLE_MS
    fun reserve(settled:Boolean)=0
    fun batchLimit(loaded:Boolean)=42
    fun decide(loaded:Boolean,sameStops:Boolean,lastAttempt:Long,changedAt:Long,now:Long,retryAfter:Long,available:Boolean):Decision{
        if(now<retryAfter)return Decision.RETRY
        if(!available)return Decision.NETWORK_LIMIT
        if(!loaded&&now-changedAt<SETTLE_MS)return Decision.DEBOUNCE
        if(sameStops&&lastAttempt>0&&now-lastAttempt<1500L)return Decision.COOLDOWN
        return Decision.START
    }
    fun retryDelay(failures:Int)=minOf(60_000L,8_000L shl (failures.coerceIn(1,4)-1))
}

/** Seed the optimizer with the previous verified order mapped by stable stop
 * IDs, inserting newly recorded clients where the current estimated schedule
 * scores best. This is only one seed; normal full optimization and road
 * validation still choose the result. */
internal object IncrementalOrder{
    fun preferred(previous:TourSolution?,next:TourInput,matrix:Array<DoubleArray>,depart:Double):List<Int>?{
        if(previous==null)return null
        val index=next.ids.withIndex().associate{it.value to it.index}
        var order=previous.order.mapNotNull{old->previous.input.ids.getOrNull(old)?.let(index::get)}.distinct().sortedBy{TourEngine.rank(next.work[it])}
        val missing=next.ids.indices.filter{it !in order}
        if(order.isEmpty()||missing.size>12||order.size*2<next.ids.size)return null
        for(newId in missing){
            val rank=TourEngine.rank(next.work[newId])
            val from=order.indexOfFirst{TourEngine.rank(next.work[it])>=rank}.let{if(it<0)order.size else it}
            val through=order.indexOfLast{TourEngine.rank(next.work[it])<=rank}+1
            var best:List<Int>?=null;var score:Schedule?=null
            for(at in from..maxOf(from,through)){
                val candidate=order.toMutableList().apply{add(at,newId)}
                val value=TourEngine.evaluate(candidate,matrix,next.work,depart,next.returnIndex,false)
                if(score==null||TourEngine.better(value,score)){best=candidate;score=value}
            }
            order=best?:return null
        }
        return order.takeIf{it.size==next.ids.size&&it.toSet().size==it.size}
    }
}
/** A plan is an overview, not the live GPS leg. Retain the already verified
 * departure for stationary GPS noise only; navigation still uses a fresh fix. */
internal object PreparedDeparturePolicy{
    fun sameStationarySpot(planned:GeoPoint,fix:GpsFix?,ageMs:Long):Boolean{
        if(fix==null||!FixPolicy.precise(ageMs,fix.accuracy)||fix.accuracy>35f)return false
        val displacement=distanceMeters(planned,fix.point)
        // Without a speed measurement retain only a tiny, accurate displacement.
        // This is a planning overview; launch always uses the real current GPS fix.
        val speed=fix.speed?:return fix.accuracy<=20f&&displacement<=minOf(8.0,fix.accuracy.toDouble())
        if(!speed.isFinite()||speed<0f||speed>1.5f)return false
        val radius=(fix.accuracy*1.5).coerceIn(8.0,25.0)
        return displacement<=radius
    }
    fun canPromote(running:TourInput,requested:TourInput,fix:GpsFix?,ageMs:Long,allowStationary:Boolean):Boolean=
        running.sameStops(requested)&&(running.origin==requested.origin||
            (allowStationary&&fix?.point==requested.origin&&sameStationarySpot(running.origin,fix,ageMs)))
    fun reusableInput(solution:TourSolution?,requested:TourInput,departureNow:Double,now:Long,fix:GpsFix?,ageMs:Long,allowStationary:Boolean):TourInput?{
        if(solution==null||!solution.fullyCompared||!solution.reusableFor(requested,departureNow,now))return null
        if(solution.input.origin==requested.origin)return requested
        if(allowStationary&&fix?.point==requested.origin&&sameStationarySpot(solution.input.origin,fix,ageMs))
            return requested.copy(origin=solution.input.origin)
        return null
    }
}
