package fr.matournee.alpha

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Test

class RouteEngineTest {
    private val point = GeoPoint(48.58,-3.83)
    @Test fun adaptiveEtaRespondsToSustainedProgress(){
        val eta=AdaptiveEta()
        var estimate:Double?=null
        for(i in 0..120){
            val along=i*18.0
            estimate=eta.update(1200.0,17000.0,Progress(along,2.0,null,null,0.0,17000.0-along),i*1_000_000_000L)
        }
        val nominal=1200.0*(17000.0-2160.0)/17000.0
        assertTrue(estimate!!<nominal)
        assertTrue(estimate!!>=nominal*.8)
        eta.reset()
        assertEquals(1200.0,eta.update(1200.0,17000.0,Progress(0.0,2.0,null,null,0.0,17000.0),0L)!!,.01)
    }
    @Test fun priorityAndDirectedCosts() {
        val stops=listOf(WorkStop(point,priority="last"),WorkStop(point,priority="first"),WorkStop(point),WorkStop(point))
        val m=Array(5){i->DoubleArray(5){j->if(i==j)0.0 else 10.0}}
        m[0][2]=2.0;m[2][4]=1.0;m[4][3]=1.0;m[3][1]=1.0
        val order=TourEngine.optimize(m,stops,480.0)
        assertEquals(listOf(1,3,2,0),order)
        assertEquals(5.0,TourEngine.evaluate(order,m,stops,480.0).drive,0.001)
    }
    @Test fun lunchAndLatestTime() {
        val stops=listOf(WorkStop(point,service=12,lunchClosed=true,latest=810))
        val m=arrayOf(doubleArrayOf(0.0,5.0),doubleArrayOf(6.0,0.0))
        val r=TourEngine.evaluate(listOf(0),m,stops,710.0)
        assertEquals(840.0,r.visits[0].serviceAt,0.001)
        assertEquals(30.0,r.lateMinutes,0.001)
        assertEquals(1,r.lateCount)
        assertEquals(852.0,r.end,0.001)
    }
    @Test fun hundredAndTwentyStopPermutation() {
        val n=120
        val stops=List(n){i->WorkStop(point.copy(latitude=48.58+i*.001),priority=if(i==113)"first"else if(i==5)"last"else"auto")}
        val m=Array(n+1){i->DoubleArray(n+1){j->kotlin.math.abs(i-j)*.3+if(i==j)0.0 else 1.0}}
        val order=TourEngine.optimize(m,stops,480.0)
        assertEquals(120,order.size);assertEquals((0 until n).toSet(),order.toSet())
        assertEquals(113,order.first());assertEquals(5,order.last())
    }
    @Test fun returnLegAndCancellation() {
        val m=arrayOf(doubleArrayOf(0.0,3.0,10.0),doubleArrayOf(4.0,0.0,6.0),doubleArrayOf(10.0,6.0,0.0))
        assertEquals(9.0,TourEngine.evaluate(listOf(0),m,listOf(WorkStop(point)),480.0,2).drive,0.001)
        var cancelled=false
        try { TourEngine.optimize(m,listOf(WorkStop(point)),480.0,2){error("cancelled")} }catch(_:IllegalStateException){cancelled=true}
        assertTrue(cancelled)
    }
    @Test fun unreachableDoesNotInventRoute() {
        val m=arrayOf(doubleArrayOf(0.0,Double.POSITIVE_INFINITY),doubleArrayOf(1.0,0.0))
        assertFalse(TourEngine.evaluate(listOf(0),m,listOf(WorkStop(point)),480.0).feasible)
    }
    @Test fun matchingProgressAndOffRoute() {
        val a=GeoPoint(48.58,-3.83);val b=GeoPoint(48.581,-3.83);val c=GeoPoint(48.581,-3.828)
        val route=RoadRoute(listOf(a,b,c),distanceMeters(a,b)+distanceMeters(b,c),30.0,listOf(Maneuver(111.0,"turn","right","Rue test",null)))
        val tracker=RouteTracker(route)
        val p=tracker.project(GeoPoint(48.5805,-3.83),null)
        assertTrue(p.cross<1);assertTrue(p.along in 50.0..60.0);assertEquals("Tournez à droite",instruction(p.next))
        assertTrue(tracker.project(GeoPoint(48.5805,-3.835),p.along).cross>200)
    }
    // Fake provider: returns one synthetic leg for each input pair, rejects
    // any batch larger than three points. No public calls or real stops.
    private fun testRoute(batch:List<GeoPoint>):RoadRoute{
        val legs=batch.zipWithNext().map{RoadLeg(10.0,5.0)}
        return RoadRoute(batch,legs.sumOf{it.distance},legs.sumOf{it.seconds},legs=legs)
    }
    @Test fun adaptiveBatchesKeepEveryLegOnLargeTour()=runBlocking{
        val points=List(121){i->point.copy(latitude=point.latitude+i*.0001)}
        var attempts=0
        val route=Routing.assembleTour(points,{}){
            attempts++
            if(it.size>3)throw RoutingFailure("Test batch rejected",400)
            testRoute(it)
        }
        assertEquals(120,route.legs.size)
        assertEquals(points,route.points)
        assertEquals(600.0,route.seconds,.001)
        assertTrue(attempts in 25..240)
    }
    @Test fun parallelBatchesRetainOrderAndBoundConcurrency()=runBlocking{
        val points=List(21){i->point.copy(latitude=point.latitude+i*.0001)}
        var active=0;var peak=0
        val route=Routing.assembleTour(points,{},parallelism=2){batch->
            active++;peak=maxOf(peak,active)
            try{delay(if(batch.first()==points.first())30L else 5L);testRoute(batch)}finally{active--}
        }
        assertEquals(2,peak)
        assertEquals(points,route.points)
        assertEquals(20,route.legs.size)
    }
    @Test fun identicalStopsKeepZeroTravelLeg()=runBlocking{
        val b=point.copy(latitude=point.latitude+.01)
        val route=Routing.assembleTour(listOf(point,point,b,b),{}){
            assertEquals(2,it.size);assertNotEquals(it.first(),it.last());testRoute(it)
        }
        assertEquals(listOf(0.0,5.0,0.0),route.legs.map{it.seconds})
        assertEquals(10.0,route.distance,.001)
    }
    @Test fun rejectedSingleLegNamesItsIndexAndQuotaStopsImmediately()=runBlocking{
        val points=List(15){i->point.copy(latitude=point.latitude+i*.001)}
        try{
            Routing.assembleTour(points,{}){
                if(it.zipWithNext().any{(a,b)->a==points[6]&&b==points[7]})throw RoutingFailure("Rejected",400)
                testRoute(it)
            }
            fail("An unreachable leg must not be skipped")
        }catch(e:RoutingFailure){assertEquals(6,e.legIndex);assertEquals(400,e.status)}
        var calls=0
        try{
            Routing.assembleTour(points,{}){calls++;throw RoutingFailure("Rate limit",429)}
            fail("A quota must stop immediately")
        }catch(e:RoutingFailure){assertEquals(429,e.status)}
        assertEquals(1,calls)
    }
    @Test fun prefixSearchAndDuplicates() {
        assertTrue(SearchRank.match("Servimedi","SERVIMEDIA")>.85)
        assertTrue(SearchRank.match("gemo","Gémo")>.9)
        val a=Candidate(point,"Super U, Lanmeur",true,false,"Super U")
        val b=Candidate(point.copy(latitude=48.5801),"SUPER U 29620 Lanmeur",true,false,"Super U")
        val c=Candidate(point.copy(latitude=48.63),"Super U Pleyber-Christ",true,false,"Super U")
        assertEquals(2,SearchRank.deduplicate("super u",listOf(a,b,c),point).size)
    }
    @Test fun roadRefinementAvoidsMeasuredDetourAndKeepsAllStops(){
        val stops=List(3){WorkStop(point)}
        val estimated=arrayOf(
            doubleArrayOf(0.0,1.0,3.0,4.0),
            doubleArrayOf(1.0,0.0,1.0,2.0),
            doubleArrayOf(3.0,1.0,0.0,1.0),
            doubleArrayOf(4.0,2.0,1.0,0.0)
        )
        val proposed=TourEngine.optimize(estimated,stops,480.0)
        assertEquals(listOf(0,1,2),proposed)
        val actual=Array(4){DoubleArray(4){Double.POSITIVE_INFINITY}}
        actual[0][1]=1.0;actual[1][2]=1.0;actual[2][3]=18.0
        val refined=TourEngine.refineEstimates(estimated,actual)
        assertEquals(18.0,refined[2][3],1e-8)
        assertTrue(refined[3][2]<18.0)
        val alternative=TourEngine.optimize(refined,stops,480.0,preferred=proposed)
        assertEquals(stops.indices.toSet(),alternative.toSet())
        assertNotEquals(proposed,alternative)
        assertTrue(TourEngine.better(TourEngine.evaluate(alternative,refined,stops,480.0),TourEngine.evaluate(proposed,refined,stops,480.0)))
    }
}

