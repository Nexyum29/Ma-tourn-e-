package fr.matournee.alpha

import org.junit.Assert.*
import org.junit.Test

class RouteEngineTest {
    private val point = GeoPoint(48.58,-3.83)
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
    @Test fun prefixSearchAndDuplicates() {
        assertTrue(SearchRank.match("Servimedi","SERVIMEDIA")>.85)
        assertTrue(SearchRank.match("gemo","Gémo")>.9)
        val a=Candidate(point,"Super U, Lanmeur",true,false,"Super U")
        val b=Candidate(point.copy(latitude=48.5801),"SUPER U 29620 Lanmeur",true,false,"Super U")
        val c=Candidate(point.copy(latitude=48.63),"Super U Pleyber-Christ",true,false,"Super U")
        assertEquals(2,SearchRank.deduplicate("super u",listOf(a,b,c),point).size)
    }
}
