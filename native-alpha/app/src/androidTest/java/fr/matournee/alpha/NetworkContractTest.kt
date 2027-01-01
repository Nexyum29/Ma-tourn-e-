package fr.matournee.alpha

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkContractTest {
    @Test fun poiPostalMetadataAndCompletion(){
        val geo=JSONObject("""{"features":[{"geometry":{"type":"Point","coordinates":[-3.85,48.57]},"properties":{"name":"Test Commerce","label":"Test Commerce","postcode":"29600","city":"Morlaix","type":"poi"}}]}""")
        val hits=Geocoding.candidates(geo,true)
        assertEquals(1,hits.size);assertTrue(hits.first().name.contains("29600 Morlaix"));assertTrue(hits.first().isPro)
        val completion=JSONObject("""{"results":[{"name":"Test Commerce","fulltext":"Test Commerce","zipcode":"29600","city":"Morlaix","x":-3.85,"y":48.57},{"name":"Autre","zipcode":"75001","x":2.34,"y":48.86},{"name":"Sans coordonnées","zipcode":"29600"}]}""")
        val rows=Geocoding.completionCandidates(completion,setOf("29600"));assertEquals(1,rows.size);assertTrue(rows.first().name.contains("29600 Morlaix"))
    }
    @Test fun ignUnitsAndVerifiedSchedule(){
        val json=JSONObject("""{"distanceUnit":"kilometer","timeUnit":"minute","distance":1.0,"duration":2.0,"geometry":{"type":"LineString","coordinates":[[-3.85,48.57],[-3.84,48.57],[-3.83,48.57]]},"portions":[{"distance":0.6,"duration":1.2},{"distance":0.4,"duration":0.8}]}""")
        val route=Routing.decodeIgn(json,2,false);assertEquals(1000.0,route.distance,.01);assertEquals(120.0,route.seconds,.01)
        val matrix=Routing.verifiedMatrix(listOf(0,1),route,3,null);assertEquals(1.2,matrix[0][1],.01);assertEquals(.8,matrix[1][2],.01);assertTrue(matrix[0][2].isInfinite())
        try{Routing.decodeIgn(json,1,false);fail("Missing intermediate leg accepted")}catch(_:RoutingFailure){}
    }
    // Live, low-volume contracts using only synthetic/public places. No user
    // account, delivery coordinates or real itinerary is sent from CI.
    @Test fun knownLocalPrefix(){
        assertEquals("Servimedia",Geocoding.expandKnownPrefix("Servimedi",setOf("29410")))
        assertEquals("Servimedi",Geocoding.expandKnownPrefix("Servimedi",setOf("75001")))
        assertEquals("Servimedia",Geocoding.expandKnownPrefix("Ser",setOf("29410")))
        assertEquals("Décathlon",Geocoding.expandKnownPrefix("Decath",setOf("29600")))
        assertEquals("saint martin",SearchRank.normalize("St Martin"))
        assertTrue(SearchRank.match("decath","Décathlon")>.9)
    }
    @Test fun publicBusinessSearch()=runBlocking{
        Geocoding.initialize(ApplicationProvider.getApplicationContext<Context>())
        val center=GeoPoint(48.50,-3.87)
        // Test the prefix first, without a previous full-name search warming the cache.
        val prefix=Geocoding.search("Servimedi","poi",center,setOf("29410"))
        assertTrue("Public business prefix returned no matching business",prefix.any{it.isPro&&SearchRank.normalize(it.name).contains("servimedia")&&it.name.contains("29410")})
        val hits=Geocoding.search("Servimedia Pleyber-Christ","poi",center,setOf("29410"))
        assertTrue("Public professional search returned no matching business",hits.any{it.isPro&&SearchRank.normalize(it.name).contains("servimedia")&&it.name.contains("29410")})
    }
    @Test fun partialBrandAndTownSearch()=runBlocking{
        Geocoding.initialize(ApplicationProvider.getApplicationContext<Context>())
        val hits=Geocoding.search("decath st martin","all",GeoPoint(48.57,-3.86),setOf("29600"))
        assertTrue("Décathlon Saint-Martin-des-Champs missing from prefix search",hits.any{it.isPro&&SearchRank.normalize(it.name).contains("decathlon")&&it.name.contains("29600")&&SearchRank.normalize(it.name).contains("saint martin des champs")})
    }
    @Test fun regionalCatalogueAndPostalShapes(){
        val context=ApplicationProvider.getApplicationContext<Context>()
        val count=LocalPoiIndex.count(context)
        assertTrue("Regional OSM index missing, count=$count assets=${context.assets.list("")?.joinToString()}",count>5000)
        val rows=PostalCatalogue.load(context)
        assertTrue("Postal geometry missing",rows.count{it.geometry!=null}>250)
        assertNotNull(rows.firstOrNull{it.code=="29600"}?.geometry)
        val near=GeoPoint(48.57,-3.86)
        val hits=LocalPoiIndex.suggest(context,"decath st martin",near,setOf("29600"),"all")
        assertTrue("Regional prefix index missing Décathlon",hits.any{SearchRank.normalize(it.name).contains("decathlon")})
        assertTrue(LocalPoiIndex.suggest(context,"decath st martin",near,setOf("75001"),"all").isEmpty())
    }
    @Test fun madeleineBusinessAndAddress()=runBlocking{
        Geocoding.initialize(ApplicationProvider.getApplicationContext<Context>())
        val center=GeoPoint(48.58,-3.83)
        val hits=Geocoding.search("tabac de la madeleine morlaix","all",center,setOf("29600","29410"))
        assertTrue("Missing Tabac de la Madeleine",hits.any{it.isPro&&SearchRank.normalize(it.name).contains("tabac de la madeleine")&&it.name.contains("29600")})
        assertFalse("Unrelated nurse practice",hits.any{it.isPro&&SearchRank.normalize(it.name).contains("infirmier")})
        val address=Geocoding.search("4 Bellevue de la Madeleine Morlaix","address",center,setOf("29410","29600"))
        assertTrue("Exact street number missing",address.any{SearchRank.normalize(it.name).startsWith("4 bellevue de la madeleine")&&it.name.contains("29600")})
    }
    @Test fun verifiedRegistryAliasRejectsWrongBranches(){
        val json=JSONObject("""{"results":[{"matching_etablissements":[{"siret":"99999999900001","etat_administratif":"A","code_postal":"29410","latitude":"48.50","longitude":"-3.87"},{"siret":"33864748000049","etat_administratif":"F","code_postal":"29410","latitude":"48.50","longitude":"-3.87"}],"siege":{"siret":"33864748000049","etat_administratif":"A","code_postal":"29410","coordonnees":"48.51,-3.86"}}]}""")
        val hit=Geocoding.registeredAlias(json,"33864748000049","29410","Super U","ZA de la Justice 29410 Pleyber-Christ")
        assertNotNull(hit);assertEquals(48.51,hit!!.point.latitude,.00001);assertTrue(hit.isPro&&hit.approximate)
        assertNull(Geocoding.registeredAlias(json,"33864748000049","75001","Super U","Wrong postal code"))
    }
    @Test fun publicSuperUPleyber()=runBlocking{
        Geocoding.initialize(ApplicationProvider.getApplicationContext<Context>())
        val center=GeoPoint(48.50,-3.87)
        val hits=Geocoding.search("Super U Pleyber-Christ","all",center,setOf("29410"))
        assertTrue("Super U Pleyber-Christ missing from normal search",hits.any{it.isPro&&SearchRank.normalize(it.name).contains("super u")&&it.name.contains("29410")})
    }
    @Test fun publicSuperUPlestin()=runBlocking{
        Geocoding.initialize(ApplicationProvider.getApplicationContext<Context>())
        val hits=Geocoding.search("Super U Plestin les grèves","all",GeoPoint(48.65,-3.63),setOf("22310"))
        assertTrue("Super U Plestin-les-Grèves missing from normal search",hits.any{it.isPro&&SearchRank.normalize(it.name).contains("super u")&&it.name.contains("22310")})
    }
    @Test fun publicTwentyEightStopRoadTour()=runBlocking{
        // Already verified public points, repeated to exercise a genuine
        // multi-batch request with the same number of stops as the report.
        val a=GeoPoint(48.849319,2.337306);val b=GeoPoint(48.852891,2.367776);val c=GeoPoint(48.8540,2.3510)
        val places=listOf(a,c,b)
        val points=List(29){i->places[i%places.size]}.toMutableList()
        points[12]=points[11] // successive deliveries at the same coordinate
        val route=Routing.tour(points){}
        assertEquals(28,route.legs.size)
        assertEquals(0.0,route.legs[11].seconds,.001)
        assertTrue(route.distance>100&&route.seconds>0&&route.points.size>2)
    }
    @Test fun regionalGuidanceReturnsSortedRealRoutes()=runBlocking{
        // Public test coordinates in the Morlaix area, not a customer's address.
        val a=GeoPoint(48.65,-3.63);val b=GeoPoint(48.57,-3.86)
        val routes=Routing.leg(a,b)
        assertTrue(routes.isNotEmpty())
        assertTrue(routes.all{it.points.size>2&&it.distance>100&&it.seconds>0&&it.legs.size==1})
        assertTrue(routes.zipWithNext().all{(first,next)->first.seconds<=next.seconds})
        if(routes.size>1)assertTrue(RouteChoice.distinct(routes[0],routes[1]))
        android.util.Log.i("HentRC7","Public regional route benchmarks: "+routes.joinToString { "${it.engine}=${it.distance.toInt()}m/${it.seconds.toInt()}s" })
        Unit
    }
    @Test fun publicRoadRoute()=runBlocking{
        val a=GeoPoint(48.849319,2.337306);val b=GeoPoint(48.852891,2.367776)
        val route=Routing.leg(a,b).first();assertTrue(route.distance>100);assertTrue(route.seconds>0&&route.points.size>2&&route.maneuvers.isNotEmpty());assertEquals(1,route.legs.size)
        val c=GeoPoint(48.8540,2.3510)
        val tour=Routing.tour(listOf(a,c,b)){};assertEquals(2,tour.legs.size);assertTrue(tour.distance>100)
    }
}

