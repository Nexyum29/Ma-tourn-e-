package fr.matournee.alpha

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudMigrationTest {
    private fun row(name:String,kind:String="delivery")=JSONObject().put("address",name).put("point",JSONObject().put("lat",48.57).put("lon",-3.85)).put("color","pink").put("kind",kind).put("priority","first").put("from","09:30").put("to","12:00").put("dur","4").put("constraint","Fermeture entre midi et deux")
    @Test fun v29ConversionRoundTripAndAtomicRestore()=runBlocking{
        val data=JSONObject().put("mt_stops",JSONArray().put(row("Rue Test 29200 Brest","pickup")).toString()).put("mt_log",JSONArray().put(row("Rue Livrée 29600 Morlaix")).toString()).put("mt_absents",JSONArray().put(row("Rue Absente")).toString()).put("mt_favorites",JSONArray().put(row("Mon favori")).toString()).put("mt_svc","3").put("mt_profile",JSONObject().put("firstName","Test").toString()).put("mt_prefs",JSONObject().put("voice",true).put("zone",JSONObject().put("enabled",true).put("codes",JSONArray().put("29200"))).toString())
        val trip=JSONObject().put("date",123456789L).put("stops",JSONArray().put(row("Ancien lieu"))).put("absents",JSONArray()).put("left",JSONArray())
        val s=LegacyMigration.convert(data,listOf(trip));assertEquals(3,s.stops.size);assertEquals("delivered",s.stops[0].status);assertEquals("absent",s.stops[1].status);val target=s.stops.last();assertEquals("pickup",target.kind);assertEquals(570,target.fromMinute);assertEquals(720,target.toMinute);assertEquals(4,target.serviceMinutes);assertTrue(target.lunchClosed);assertEquals("first",target.priority);assertEquals(STOP_COLORS[7],target.color)
        assertEquals("29200",s.settings.postcodes);assertEquals(3,s.settings.service);assertEquals("Test",s.settings.firstName);assertEquals(1,s.settings.favorites.size);assertFalse(s.settings.muted);assertEquals(1,s.archives[0].delivered)
        val roundtrip=CloudSnapshot.decode(s.root(),s.archiveBodies());assertEquals(s.fingerprint(),roundtrip.fingerprint())
        val context=ApplicationProvider.getApplicationContext<Context>();val db=Room.inMemoryDatabaseBuilder(context,HentDatabase::class.java).build()
        try{val dao=db.stops();dao.restoreCloud(s.stops,s.archives,CloudRecord(legacyRevision=7,pendingSettings=s.settings.encode().toString()));assertEquals(3,dao.count());assertEquals(7L,dao.cloudRecord()?.legacyRevision);assertNotNull(dao.cloudRecord()?.pendingSettings);assertEquals(1,dao.archiveSnapshot().size);dao.finishCloudSettings();assertNull(dao.cloudRecord()?.pendingSettings)
            val dbState=CloudSnapshot(dao.snapshot(),dao.archiveSnapshot(),s.settings);assertEquals(s.fingerprint(),dbState.fingerprint())
        }finally{db.close()}
    }
    @Test fun typedFirestoreAndBadCoordinates(){
        val legacyFields=JSONObject().put("mt_stops",JSONObject().put("stringValue","[]"))
        val fields=JSONObject().put("rev",JSONObject().put("integerValue","154"))
            .put("data",JSONObject().put("mapValue",JSONObject().put("fields",legacyFields)))
        val decoded=FirestoreWire.fields(fields);assertEquals(154L,decoded.getLong("rev"));assertEquals("[]",decoded.getJSONObject("data").getString("mt_stops"))
        val bad=JSONObject().put("mt_stops",JSONArray().put(JSONObject().put("address","Invalid").put("point",JSONObject().put("lat",999).put("lon",0))).toString())
        try{LegacyMigration.convert(bad,emptyList());fail("Invalid coordinates accepted")}catch(_:CloudFailure){}
    }
    @Test fun encryptedSessionAndAccountIsolation()=runBlocking{
        val c=ApplicationProvider.getApplicationContext<Context>();val a=NativeSession("test-A","a@example.invalid","fake-refresh-for-test",true)
        try {SessionVault.save(c,a);assertEquals(a.copy(idToken="",expiresAt=0),SessionVault.read(c));val aScope=NativeAccount.scope(c);assertEquals(sha256(a.uid),aScope)
            val first=HentDatabase.get(c,aScope).stops();val second=HentDatabase.get(c,sha256("test-B")).stops();first.clearStops();second.clearStops();first.add(Candidate(GeoPoint(48.5,-3.8),"Test A"));assertEquals(1,first.count());assertEquals(0,second.count());first.clearStops()
            SessionVault.clear(c);assertNull(SessionVault.read(c));assertEquals("guest",NativeAccount.scope(c))
        }finally{SessionVault.clear(c)}
    }
}
