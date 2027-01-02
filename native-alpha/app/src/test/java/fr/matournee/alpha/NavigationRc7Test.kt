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
        assertEquals(348,DrivingCamera.paddingTop(1000,400))
        assertEquals(0,DrivingCamera.paddingTop(100,400))
        assertEquals(20,DrivingCamera.paddingTop(1000,880))
    }
    @Test fun routeChoicePrefersActualProviderTimeAndDoesNotInventAlternatives(){
        val left=GeoPoint(48.59,-3.85);val right=GeoPoint(48.59,-3.80)
        val slow=RoadRoute(listOf(a,left,b),9800.0,900.0,engine="osrm")
        val fast=RoadRoute(listOf(a,right,b),7700.0,540.0,engine="valhalla")
        assertEquals(listOf(fast,slow),RouteChoice.rank(listOf(slow,fast)))
        val same=fast.copy(seconds=570.0)
        assertEquals(listOf(fast),RouteChoice.rank(listOf(same,fast)))
    }
    @Test fun alternateOnlyWhenUsefulAndPrimaryAlwaysRetained(){
        val first=RoadRoute(listOf(a,b),10000.0,1200.0,engine="tomtom")
        val tenMinutesSlower=first.copy(distance=9500.0,seconds=1800.0)
        val slightlySlower=first.copy(distance=11000.0,seconds=1240.0)
        val shorter=first.copy(distance=8500.0,seconds=1290.0)
        assertEquals(listOf(first),RouteChoice.visible(listOf(first,tenMinutesSlower)))
        assertEquals(listOf(first,slightlySlower),RouteChoice.visible(listOf(first,slightlySlower)))
        assertEquals(listOf(first,shorter),RouteChoice.visible(listOf(first,shorter)))
        val wasteful=first.copy(distance=11000.0,seconds=1280.0)
        assertEquals(listOf(first,shorter),RouteChoice.rankUseful(listOf(wasteful,shorter,first)))
        assertEquals(listOf(first),RouteChoice.visible(listOf(first,first.copy(seconds=1100.0))))
        assertTrue(RouteChoice.usefulAlternative(first,first.copy(distance=10500.0,seconds=1080.0)))
        assertEquals(emptyList<RoadRoute>(),RouteChoice.visible(emptyList()))
    }
    @Test fun fixedReturnRequiresTwoDistinctSlowFixesAndRejectsDetours(){
        val gate=ReturnArrival()
        val fix=GpsFix(a,10f,1_000_000_000L,0f)
        val near=Progress(100.0,4.0,a,null,5.0,12.0)
        assertFalse(gate.accept(fix,a,near,true,100L))
        assertFalse(gate.accept(fix,a,near,true,100L))
        assertTrue(gate.accept(fix.copy(elapsedNanos=2_000_000_000L),a,near,true,100L))
        gate.reset()
        assertFalse(gate.accept(fix,a,near.copy(remaining=400.0),true,100L))
        assertFalse(gate.accept(fix.copy(elapsedNanos=2_000_000_000L),a,near.copy(remaining=400.0),true,100L))
        assertFalse(gate.accept(fix.copy(speed=12f),a,near,true,100L))
        assertFalse(gate.accept(fix.copy(accuracy=45f),a,near,true,100L))
        assertFalse(gate.accept(fix,b,null,false,100L))
        assertFalse(gate.accept(fix,a,null,false,100L))
        assertTrue(gate.accept(fix.copy(elapsedNanos=2_000_000_000L),a,null,false,100L))
        val ret=Guidance(RETURN_TARGET_ID,returnDestination=Candidate(a,"Retour"))
        assertTrue(ret.isReturn)
        assertEquals(a,ret.destination(emptyList()))
        assertFalse(DeliveryAction.valid(ret,RETURN_TARGET_ID,ret.session,"delivered"))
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
    @Test fun stationaryGpsNoiseDoesNotMoveTheVehicle(){
        val m=NavigationMotion()
        val nearby=GeoPoint(a.latitude+.00005,a.longitude)
        m.accept(GpsFix(a,18f,1_000_000_000L,0f),a,null,1000L)
        m.accept(GpsFix(nearby,18f,2_000_000_000L,0f),nearby,null,2000L)
        assertEquals(a,m.pose(4000L)!!.point)
    }
    @Test fun rc9RenderBudgetPreservesMovingFramesAndLimitsHeat(){
        assertEquals(30,DrivingCamera.renderFps(true,18f,false,false))
        assertEquals(15,DrivingCamera.renderFps(true,0f,false,false))
        assertEquals(20,DrivingCamera.renderFps(true,18f,true,false))
        assertEquals(12,DrivingCamera.renderFps(true,18f,true,true))
        assertEquals(30,DrivingCamera.renderFps(false,0f,false,false))
    }
    @Test fun arrivalNeedsFreshAccurateSlowGpsAndNoLongDetour(){
        val fix=GpsFix(a,12f,1_000_000_000L,0f)
        val near=Progress(100.0,10.0,a,null,20.0,25.0)
        assertTrue(ArrivalPolicy.near(fix,b,near,1000L))
        assertTrue(ArrivalPolicy.near(fix,b,null,1000L))
        assertFalse(ArrivalPolicy.near(fix,b,null,16000L))
        assertFalse(ArrivalPolicy.near(fix.copy(accuracy=45f),b,near,1000L))
        assertFalse(ArrivalPolicy.near(fix.copy(speed=12f),b,near,1000L))
        assertFalse(ArrivalPolicy.near(fix,b,near.copy(remaining=400.0),1000L))
        assertFalse(ArrivalPolicy.near(fix,GeoPoint(48.59,-3.83),null,1000L))
    }
    @Test fun liveTrafficEstimateRemainsCloseToProviderTime(){
        val live=AdaptiveEta()
        val normal=AdaptiveEta()
        var liveResult=0.0;var normalResult=0.0;var base=0.0
        for(i in 0..80){
            val along=i*30.0
            base=600.0-along/10.0
            val p=Progress(along,0.0,a,null,100.0,6000.0-along,providerRemainingSeconds=base)
            liveResult=live.update(600.0,6000.0,p,(i+1)*1_000_000_000L,true)!!
            normalResult=normal.update(600.0,6000.0,p,(i+1)*1_000_000_000L)!!
        }
        assertTrue(liveResult>normalResult)
        assertTrue(liveResult>=base*.9)
    }
}
