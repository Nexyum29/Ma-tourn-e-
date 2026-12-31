package fr.matournee.alpha
import org.junit.Assert.*
import org.junit.Test
class ZoneAndActionTest {
    @Test fun zonesFirstWinsAndBoundary() {
        val a=listOf(GeoPoint(48.0,-4.0),GeoPoint(48.0,-3.0),GeoPoint(49.0,-3.0),GeoPoint(49.0,-4.0))
        val b=listOf(GeoPoint(48.3,-3.8),GeoPoint(48.3,-3.2),GeoPoint(48.8,-3.2),GeoPoint(48.8,-3.8))
        assertTrue(ZoneMath.valid(a));assertTrue(ZoneMath.contains(a,GeoPoint(48.0,-3.5)))
        assertEquals(0,ZoneMath.group(listOf(a,b),GeoPoint(48.5,-3.5)))
        assertEquals(2,ZoneMath.group(listOf(a,b),GeoPoint(47.0,-3.5)))
        assertFalse(ZoneMath.valid(listOf(a[0],a[0],a[0])))
    }
    @Test fun staleNotificationCannotValidateNextStop() {
        val g=Guidance(12,session="current")
        assertTrue(DeliveryAction.valid(g,12,"current","delivered"))
        assertFalse(DeliveryAction.valid(g,13,"current","delivered"))
        assertFalse(DeliveryAction.valid(g,12,"old","absent"))
        assertFalse(DeliveryAction.valid(g,12,"current","open"))
        assertFalse(DeliveryAction.valid(null,12,"current","delivered"))
    }
}
