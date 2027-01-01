package fr.matournee.alpha

import org.junit.Assert.*
import org.junit.Test

class NavigationRc7Test {
    private val a=GeoPoint(48.58,-3.83)
    private val b=GeoPoint(48.5802,-3.83)
    @Test fun motionDoesNotJumpOrExtrapolate(){
        val motion=NavigationMotion()
        motion.accept(GpsFix(a,5f,1_000_000_000L,15f,350f),a,null,1000L)
        motion.accept(GpsFix(b,5f,2_000_000_000L,15f,10f),b,null,2000L)
        val halfway=motion.pose(2500L)!!
        assertEquals((a.latitude+b.latitude)/2,halfway.point.latitude,1e-8)
        assertTrue(DisplayLocation.headingDelta(halfway.bearing!!,0.0)<1)
        assertEquals(b,motion.pose(6000L)!!.point)
        assertFalse(motion.moving(6000L))
    }
    @Test fun zoomAnticipatesFastRoadAndUpcomingTurn(){
        val slow=DrivingCamera.zoom(5f,1500.0);val fast=DrivingCamera.zoom(22f,1500.0)
        assertTrue(fast<slow)
        assertTrue(DrivingCamera.zoom(22f,40.0)>fast)
        assertEquals(252,DrivingCamera.paddingTop(1000,400))
    }
    @Test fun routeChoicePrefersActualProviderTimeAndDoesNotInventAlternatives(){
        val left=GeoPoint(48.59,-3.85);val right=GeoPoint(48.59,-3.80)
        val slow=RoadRoute(listOf(a,left,b),9800.0,900.0,engine="osrm")
        val fast=RoadRoute(listOf(a,right,b),7700.0,540.0,engine="valhalla")
        assertEquals(listOf(fast,slow),RouteChoice.rank(listOf(slow,fast)))
        val same=fast.copy(seconds=570.0)
        assertEquals(listOf(fast),RouteChoice.rank(listOf(same,fast)))
    }
    @Test fun remainingTimeUsesSegmentSpeeds(){
        val route=RoadRoute(listOf(a,b),1000.0,120.0,timing=listOf(TimedSpan(500.0,90.0),TimedSpan(1000.0,30.0)))
        assertEquals(30.0,route.remainingTime(500.0,1000.0)!!,.01)
        assertEquals(15.0,route.remainingTime(750.0,1000.0)!!,.01)
        assertEquals(0.0,route.remainingTime(1000.0,1000.0)!!,.01)
    }
    @Test fun navigationIgnoresNameOnlyTransitionsAndKeepsCurrentRoad(){
        val c=GeoPoint(48.581,-3.83)
        val route=RoadRoute(listOf(a,b,c),111.0,14.0,listOf(
            Maneuver(0.0,"depart","","D786",null),Maneuver(24.0,"new name","straight","D786",null),
            Maneuver(80.0,"turn","left","Rue du bourg",null),Maneuver(111.0,"arrive","","",null)))
        val p=RouteTracker(route).project(GeoPoint(48.5801,-3.83),null)
        assertEquals("D786",p.currentRoad)
        assertEquals("Tournez à gauche",instruction(p.next))
        assertTrue(p.toNext>60)
    }
    @Test fun planningCameraAlwaysFlatAndNavigationHasPerspective(){
        assertEquals(0.0,DrivingCamera.pitch(false,false),0.0)
        assertEquals(0.0,DrivingCamera.pitch(false,true),0.0)
        assertEquals(0.0,DrivingCamera.pitch(true,true),0.0)
        assertEquals(50.0,DrivingCamera.pitch(true,false),0.0)
    }
    @Test fun renderBudgetAdaptsToMotionAndHeat(){
        assertTrue(DrivingCamera.frameIntervalMs(0f,false)>DrivingCamera.frameIntervalMs(20f,false))
        assertTrue(DrivingCamera.frameIntervalMs(20f,true)>DrivingCamera.frameIntervalMs(20f,false))
        assertEquals(33L,DrivingCamera.frameIntervalMs(20f,false))
    }
    @Test fun locationBudgetKeepsDrivingResponsiveAndFallsBackOnlyWhenNeeded(){
        assertEquals(1000L,LocationBudget.intervalMs(true,"fused"))
        assertEquals(2500L,LocationBudget.intervalMs(false,"fused"))
        assertFalse(LocationBudget.shouldFallback(true,7000,null,Long.MAX_VALUE))
        assertFalse(LocationBudget.shouldFallback(true,9000,12f,1000))
        assertTrue(LocationBudget.shouldFallback(true,9000,125f,1000))
    }
    @Test fun staleGpsFixDoesNotMoveDisplayBackwards(){
        val m=NavigationMotion()
        m.accept(GpsFix(a,5f,2_000_000_000L,15f,0f),a,null,1000L)
        m.accept(GpsFix(b,5f,1_000_000_000L,15f,0f),b,null,2000L)
        assertEquals(a,m.pose(4000L)!!.point)
    }
}
