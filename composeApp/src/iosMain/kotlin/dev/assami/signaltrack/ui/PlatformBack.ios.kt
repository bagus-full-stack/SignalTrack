package dev.assami.signaltrack.ui

import androidx.compose.runtime.Composable

/** iOS : retour par le bouton de la barre supérieure (pas de bouton système). */
@Composable
actual fun PlatformBackHandler(
    enabled: Boolean,
    onBack: () -> Unit,
) {}
