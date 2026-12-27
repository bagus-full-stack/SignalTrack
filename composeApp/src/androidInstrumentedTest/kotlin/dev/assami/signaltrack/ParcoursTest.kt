package dev.assami.signaltrack

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.assami.signaltrack.android.MainActivity
import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.Msg
import dev.assami.signaltrack.ui.i18n.UiStrings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Parcours de bout en bout sur émulateur, en mode démo (aucun appareil Bluetooth requis). */
@RunWith(AndroidJUnit4::class)
class ParcoursTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    /** L'émulateur de la CI est en anglais : on attend le texte dans la langue affichée. */
    private fun text(m: Msg) = if (L10n.english) m.en else m.fr

    @Test
    fun accueilPuisModeDemo() {
        // L'écran d'accueil s'affiche après le chargement des réglages : on l'attend, comme le parcours iOS.
        rule.waitUntil(30_000) {
            rule
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText(text(UiStrings.tryWithoutADeviceDemo)),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.onNodeWithText(text(UiStrings.tryWithoutADeviceDemo)).performClick()
        rule.waitUntil(5_000) {
            rule
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText(text(UiStrings.demoModeSimulatedSignals)),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.onNodeWithText(text(UiStrings.demoModeSimulatedSignals)).assertIsDisplayed()
        rule.onNodeWithText(text(UiStrings.addADevice)).performClick()
        // Le générateur de démo publie des appareils simulés en moins de 2 secondes.
        rule.waitUntil(5_000) {
            rule
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText(text(UiStrings.track)),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
    }
}
