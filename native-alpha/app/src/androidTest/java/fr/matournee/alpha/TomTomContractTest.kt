package fr.matournee.alpha

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TomTomContractTest {
    private val a=GeoPoint(48.57,-3.85)
    private val b=GeoPoint(48.572,-3.85)
    private fun sample()=JSONObject("""{"routes":[{"summary":{"lengthInMeters":222,"travelTimeInSeconds":60,"trafficDelayInSeconds":12},"legs":[{"points":[{"latitude":48.57,"longitude":-3.85},{"latitude":48.571,"longitude":-3.85},{"latitude":48.572,"longitude":-3.85}]}],"guidance":{"instructions":[{"maneuver":"DEPART","routeOffsetInMeters":0,"travelTimeInSeconds":0,"street":"D 786","message":"Continuez"},{"maneuver":"TURN_LEFT","routeOffsetInMeters":111,"travelTimeInSeconds":35,"street":"Rue de test","message":"Tournez à gauche"},{"maneuver":"ARRIVE","routeOffsetInMeters":222,"travelTimeInSeconds":60,"message":"Vous êtes arrivé"}]},"sections":[{"sectionType":"SPEED_LIMIT","startPointIndex":0,"endPointIndex":1,"maxSpeedLimitInKmh":70},{"sectionType":"SPEED_LIMIT","startPointIndex":1,"endPointIndex":2,"maxSpeedLimitInKmh":50},{"sectionType":"TRAFFIC","startPointIndex":1,"endPointIndex":2,"delayInSeconds":12,"magnitudeOfDelay":3},{"sectionType":"SPEED_LIMIT","startPointIndex":3,"endPointIndex":7,"maxSpeedLimitInKmh":999}]}]}""")

    @Test fun liveRouteDecode() {
        val route=TomTomDecoder.decode(sample(),a,b).single()
        assertEquals("tomtom",route.engine)
        assertEquals(222.0,route.distance,.01)
        assertEquals(60.0,route.seconds,.01)
        assertEquals(12,route.trafficDelaySeconds)
        assertEquals(70,route.speedAt(30.0))
        assertEquals(50,route.speedAt(160.0))
        assertNull(route.speedAt(0.0))
        assertEquals(1,route.trafficSections.size)
        assertEquals(12,route.trafficSections.first().delaySeconds)
        assertEquals("Tournez à gauche",instruction(route.maneuvers[1]))
        assertEquals(60.0,route.remainingTime(0.0,distanceMeters(a,b))!!,.01)
        assertEquals(25.0,route.remainingTime(distanceMeters(a,b)/2,distanceMeters(a,b))!!,.25)
        assertTrue(TomTomDecoder.decode(sample(),GeoPoint(48.90,-3.85),b).isEmpty())
    }

    @Test fun incompleteTrafficNotInvented() {
        val json=sample()
        json.getJSONArray("routes").getJSONObject(0).getJSONObject("summary").remove("trafficDelayInSeconds")
        assertNull(TomTomDecoder.decode(json,a,b).single().trafficDelaySeconds)
        json.getJSONArray("routes").getJSONObject(0).remove("guidance")
        assertTrue(TomTomDecoder.decode(json,a,b).isEmpty())
    }

    @Test fun professionalSearchFiltersSector() {
        val json=JSONObject("""{"results":[{"poi":{"name":"Commerce Test"},"address":{"freeformAddress":"1 rue de test, 29600 Morlaix","postalCode":"29600","countryCode":"FR"},"position":{"lat":48.57,"lon":-3.85}},{"poi":{"name":"Autre commerce"},"address":{"freeformAddress":"75001 Paris","postalCode":"75001","countryCode":"FR"},"position":{"lat":48.85,"lon":2.35}},{"poi":{"name":"Sans position"},"address":{"freeformAddress":"29600 Morlaix","postalCode":"29600","countryCode":"FR"}}]}""")
        val results=TomTomDecoder.places(json,setOf("29600"))
        assertEquals(1,results.size);assertTrue(results.single().isPro)
        assertTrue(results.single().name.contains("Commerce Test"))
        assertTrue(results.single().name.contains("29600 Morlaix"))
    }

    @Test fun liveProviderRouteContract() {
        val assets=InstrumentationRegistry.getInstrumentation().context.assets
        val fixture=assets.open("tomtom-live-route-contract.json").bufferedReader().use{it.readText()}
        val rows=JSONArray(fixture);assertTrue(rows.length()>=3)
        for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i);val pair=row.getJSONArray("points")
            fun point(k:Int)=pair.getJSONArray(k).let{GeoPoint(it.getDouble(0),it.getDouble(1))}
            val routes=TomTomDecoder.decode(row.getJSONObject("data"),point(0),point(1))
            assertTrue("Real TomTom response #${i+1} rejected",routes.isNotEmpty())
            assertTrue(routes.all{it.engine=="tomtom"&&it.seconds>0&&it.distance>0&&it.maneuvers.isNotEmpty()&&it.trafficDelaySeconds!=null})
            assertTrue(routes.zipWithNext().all{(a,b)->a.seconds<=b.seconds})
        }
    }

    @Test fun relayHttpDiagnostic() {
        assertEquals(RelayState.ACTIVE,TomTomRelay.classifyHttp(200))
        assertEquals(RelayState.FORBIDDEN,TomTomRelay.classifyHttp(401))
        assertEquals(RelayState.FORBIDDEN,TomTomRelay.classifyHttp(403))
        assertEquals(RelayState.QUOTA,TomTomRelay.classifyHttp(429))
        assertEquals(RelayState.SERVER,TomTomRelay.classifyHttp(503))
        assertEquals(RelayState.REQUEST,TomTomRelay.classifyHttp(400))
    }
}
