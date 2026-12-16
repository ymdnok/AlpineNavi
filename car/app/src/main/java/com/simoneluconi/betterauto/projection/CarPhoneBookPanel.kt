package com.simoneluconi.betterauto.projection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.phone.CallScreen
import com.simoneluconi.betterauto.ui.phone.PhoneScreen

/**
 * ALPICar's complete phone UI: recents, favorites, contacts, keypad and the same incoming/in-call
 * surface used by the native launcher. Keeping one implementation avoids divergent call behavior.
 */
@Composable
fun CarPhoneBookPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember(context) { LauncherSettings.get(context) }
    val call by Calls.current.collectAsStateWithLifecycle()
    val minimized by Calls.minimized.collectAsStateWithLifecycle()
    val callFocus = remember { FocusRequester() }

    if (call != null && !minimized) {
        CallScreen(call!!, callFocus, modifier)
    } else {
        PhoneScreen(settings, modifier)
    }
}
