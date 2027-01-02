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
        rule.waitUntil(20_000){rule.onAllNodesWithTag("inline-address").fetchSemanticsNodes().isNotEmpty()}
        // Do not tap the deliberately masked map during the new startup veil.
        // Wait for dismissal, not merely for the UI mounted behind it.
        rule.waitUntil(20_000){rule.onAllNodesWithText("Préparation de ton espace").fetchSemanticsNodes().isEmpty()}
        rule.onNodeWithText("Ma tournée").assertIsDisplayed()
        // Capture the real Android screen for review; map tiles may still be loading.
        Thread.sleep(1500)
        capture("accueil.png")
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.waitUntil(10_000){rule.onAllNodesWithText("Historique").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText("Historique").assertExists()
        rule.onNodeWithText("Mise à jour").assertExists()
        capture("menu.png")
        rule.onNodeWithText("Statistiques").performClick()
        rule.onNodeWithText("Arrêts dans les tournées archivées").assertExists()
        rule.onNodeWithText("Mois").performClick()
        capture("statistiques.png")
        rule.onNodeWithContentDescription("Retour").performClick()
        rule.onNodeWithTag("inline-address").performClick()
        rule.onNodeWithText("Ma tournée").assertExists()
        rule.onNodeWithText("Professionnels").performClick()
        rule.onNodeWithText("Bretagne · Étendre à toute la France").assertExists()
        capture("recherche.png")
        rule.onNodeWithContentDescription("Fermer la recherche").performClick()
        rule.onNodeWithContentDescription("Agrandir ou réduire le panneau").performClick()
        rule.onNodeWithText("Départ de ma position").assertExists()
        capture("panneau.png")
        // The panel remains open, use settings to reach the new zone tools.
        rule.onNodeWithContentDescription("Configuration de la tournée").performClick()
        rule.onNodeWithText("Paramètres de la tournée").assertExists()
        rule.onNodeWithText("Guidage vocal").assertDoesNotExist()
        rule.onNodeWithText("Départ").assertIsDisplayed()
        rule.onNodeWithText("Arrivée").assertIsDisplayed()
        rule.onNodeWithText("Durée par arrêt").assertIsDisplayed()
        rule.onNodeWithText("Zone de recherche").assertIsDisplayed()
        rule.onNodeWithText("Appliquer").assertIsDisplayed()
        rule.onNodeWithText("Couleur des nouveaux arrêts").assertDoesNotExist()
        capture("parametres-tournee.png")
        rule.onNodeWithText("Départ").performClick()
        rule.onNodeWithText("Choisir sur la carte").assertIsDisplayed()
        rule.onNodeWithText("GPS").performClick()
        rule.onNodeWithContentDescription("Augmenter la durée").performClick()
        rule.onNodeWithContentDescription("Réduire la durée").performClick()
        rule.onNodeWithTag("tour-advanced").performClick()
        rule.onNodeWithText("Couleur des nouveaux arrêts").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("tour-advanced").performScrollTo().performClick()
        rule.onNodeWithTag("tour-sector").performScrollTo().performClick()
        rule.waitUntil(10_000){rule.onAllNodesWithText("Mon secteur").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText("Bretagne entière · aucun filtre personnalisé").assertExists()
        capture("secteur.png")
        rule.onNodeWithText("Enregistrer le secteur").performClick()
    }
}

