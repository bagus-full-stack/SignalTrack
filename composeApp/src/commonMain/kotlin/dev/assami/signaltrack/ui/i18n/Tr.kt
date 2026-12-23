package dev.assami.signaltrack.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/** Langue de l'interface : français par défaut, anglais (F-UX-05). */
enum class Lang { FR, EN }

val LocalLang = staticCompositionLocalOf { Lang.FR }

/** Texte bilingue écrit sur place : la traduction reste à côté de l'original, rien ne se perd. */
@Composable
@ReadOnlyComposable
fun tr(fr: String, en: String): String = if (LocalLang.current == Lang.EN) en else fr

fun trIn(lang: Lang, fr: String, en: String) = if (lang == Lang.EN) en else fr
