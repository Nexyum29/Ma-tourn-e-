package fr.matournee.alpha
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Rc3ContractTest{
    @Test fun postalCatalogueAndSelection(){
        val c=ApplicationProvider.getApplicationContext<Context>()
        val rows=PostalCatalogue.load(c)
        assertEquals(323,rows.size)
        assertEquals(323,rows.map{it.code}.distinct().size)
        assertTrue(rows.any{it.code=="29410"&&it.places.contains("Pleyber")})
        assertTrue(rows.all{it.point.valid})
    }
    @Test fun visualCloudIsOptionalForOldFingerprints(){
        val old=CloudSnapshot(emptyList(),emptyList(),CloudSettings())
        assertFalse(old.settings.encode().has("visual"))
        assertEquals(old.fingerprint(),CloudSnapshot.decode(old.root(),emptyList()).fingerprint())
        val prefs=VisualSettings("glacier",DeliveryPrefs(false,"names",STOP_COLORS[7],false,true,false))
        val current=old.copy(settings=old.settings.copy(visual=prefs))
        assertEquals(current.fingerprint(),CloudSnapshot.decode(current.root(),emptyList()).fingerprint())
        assertEquals(prefs,CloudSnapshot.decode(current.root(),emptyList()).settings.visual)
    }
    @Test fun updatesNeverOfferTheLegacyApkOrUnknownHost(){
        fun row(tag:String,url:String,draft:Boolean=false)=JSONObject().put("tag_name",tag).put("name","Test").put("draft",draft)
            .put("assets",JSONArray().put(JSONObject().put("name","HentMat-Native.apk").put("browser_download_url",url)))
        val base="https://github.com/Nexyum29/Ma-tourn-e-/releases/download/"
        val rows=JSONArray().put(row("v154",base+"v154/HentMat-Native.apk")).put(row("native-v30-build14","https://example.invalid/HentMat-Native.apk"))
            .put(row("native-v30-build13",base+"native-v30-build13/HentMat-Native.apk")).put(row("native-v30-build15",base+"native-v30-build15/HentMat-Native.apk",true))
        assertEquals(13,NativeUpdates.parse(rows.toString(),12)?.build)
        assertNull(NativeUpdates.parse(rows.toString(),13))
    }
}
