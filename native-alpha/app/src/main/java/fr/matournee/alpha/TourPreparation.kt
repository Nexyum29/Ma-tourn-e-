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
internal class PreparationBudget(private val clock:()->Long,private val limit:Int=42,private val window:Long=1_800_000L){
    private val requests=ArrayDeque<Long>()
    private fun prune(){val now=clock();while(requests.isNotEmpty()&&now-requests.first()>=window)requests.removeFirst()}
    @Synchronized fun available():Boolean{prune();return requests.size<limit}
    @Synchronized fun take():Boolean{prune();if(requests.size>=limit)return false;requests.addLast(clock());return true}
}
internal data class TourInput(val ids:List<Long>,val work:List<WorkStop>,val origin:GeoPoint,val end:GeoPoint?){
    val points get()=listOf(origin)+work.map{it.point}+listOfNotNull(end)
    val returnIndex get()=if(end==null)null else work.size+1
    val hasTimeConstraints get()=work.any{it.earliest!=null||it.latest!=null||it.lunchClosed}
    fun sameStops(other:TourInput)=ids==other.ids&&work==other.work&&end==other.end
}
internal data class TourSolution(val input:TourInput,val order:List<Int>,val route:RoadRoute,val schedule:Schedule,
    val departure:Double,val at:Long,val otherRoute:RoadRoute?=null,val otherSchedule:Schedule?=null,val otherOrder:List<Int>?=null,val fullyCompared:Boolean=true){
    fun reusableFor(next:TourInput,departureNow:Double,now:Long):Boolean=
        sameFreshInput(next,now)&&(!next.hasTimeConstraints||kotlin.math.abs(departureNow-departure)<1.0)
    private fun sameFreshInput(next:TourInput,now:Long)=input.sameStops(next)&&now-at in 0..600_000L&&distanceMeters(input.origin,next.origin)<=35
}

/** A restored, already complete list should not wait for the address-entry debounce.
 * Both modes retain the same rolling quota and retry backoff. */
internal object PreparationLaunchPolicy{
    enum class Decision{START,DEBOUNCE,COOLDOWN,RETRY,NETWORK_LIMIT}
    fun batchLimit(loaded:Boolean)=if(loaded)42 else 8
    fun decide(loaded:Boolean,sameStops:Boolean,lastAttempt:Long,changedAt:Long,now:Long,retryAfter:Long,available:Boolean):Decision{
        if(!available)return Decision.NETWORK_LIMIT
        if(now<retryAfter)return Decision.RETRY
        if(lastAttempt>0&&now-lastAttempt<(if(sameStops)25_000L else 15_000L))return Decision.COOLDOWN
        if(!(loaded&&lastAttempt==0L)&&now-changedAt<3400&&(lastAttempt==0L||now-lastAttempt<18_000))return Decision.DEBOUNCE
        return Decision.START
    }
}
