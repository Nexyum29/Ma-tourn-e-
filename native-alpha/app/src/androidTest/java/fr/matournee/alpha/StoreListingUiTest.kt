package fr.matournee.alpha

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Real app, fresh emulator only. Fictional stops around public map locations in
 * the Morlaix area, no personal data, no account, no production cloud writes.
 * A route screenshot is only taken if the actual routing engine succeeds.
 */
@RunWith(AndroidJUnit4::class)
class StoreListingUiTest {
    @get:Rule val rule=createEmptyComposeRule()
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrumentation.targetContext
    private fun capture(name:String){
        rule.waitForIdle()
        val out=File(context.getExternalFilesDir(null),"store-demo").apply{mkdirs()}
        val bitmap=checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try{assertTrue(bitmap.width>=1080 && bitmap.height>=1920)
            File(out,name).outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        }finally{bitmap.recycle()}
    }
    private fun node(tag:String)=rule.onNodeWithTag(tag)
    @Test fun demoTourScreens(){
        assertTrue("Use the separate Play package on a fresh emulator",context.packageName=="fr.hentmat.app")
        assertTrue("Never use a real account",NativeAccount.saved(context)==null)
        val dao=HentDatabase.get(context,"guest").stops()
        val prefs=CloudSettings.prefs(context,"guest")
        assertTrue("Refuse to replace an existing tour",runBlocking{dao.count()==0 && dao.archiveSnapshot().isEmpty()})
        fun place(lat:Double,lon:Double,label:String)=JSONObject().put("lat",lat).put("lon",lon).put("label",label).toString()
        assertTrue(prefs.edit().putString("departure",place(48.578,-3.833,"Départ démo · Morlaix"))
            .putString("appearanceTheme","hent").putBoolean("mapFlat",true).putInt("defaultService",3).commit())
        val examples=listOf(
            Triple(48.5778,-3.8278,"Livraison A · Centre de Morlaix"),
            Triple(48.5840,-3.8310,"Livraison B · Le Port"),
            Triple(48.5739,-3.8416,"Livraison C · Saint-Martin-des-Champs"),
            Triple(48.5904,-3.8293,"Ramasse D · Morlaix Nord"),
            Triple(48.5655,-3.8258,"Livraison E · Morlaix Sud"),
            Triple(48.5689,-3.8029,"Livraison F · Plourin-lès-Morlaix"))
        runBlocking{
            examples.forEachIndexed{i,(lat,lon,label)->
                dao.insert(StopEntity(position=i,latitude=lat,longitude=lon,label=label,
                    kind=if(i==3)"pickup" else "delivery",color=if(i==3)PICKUP_COLOR else DELIVERY_GREEN,
                    priority=if(i==0)"first" else "auto",serviceMinutes=3))
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use{scenario->
            lateinit var model:PlannerViewModel
            scenario.onActivity{model=ViewModelProvider(it)[PlannerViewModel::class.java]}
            rule.waitUntil(30_000){rule.onAllNodesWithText("6 arrêts · 6 restants").fetchSemanticsNodes().isNotEmpty()}
            rule.waitUntil(30_000){rule.onAllNodesWithText("Préparation de ton espace").fetchSemanticsNodes().isEmpty()}
            rule.onNodeWithContentDescription("Vue d’ensemble").performClick()
            Thread.sleep(8000) // network tiles and camera animation, on fresh emulator
            capture("01-carte-et-tournee.png")
            rule.onNodeWithContentDescription("Agrandir le panneau").performClick()
            rule.onNodeWithText("Livraison A · Centre de Morlaix").assertIsDisplayed()
            capture("02-liste-des-arrets.png")
            rule.onNodeWithText("Livraison A · Centre de Morlaix").performClick()
            node("stop-header").assertIsDisplayed()
            capture("03-fiche-arret.png")
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            rule.waitUntil(10_000){rule.onAllNodesWithTag("stop-header").fetchSemanticsNodes().isEmpty()}
            node("optimize-fixed").performClick()
            try{rule.waitUntil(120_000){rule.onAllNodesWithTag("gps-fixed").fetchSemanticsNodes().isNotEmpty()}}
            catch(_:ComposeTimeoutException){
                // Keep actual planning captures for review. No fabricated route or ETA.
                File(context.getExternalFilesDir(null),"store-demo/routing-unavailable.txt").writeText("Le calcul routier réel n’a pas abouti sur l’émulateur.")
                return@use
            }
            rule.onNodeWithContentDescription("Agrandir ou réduire le panneau").performClick()
            rule.onNodeWithContentDescription("Agrandir ou réduire le panneau").performClick()
            Thread.sleep(2000)
            capture("04-tournee-optimisee.png")
            // GPS may not be available in CI; leave it out unless the app actually starts guidance.
            node("gps-fixed").performClick()
            try{rule.waitUntil(60_000){model.ui.value.guidance?.let{it.route!=null && it.progress!=null && !it.busy}==true}}
            catch(_:ComposeTimeoutException){
                File(context.getExternalFilesDir(null),"store-demo/gps-unavailable.txt").writeText("Guidage réel indisponible sur cet émulateur.")
                return@use
            }
            Thread.sleep(2000)
            capture("05-navigation.png")
        }
    }
}
