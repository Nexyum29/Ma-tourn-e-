package fr.matournee.alpha

import org.junit.Assert.*
import org.junit.Test

class Rc12NavigationDisplayTest {
    private val a=GeoPoint(48.58,-3.83)
    private val b=GeoPoint(48.59,-3.83)
    private val c=GeoPoint(48.60,-3.83)
    private val d=GeoPoint(48.61,-3.83)
    private fun stop(id:Long,point:GeoPoint,service:Int=2,lunch:Boolean=false)=
        StopEntity(id=id,position=id.toInt(),latitude=point.latitude,longitude=point.longitude,label="Client $id",serviceMinutes=service,lunchClosed=lunch)
    private val rows=listOf(stop(1,a,3),stop(2,b,5,true),stop(3,c,2),stop(4,d,2))
    private val route=RoadRoute(listOf(a,b,c,d),4000.0,720.0,legs=listOf(RoadLeg(1000.0,60.0),
        RoadLeg(1000.0,120.0),RoadLeg(1000.0,180.0),RoadLeg(1000.0,360.0)))
    private val forecast=NavigationForecast.from(rows.map{it.id},rows,route)
    @Test fun liveArrivalForecastIncludesServiceAndLunchAndSurvivesDelivery(){
        val result=NavigationArrivals.predict(rows,1L,60.0,714.0,2,forecast)
        assertEquals(715.0,result[1L]!!.minute,.001)
        assertEquals(720.0,result[2L]!!.minute,.001)
        assertEquals(848.0,result[3L]!!.minute,.001)
        assertEquals(856.0,result[4L]!!.minute,.001)
        val after=rows.map{if(it.id==1L)it.copy(status="delivered")else it}
        val live=NavigationArrivals.predict(after,2L,120.0,845.0,2,forecast)
        assertFalse(live.containsKey(1L))
        assertEquals(847.0,live[2L]!!.minute,.001)
        assertEquals(855.0,live[3L]!!.minute,.001)
        assertEquals(863.0,live[4L]!!.minute,.001)
    }
    @Test fun arrivalForecastDoesNotInventChangedOrMissingRoadLinks(){
        val changed=listOf(rows[0],rows[2],rows[1],rows[3])
        assertEquals(setOf(1L),NavigationArrivals.predict(changed,1L,60.0,600.0,2,forecast).keys)
        val moved=rows.map{if(it.id==2L)it.copy(latitude=it.latitude+.0005)else it}
        assertEquals(setOf(1L),NavigationArrivals.predict(moved,1L,60.0,600.0,2,forecast).keys)
        assertTrue(NavigationArrivals.predict(rows,1L,null,600.0,2,forecast).isEmpty())
        assertTrue(NavigationArrivals.predict(rows,2L,60.0,600.0,2,forecast).isEmpty())
        assertEquals(setOf(1L),NavigationArrivals.predict(rows,1L,60.0,600.0,2,null).keys)
    }
    @Test fun liveRemainingUsesProviderAndRejectsMissingProgress(){
        val p=Progress(100.0,2.0,b,null,200.0,2000.0,providerRemainingSeconds=300.0)
        val g=Guidance(1L,listOf(route),progress=p,busy=false,estimatedSeconds=250.0)
        assertEquals(250.0,NavigationArrivals.remaining(g)!!,.001)
        assertEquals(300.0,NavigationArrivals.remaining(g.copy(estimatedSeconds=null))!!,.001)
        assertNull(NavigationArrivals.remaining(g.copy(progress=null)))
    }
    @Test fun alternativeBadgeUsesSignedComparableTimesAndDistinctGeometry(){
        val primary=RoadRoute(listOf(a,b,c,d),4000.0,600.0)
        val alt=RoadRoute(listOf(a,b.copy(longitude=-3.82),c.copy(longitude=-3.82),d),5000.0,780.0)
        assertEquals("+3 min",AlternativeBadges.label(primary,alt))
        assertEquals("−3 min",AlternativeBadges.label(alt,primary))
        assertEquals("Même durée",AlternativeBadges.label(primary,alt.copy(seconds=610.0)))
        val badge=AlternativeBadges.badges(listOf(primary,alt),0).single()
        assertEquals(1,badge.index);assertEquals("+3 min",badge.label)
        assertTrue(badge.anchors.isNotEmpty())
        assertTrue(badge.anchors.all{it.longitude>-3.83})
        val reversed=AlternativeBadges.badges(listOf(primary,alt),1).single()
        assertEquals(0,reversed.index);assertTrue(reversed.faster)
        assertTrue(AlternativeBadges.badges(listOf(primary,primary),0).isEmpty())
        assertNull(AlternativeBadges.label(primary,alt.copy(seconds=Double.NaN)))
    }
}
