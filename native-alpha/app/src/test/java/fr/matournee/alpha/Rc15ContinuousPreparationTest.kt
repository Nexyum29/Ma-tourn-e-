package fr.matournee.alpha

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Rc15ContinuousPreparationTest{
    private val a=GeoPoint(48.58,-3.83)
    private fun path(n:Int)=List(n){i->a.copy(latitude=a.latitude+i*.0002)}
    private fun route(batch:List<GeoPoint>):RoadRoute{
        val legs=batch.zipWithNext().map{RoadLeg(20.0,12.0)}
        return RoadRoute(batch,legs.sumOf{it.distance},legs.sumOf{it.seconds},legs=legs)
    }

    @Test fun changingListDoesNotRestartLongCooldown(){
        val now=100_000L
        val d=PreparationLaunchPolicy.Decision.START
        // New addresses repeatedly confirmed, previous pass just stopped:
        // only the half-second edit settling delay, never 15 or 25 seconds.
        repeat(25){i->
            val t=now+i*1100
            assertEquals(PreparationLaunchPolicy.Decision.DEBOUNCE,
                PreparationLaunchPolicy.decide(false,false,t-100,t,t,0,true))
            assertEquals(d,PreparationLaunchPolicy.decide(false,false,t-100,t,t+500,0,true))
        }
        assertEquals(d,PreparationLaunchPolicy.decide(true,false,0,now,now,0,true))
        assertEquals(PreparationLaunchPolicy.Decision.RETRY,PreparationLaunchPolicy.decide(true,false,0,now,now,now+90_000,true))
    }

    @Test fun editDuringHttpKeepsCompletedBatchAndStopsObsoletePass()=runBlocking{
        val epoch=PreparationEpoch();val token=epoch.current()
        val points=path(30);val cache=TourRoadCache({100L})
        var requests=0
        try{
            Routing.assembleTour(points,{epoch.check(token)},cache=cache){batch->
                epoch.check(token);requests++
                if(requests==2)epoch.changed() // edit happens while the HTTP response is on its way
                route(batch)
            }
            fail("An obsolete proposal must stop")
        }catch(_:PreparationObsolete){}
        assertEquals(2,requests)
        assertNotNull(cache.get(points.subList(0,2)))
        assertNotNull(cache.get(points.subList(1,10)))
        val newer=points+listOf(a.copy(latitude=a.latitude+.01))
        val newToken=epoch.current()
        val assembled=Routing.assembleTour(newer,{epoch.check(newToken)},cache=cache){batch->requests++;route(batch)}
        assertEquals(newer.size-1,assembled.legs.size)
        assertEquals(5,requests) // cached first two portions are not requested again
    }

    @Test fun manualOptimizationJoinsOnlyMatchingCurrentPreparation(){
        val points=path(4)
        val input=TourInput(listOf(1L,2L,3L),points.drop(1).map{WorkStop(it)},a,null)
        assertTrue(PreparedDeparturePolicy.canPromote(input,input,null,0,false))
        val jitter=a.copy(latitude=a.latitude+.0001)
        val fix=GpsFix(jitter,15f,1_000_000_000L,0f)
        assertTrue(PreparedDeparturePolicy.canPromote(input,input.copy(origin=jitter),fix,1000,true))
        assertFalse(PreparedDeparturePolicy.canPromote(input,input.copy(origin=jitter),fix,1000,false))
        assertFalse(PreparedDeparturePolicy.canPromote(input,input.copy(origin=jitter),fix.copy(speed=10f),1000,true))
        assertFalse(PreparedDeparturePolicy.canPromote(input,input.copy(work=input.work.map{it.copy(service=9)}),null,0,true))
        assertFalse(PreparedDeparturePolicy.canPromote(input,input.copy(ids=listOf(1L,3L,2L)),null,0,true))
    }

    @Test fun incrementalOrderPreservesEveryCustomerAndPriority(){
        val p=path(5)
        val work=listOf(WorkStop(p[1],priority="first"),WorkStop(p[2]),WorkStop(p[3],priority="last"))
        val input=TourInput(listOf(1L,2L,3L),work,a,null)
        val r=route(p.take(4))
        val schedule=TourEngine.evaluate(listOf(0,1,2),Routing.verifiedMatrix(listOf(0,1,2),r,4,null),work,600.0)
        val s=TourSolution(input,listOf(0,1,2),r,schedule,600.0,100L)
        val next=TourInput(listOf(3L,4L,1L,2L),listOf(work[2],WorkStop(p[4]),work[0],work[1]),a,null)
        val estimate=Routing.estimateMatrix(next.points).minutes
        val preferred=IncrementalOrder.preferred(s,next,estimate,600.0)!!
        assertEquals(setOf(0,1,2,3),preferred.toSet())
        assertEquals(4,preferred.size)
        assertEquals(2,preferred.first());assertEquals(0,preferred.last())
        val final=TourEngine.optimize(estimate,next.work,600.0,preferred=preferred)
        assertEquals(preferred.toSet(),final.toSet())
        assertEquals(2,final.first());assertEquals(0,final.last())
    }

    @Test fun backgroundRetryRemainsBoundedAndFast(){
        assertEquals(8000L,PreparationLaunchPolicy.retryDelay(1))
        assertEquals(16000L,PreparationLaunchPolicy.retryDelay(2))
        assertEquals(60000L,PreparationLaunchPolicy.retryDelay(9))
    }
}
