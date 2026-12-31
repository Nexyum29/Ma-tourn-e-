package fr.matournee.alpha

import org.junit.Assert.*
import org.junit.Test

class PlannerCoreTest {
    @Test fun manualOrderHandlesStableStopIdsAndUnchangedUnknownTargets(){
        assertEquals(listOf(2L,3L,1L),ManualOrder.move(listOf(1L,2L,3L),1L,3L))
        assertEquals(listOf(3L,1L,2L),ManualOrder.move(listOf(1L,2L,3L),3L,1L))
        assertEquals(listOf(1L,2L),ManualOrder.move(listOf(1L,2L),1L,9L))
    }
    @Test fun bretagneSearchFilterUsesAllFourDepartments(){
        assertTrue(listOf("29410","29600","22000","35000","56000").all{it in SearchZone.bretagne})
        assertFalse("75001" in SearchZone.bretagne)
        assertEquals(4000,SearchZone.bretagne.size)
    }
    @Test fun statsBoundariesUseLocalCalendarWeekAndMonth(){
        val now=java.time.LocalDate.of(2026,12,31)
        val zone=java.time.ZoneId.of("Europe/Paris")
        assertEquals(java.time.LocalDate.of(2026,12,28).atStartOfDay(zone).toInstant().toEpochMilli(),DeliveryStats.since("week",now,zone))
        assertEquals(java.time.LocalDate.of(2026,12,1).atStartOfDay(zone).toInstant().toEpochMilli(),DeliveryStats.since("month",now,zone))
        assertNull(DeliveryStats.since("all",now,zone))
    }
    @Test fun appearanceKeepsLegacyPaletteKeysAndResolvesAuto() {
        assertEquals(listOf("auto","hent","glacier","sand","midnight","contrast"), HentPalette.keys)
        assertEquals(HentPalette.HENT,HentPalette.resolve("auto",false))
        assertEquals(HentPalette.MIDNIGHT,HentPalette.resolve("auto",true))
        assertEquals(HentPalette.GLACIER,HentPalette.resolve("glacier",true))
        assertEquals(HentPalette.CONTRAST,HentPalette.resolve("contrast",false))
        assertEquals("midnight",HentPalette.normalize("dark"))
        assertEquals("auto",HentPalette.normalize("invalid"))
    }
    @Test fun coordinatesRejectInvalidValues() {
        assertTrue(GeoPoint(48.58, -3.83).valid)
        assertFalse(GeoPoint(Double.NaN, -3.83).valid)
        assertFalse(GeoPoint(48.58, Double.POSITIVE_INFINITY).valid)
        assertFalse(GeoPoint(91.0, 0.0).valid)
        assertFalse(GeoPoint(0.0, 181.0).valid)
    }
    @Test fun pickupColorIsDistinctAndDeliveryColorPreserved() {
        assertEquals(12, STOP_COLORS.distinct().size)
        assertFalse(STOP_COLORS.contains(PICKUP_COLOR))
        val stop = StopEntity(position=0, latitude=48.58, longitude=-3.83, label="Test", color="#DB438D")
        assertEquals("#DB438D", stop.mapColor)
        assertEquals("#DB438D", stop.copy(kind="pickup").mapColor);assertEquals(PICKUP_COLOR,stop.copy(kind="pickup",color=PICKUP_COLOR).mapColor)
        assertEquals("#DB438D", stop.copy(kind="pickup").copy(kind="delivery").mapColor)
    }
    @Test fun freshLocationAndAccuracyPolicy() {
        assertTrue(FixPolicy.accepts(1000L, 12f))
        assertFalse(FixPolicy.accepts(16000L, 12f))
        assertFalse(FixPolicy.accepts(-1L, 12f))
        assertFalse(FixPolicy.accepts(1000L, Float.NaN))
        val previous = GpsFix(GeoPoint(48.58,-3.83), 12f, 10_000_000_000)
        assertFalse(FixPolicy.preferred(previous, previous.copy(elapsedNanos=9_000_000_000)))
        assertFalse(FixPolicy.preferred(previous, previous.copy(accuracy=70f, elapsedNanos=11_000_000_000)))
        assertTrue(FixPolicy.preferred(previous, previous.copy(accuracy=7f, elapsedNanos=11_000_000_000)))
        assertTrue(FixPolicy.preferred(previous, previous.copy(accuracy=70f, elapsedNanos=16_000_000_000)))
    }
    @Test fun planningAndGuidanceUseDifferentAccuracyPolicies() {
        assertTrue(FixPolicy.precise(1000L,13f))
        assertFalse(FixPolicy.precise(16000L,13f))
        assertFalse(FixPolicy.precise(1000L,100f))
        assertTrue(FixPolicy.planning(1000L,100f))
        assertTrue(FixPolicy.planning(20000L,13f))
        assertFalse(FixPolicy.planning(31000L,13f))
        assertFalse(FixPolicy.planning(1000L,251f))
    }
    @Test fun removeClutterButKeepRoadNames() {
        assertTrue(DeliveryStyle.hideSymbol("poi_shop", "poi"))
        assertTrue(DeliveryStyle.hideSymbol("bus_stop", "transportation"))
        assertTrue(DeliveryStyle.hideSymbol("railway_station", "poi"))
        assertFalse(DeliveryStyle.hideSymbol("road_primary_name", "transportation_name"))
        assertFalse(DeliveryStyle.hideSymbol("place_city", "place"))
        assertFalse(DeliveryStyle.hideSymbol("housenumber", "housenumber"))
    }
}
