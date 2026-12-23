@file:Suppress("MatchingDeclarationName")

package dev.assami.signaltrack.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.assami.signaltrack.core.Msg

/** Langue de l'interface : français par défaut, anglais (F-UX-05). */
enum class Lang { FR, EN }

val LocalLang = staticCompositionLocalOf { Lang.FR }

/** Texte bilingue écrit sur place : la traduction reste à côté de l'original, rien ne se perd. */
@Composable
@ReadOnlyComposable
fun tr(
    fr: String,
    en: String,
): String = if (LocalLang.current == Lang.EN) en else fr

fun trIn(
    lang: Lang,
    fr: String,
    en: String,
) = if (lang == Lang.EN) en else fr

@Composable
fun tr(m: Msg): String = tr(m.fr, m.en)

fun trIn(
    lang: Lang,
    m: Msg,
) = trIn(lang, m.fr, m.en)
