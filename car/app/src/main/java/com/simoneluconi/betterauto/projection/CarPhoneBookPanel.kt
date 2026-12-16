package com.simoneluconi.betterauto.projection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.phone.PhoneScreen

/** ALPICar phone section: contacts, favorites, call history and keypad. Calls overlay globally in CarAudioHome. */
@Composable
fun CarPhoneBookPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember(context) { LauncherSettings.get(context) }
    PhoneScreen(settings, modifier)
}
