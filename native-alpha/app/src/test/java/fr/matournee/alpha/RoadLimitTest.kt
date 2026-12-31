package fr.matournee.alpha
import org.junit.Assert.*
import org.junit.Test
class RoadLimitTest {
    @Test fun onlyExplicitUnconditionalLimits(){
        assertEquals(50,RoadLimitMatcher.explicit(mapOf("maxspeed" to "50"),true))
        assertEquals(70,RoadLimitMatcher.explicit(mapOf("maxspeed" to "80","maxspeed:backward" to "70"),false))
        assertNull(RoadLimitMatcher.explicit(mapOf("maxspeed" to "FR:urban"),true))
        assertNull(RoadLimitMatcher.explicit(mapOf("maxspeed" to "50","maxspeed:conditional" to "30 @ (school)"),true))
    }
    @Test fun ambiguousIntersectionAndWeakGpsNeverShowLimit(){
        val origin=GeoPoint(48.5,-3.8)
        val fix=GpsFix(origin,7f,0L,8f,0f)
        val progress=Progress(100.0,2.0,origin,null,10.0,500.0,0.0)
        val road=LimitWay(listOf(GeoPoint(48.499,-3.8),GeoPoint(48.501,-3.8)),mapOf("maxspeed" to "50"))
        val cross=LimitWay(listOf(GeoPoint(48.5,-3.801),GeoPoint(48.5,-3.799)),mapOf("maxspeed" to "30"))
        assertEquals(50,RoadLimitMatcher.match(listOf(road),fix,progress))
        assertNull(RoadLimitMatcher.match(listOf(road,cross),fix,progress))
        assertNull(RoadLimitMatcher.match(listOf(road),fix.copy(accuracy=30f),progress))
    }
}
