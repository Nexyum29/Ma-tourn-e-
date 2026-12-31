package fr.matournee.alpha

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PlannerUiTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private fun capture(name:String){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val out=File(instrumentation.targetContext.getExternalFilesDir(null),"ui-checks").apply{mkdirs()}
        instrumentation.uiAutomation.takeScreenshot()?.let{bitmap->
            File(out,name).outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    @Test fun homeMenuSearchAndStatsAreReachable(){
        rule.waitUntil(20_000){rule.onAllNodesWithText("Ajouter une adresse").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText("Ma tournée").assertIsDisplayed()
        // Capture the real Android screen for review; map tiles may still be loading.
        Thread.sleep(1500)
        capture("accueil.png")
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText("Historique").assertExists()
        capture("menu.png")
        rule.onNodeWithText("Statistiques").performClick()
        rule.onNodeWithText("Arrêts dans les tournées archivées").assertExists()
        rule.onNodeWithText("Mois").performClick()
        capture("statistiques.png")
        rule.onNodeWithContentDescription("Retour").performClick()
        rule.onNodeWithText("Ajouter une adresse").performClick()
        rule.onNodeWithText("Ajouter des arrêts").assertExists()
        rule.onNodeWithText("Professionnels").performClick()
        rule.onNodeWithText("Bretagne · Étendre à toute la France").assertExists()
        capture("recherche.png")
        rule.onNodeWithContentDescription("Fermer la recherche").performClick()
        rule.onNodeWithContentDescription("Agrandir le panneau").performClick()
        rule.onNodeWithText("Départ de ma position").assertExists()
        capture("panneau.png")
    }
}
