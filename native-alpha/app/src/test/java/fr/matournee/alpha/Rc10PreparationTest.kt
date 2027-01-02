package fr.matournee.alpha

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Rc10PreparationTest{
    private val a=GeoPoint(48.58,-3.83)
    private fun path(n:Int)=List(n){i->a.copy(latitude=a.latitude+i*.0002)}
    private fun route(batch:List<GeoPoint>):RoadRoute{
        val legs=batch.zipWithNext().map{RoadLeg(20.0,12.0)}
        return RoadRoute(batch,legs.sumOf{it.distance},legs.sumOf{it.seconds},legs=legs)
    }
    @Test fun preparedHundredStopsReuseExactRoadBatches()=runBlocking{
        var now=100L
        val cache=TourRoadCache({now})
        val points=path(101)
        var calls=0
        suspend fun run(p:List<GeoPoint>)=Routing.assembleTour(p,{},cache=cache){batch->calls++;route(batch)}
        val before=run(points)
        assertTrue(calls>=12)
        calls=0
        val reused=run(points)
        assertEquals(0,calls)
        assertEquals(before.points,reused.points);assertEquals(before.legs,reused.legs)
        // A new precise GPS departure only changes the first leg.
        val moved=listOf(a.copy(longitude=a.longitude+.00005))+points.drop(1)
        calls=0
        assertEquals(moved,run(moved).points);assertEquals(1,calls)
        // One new customer changes only part of the stored route.
        val changed=points.take(5)+listOf(a.copy(longitude=a.longitude+.001))+points.drop(5)
        calls=0
        assertEquals(changed,run(changed).points);assertTrue(calls in 1..3)
        now+=900_001L;calls=0
        assertEquals(points,run(points).points);assertTrue(calls>=12)
    }
    @Test fun restoredTourStartsWithoutEntryDebounceAndRespectsQuota(){
        val now=100_000L
        fun decision(loaded:Boolean,last:Long=0L,changed:Long=now,retry:Long=0L,available:Boolean=true,same:Boolean=false)=
            PreparationLaunchPolicy.decide(loaded,same,last,changed,now,retry,available)
        val d=PreparationLaunchPolicy.Decision.START
        assertEquals(d,decision(true))
        assertEquals(PreparationLaunchPolicy.Decision.DEBOUNCE,decision(false))
        assertEquals(d,decision(false,changed=now-3400))
        assertEquals(PreparationLaunchPolicy.Decision.NETWORK_LIMIT,decision(true,available=false))
        assertEquals(PreparationLaunchPolicy.Decision.RETRY,decision(true,retry=now+1000))
        assertEquals(PreparationLaunchPolicy.Decision.COOLDOWN,decision(true,last=now-20_000,same=true))
        assertEquals(8,PreparationLaunchPolicy.batchLimit(false))
        assertEquals(42,PreparationLaunchPolicy.batchLimit(true))
    }
    @Test fun restoredHundredStopTourCanPrepareInOneBoundedPass()=runBlocking{
        val now=100_000L
        val budget=PreparationBudget({now})
        val points=path(101)
        val cache=TourRoadCache({now})
        var calls=0
        suspend fun prepare(p:List<GeoPoint>)=Routing.assembleTour(p,{},parallelism=1,cache=cache){batch->
            assertTrue(calls<PreparationLaunchPolicy.batchLimit(true))
            assertTrue(budget.take());calls++;route(batch)
        }
        val result=prepare(points)
        assertTrue(calls in 9..42)
        assertEquals(100,result.legs.size)
        val previous=calls
        assertEquals(result.legs,prepare(points).legs)
        assertEquals(previous,calls)
        assertTrue(budget.available())
    }
    @Test fun cacheKeepsDirectionsAndRejectsIncompleteRoute(){
        val cache=TourRoadCache({100L})
        val p=path(3)
        cache.put(p,route(p))
        assertNull(cache.get(p.reversed()))
        val measured=cache.measured(p)!!
        assertEquals(.2,measured[0][1],.001)
        assertFalse(measured[1][0].isFinite())
        cache.put(p.reversed(),route(p.reversed()).copy(legs=emptyList()))
        assertNull(cache.get(p.reversed()))
    }
    @Test fun preparationBudgetIsBoundedAndRecovers(){
        var now=100L
        val b=PreparationBudget({now},3,1000L)
        repeat(3){assertTrue(b.take())}
        assertFalse(b.take());assertFalse(b.available())
        now+=1001L;assertTrue(b.available());assertTrue(b.take())
    }
    @Test fun preparationCannotReuseChangedConstraintsOrOldDeparture(){
        val w=listOf(WorkStop(path(2)[1],latest=600))
        val input=TourInput(listOf(8L),w,a,null)
        val r=route(path(2));val schedule=TourEngine.evaluate(listOf(0),Routing.verifiedMatrix(listOf(0),r,2,null),w,480.0)
        val solution=TourSolution(input,listOf(0),r,schedule,480.0,100L)
        assertTrue(solution.reusableFor(input,480.5,200L))
        assertFalse(solution.reusableFor(input.copy(work=listOf(w[0].copy(latest=590))),480.5,200L))
        // Five minutes of clock drift without new waiting or late clients
        // does not invalidate already verified roads.
        assertTrue(solution.reusableFor(input,485.0,200L))
        assertFalse(solution.reusableFor(input,495.0,200L))
        assertFalse(solution.reusableFor(input,480.0,700_000L))
        assertFalse(solution.reusableFor(input.copy(origin=a.copy(latitude=a.latitude+.01)),480.0,200L))
    }
    @Test fun sharedAddressKeepsAllDistinctCustomers(){
        val b=path(2)[1]
        val stops=listOf(WorkStop(a),WorkStop(b),WorkStop(a),WorkStop(b,priority="last"))
        val points=listOf(b)+stops.map{it.point}
        val m=Array(points.size){i->DoubleArray(points.size){j->distanceMeters(points[i],points[j])/100.0}}
        val order=TourEngine.optimize(m,stops,480.0)
        assertEquals(setOf(0,1,2,3),order.toSet());assertEquals(4,order.size);assertEquals(3,order.last())
        assertEquals(1,kotlin.math.abs(order.indexOf(0)-order.indexOf(2)))
    }
    @Test fun refreshTrafficOnlyWhileCruisingAndWithinBudget(){
        val fix=GpsFix(a,8f,1_000_000_000L,15f,0f)
        val p=Progress(100.0,3.0,a,null,500.0,8000.0,0.0)
        assertTrue(TrafficRefreshPolicy.shouldRequest(360_000,0,p,fix))
        assertFalse(TrafficRefreshPolicy.shouldRequest(359_999,0,p,fix))
        assertFalse(TrafficRefreshPolicy.shouldRequest(360_000,8,p,fix))
        assertFalse(TrafficRefreshPolicy.shouldRequest(360_000,0,p.copy(toNext=50.0),fix))
        assertTrue(TrafficRefreshPolicy.accept(fix,p))
        assertFalse(TrafficRefreshPolicy.accept(fix,p.copy(routeBearing=170.0)))
        assertFalse(TrafficRefreshPolicy.accept(fix,p.copy(cross=80.0)))
    }
    @Test fun rememberedEntranceIsExplicitAndMatchesOnlySameCustomer(){
        val b=a.copy(latitude=a.latitude+.0001)
        val stop=StopEntity(position=0,latitude=a.latitude,longitude=a.longitude,label="Client Test 29600 Morlaix")
        val fix=GpsFix(b,10f,1_000_000_000L,0f)
        assertTrue(EntranceMemory.canRemember(fix,a,1000))
        assertFalse(EntranceMemory.canRemember(fix.copy(speed=8f),a,1000))
        assertFalse(EntranceMemory.canRemember(fix,a,15_000))
        val rows=EntranceMemory.save(emptyList(),stop,b)
        val candidates=listOf(Candidate(a,stop.label,true),Candidate(a,"Autre client 29600 Morlaix",true))
        val results=EntranceMemory.apply(rows,candidates)
        assertEquals(b,results[0].point);assertEquals(a,results[1].point)
        assertEquals("Entrée mémorisée",results[0].localLabel)
    }
}
