package fr.matournee.alpha

import org.junit.Assert.*
import org.junit.Test

class Rc13PreparationAndPinsTest{
    private val a=GeoPoint(48.58,-3.83)
    private val b=a.copy(latitude=a.latitude+.003)
    private fun solution():TourSolution{
        val work=listOf(WorkStop(b))
        val input=TourInput(listOf(7L),work,a,null)
        val route=RoadRoute(listOf(a,b),330.0,45.0,legs=listOf(RoadLeg(330.0,45.0)))
        val schedule=TourEngine.evaluate(listOf(0),Routing.verifiedMatrix(listOf(0),route,2,null),work,600.0)
        return TourSolution(input,listOf(0),route,schedule,600.0,100_000L)
    }
    @Test fun stationaryGpsNoiseReusesTheExactVerifiedDeparture(){
        val s=solution()
        val point=a.copy(latitude=a.latitude+.00010)
        val fix=GpsFix(point,15f,1_000_000_000L,0f)
        val requested=s.input.copy(origin=point)
        val reusable=PreparedDeparturePolicy.reusableInput(s,requested,600.1,100_100,fix,1000,true)
        assertEquals(s.input,reusable)
        assertNull(PreparedDeparturePolicy.reusableInput(s,requested,600.1,100_100,fix.copy(speed=12f),1000,true))
        assertNull(PreparedDeparturePolicy.reusableInput(s,requested,600.1,100_100,fix,16_000,true))
        assertNull(PreparedDeparturePolicy.reusableInput(s,requested,600.1,100_100,fix,1000,false))
        assertNull(PreparedDeparturePolicy.reusableInput(s,requested.copy(work=listOf(s.input.work[0].copy(service=9))),600.1,100_100,fix,1000,true))
        val farther=a.copy(latitude=a.latitude+.0003)
        assertNull(PreparedDeparturePolicy.reusableInput(s,requested.copy(origin=farther),600.1,100_100,fix.copy(point=farther),1000,true))
        assertNull(PreparedDeparturePolicy.reusableInput(s,requested,600.1,900_000,fix,1000,true))
        assertEquals(s.input,PreparedDeparturePolicy.reusableInput(s,s.input,600.1,100_100,null,0,false))
    }
    @Test fun duplicatePinOffsetsDoNotChangeWithCameraOrManualTourOrder(){
        fun row(id:Long,p:GeoPoint)=StopEntity(id=id,position=id.toInt(),latitude=p.latitude,longitude=p.longitude,label="Test $id")
        val rows=listOf(row(1,a),row(2,b),row(3,a),row(4,a))
        val offsets=NativePinLayout.offsets(rows)
        assertEquals(offsets,NativePinLayout.offsets(rows.reversed()))
        assertEquals(offsets,NativePinLayout.offsets(rows.map{it.copy(status="delivered")}))
        assertEquals(NativePinOffset(0f,0f),offsets[1L])
        assertEquals(NativePinOffset(0f,0f),offsets[2L])
        assertNotEquals(offsets[3L],offsets[4L])
        assertEquals(3,rows.filter{it.point==a}.map{offsets[it.id]}.distinct().size)
    }
    @Test fun gestureRenderBudgetReturnsToNormalAndHonorsThermalLimits(){
        assertEquals(45,DrivingCamera.renderFps(false,0f,false,false,true))
        assertEquals(30,DrivingCamera.renderFps(false,0f,false,false,false))
        assertEquals(20,DrivingCamera.renderFps(false,0f,true,false,true))
        assertEquals(12,DrivingCamera.renderFps(false,0f,true,true,true))
    }
}
