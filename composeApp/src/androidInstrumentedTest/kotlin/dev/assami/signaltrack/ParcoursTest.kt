package dev.assami.signaltrack

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.assami.signaltrack.android.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Parcours de bout en bout sur émulateur, en mode démo (aucun appareil Bluetooth requis). */
@RunWith(AndroidJUnit4::class)
class ParcoursTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun accueilPuisModeDemo() {
        rule.onNodeWithText("Essayer sans appareil (mode démo)").performClick()
        rule.waitUntil(5_000) {
            rule
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText("Mes appareils"),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.onNodeWithText("Mes appareils").assertIsDisplayed()
        rule.onNodeWithText("Ajouter un appareil").performClick()
        // Le générateur de démo publie des appareils simulés en moins de 2 secondes.
        rule.waitUntil(5_000) {
            rule
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText("Suivre"),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
    }
}
