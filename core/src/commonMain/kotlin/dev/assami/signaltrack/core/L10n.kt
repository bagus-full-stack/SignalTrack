package dev.assami.signaltrack.core

/** Langue des textes produits hors de l'interface (notifications, rapports, conseils, widget) : F-UX-05. */
object L10n {
    var english = false

    fun t(
        fr: String,
        en: String,
    ) = if (english) en else fr

    fun t(m: Msg) = t(m.fr, m.en)
}
