package fr.matournee.alpha

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Rc14PreparationTest{
    private val a=GeoPoint(48.58,-3.83)
    private fun path(n:Int)=List(n){i->a.copy(latitude=a.latitude+i*.0002)}
    private fun route(batch:List<GeoPoint>):RoadRoute{
        val legs=batch.zipWithNext().map{RoadLeg(20.0,12.0)}
        return RoadRoute(batch,legs.sumOf{it.distance},legs.sumOf{it.seconds},legs=legs)
    }

    @Test fun speculativeBudgetRefillsOneLotWithoutThirtyMinuteCliff(){
        var now=100L
        val budget=PreparationBudget({now})
        repeat(42){assertTrue(budget.take())}
        assertFalse(budget.take())
        val wait=budget.untilAvailableMs()
        assertEquals(5_000L,wait)
        now+=wait-1
        assertFalse(budget.available())
        now++
        assertTrue(budget.take())
        assertFalse(budget.take())
        now+=1_800_000L
        repeat(42){assertTrue(budget.take())}
        assertFalse(budget.take())
    }

    @Test fun editingReserveLeavesEnoughForLoadedHundredStopTour()=runBlocking{
        var now=100L
        val budget=PreparationBudget({now})
        val reserve=PreparationLaunchPolicy.reserve(false)
        assertEquals(0,reserve)
        // Sustained editing no longer exhausts an artificially reserved pool.
        repeat(30){assertTrue(budget.take());now+=5000L}
        assertTrue(budget.available())
        assertFalse(PreparationLaunchPolicy.settled(false,499L))
        assertTrue(PreparationLaunchPolicy.settled(false,500L))
        assertTrue(PreparationLaunchPolicy.settled(true,0L))
        val points=path(101);val cache=TourRoadCache({now});var calls=0
        suspend fun prepare()=Routing.assembleTour(points,{},cache=cache){batch->
            assertTrue(budget.take(PreparationLaunchPolicy.reserve(true)));calls++;route(batch)
        }
        assertEquals(100,prepare().legs.size)
        assertTrue(calls in 12..42)
        val before=calls
        assertEquals(100,prepare().legs.size)
        assertEquals(before,calls)
    }

    @Test fun interruptedPreparationResumesUsingVerifiedRoadBatches()=runBlocking{
        var now=100L
        val budget=PreparationBudget({now},3,3000L)
        val cache=TourRoadCache({now})
        val points=path(33);val fetched=mutableListOf<List<GeoPoint>>()
        suspend fun prepare()=Routing.assembleTour(points,{},cache=cache){batch->
            if(!budget.take())throw PreparationPaused()
            fetched.add(batch.toList());route(batch)
        }
        try{prepare();fail("Expected local preparation pause")}catch(_:PreparationPaused){}
        assertEquals(3,fetched.size)
        assertFalse(budget.available())
        val first=fetched.toList()
        now+=2000
        val completed=prepare()
        assertEquals(32,completed.legs.size)
        assertEquals(5,fetched.size)
        assertTrue(fetched.drop(3).none{it in first})
    }

    @Test fun safeClockDriftReusesRoadsButLunchOrNewLateClientInvalidates(){
        fun solution(work:WorkStop,departure:Double):TourSolution{
            val p=listOf(a,work.point);val r=route(p)
            val input=TourInput(listOf(1L),listOf(work),a,null)
            val schedule=TourEngine.evaluate(listOf(0),Routing.verifiedMatrix(listOf(0),r,2,null),input.work,departure)
            return TourSolution(input,listOf(0),r,schedule,departure,100_000L)
        }
        val point=path(2)[1]
        val stable=solution(WorkStop(point,latest=840),600.0)
        assertTrue(stable.reusableFor(stable.input,606.0,110_000L))
        val close=solution(WorkStop(point,lunchClosed=true,service=2),715.0)
        assertFalse(close.reusableFor(close.input,719.0,110_000L))
        val late=solution(WorkStop(point,latest=603),600.0)
        assertFalse(late.reusableFor(late.input,604.0,110_000L))
        assertFalse(stable.reusableFor(stable.input.copy(work=listOf(stable.input.work[0].copy(latest=605))),606.0,110_000L))
        assertFalse(stable.reusableFor(stable.input,606.0,800_000L))
    }

    @Test fun actualProviderRetryAfterIsNeverShortenedByLocalBudget(){
        assertEquals(900_000L,RoutingRetryPolicy.delayMs("900",0L))
        assertEquals(10_000L,RoutingRetryPolicy.delayMs(null,0L))
        assertEquals(2_000L,RoutingRetryPolicy.delayMs("0",0L))
        val now=java.time.Instant.parse("2027-01-02T10:00:00Z").toEpochMilli()
        assertEquals(900_000L,RoutingRetryPolicy.delayMs("Sat, 02 Jan 2027 10:15:00 GMT",now))
        assertEquals(PreparationLaunchPolicy.Decision.RETRY,
            PreparationLaunchPolicy.decide(true,false,0L,0L,100L,900_000L,false))
    }
}
