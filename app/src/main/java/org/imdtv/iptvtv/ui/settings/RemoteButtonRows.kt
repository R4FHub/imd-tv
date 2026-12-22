package org.imdtv.iptvtv.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.settings.RemoteAction
import org.imdtv.iptvtv.data.settings.RemoteCapture
import org.imdtv.iptvtv.data.settings.encodeRemoteButtons
import org.imdtv.iptvtv.data.settings.keyName
import org.imdtv.iptvtv.data.settings.parseRemoteButtons
import org.imdtv.iptvtv.data.settings.suggestedAction

/** Settings › Remote control: buttons the user gave an action (Guide, colour buttons, Record…), and Add a Button. */
@Composable
internal fun RemoteButtonRows(vm: SettingsViewModel) {
    val s by vm.settings.collectAsState()
    val buttons = parseRemoteButtons(s.remoteButtons).filterKeys { org.imdtv.iptvtv.data.settings.assignableKey(it, s.numberButtonsForChannels) }
    var waiting by remember { mutableStateOf(false) }
    val addRow = remember { androidx.compose.ui.focus.FocusRequester() }
    var refocus by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(refocus) { if (refocus > 0) { androidx.compose.runtime.withFrameNanos { }; runCatching { addRow.requestFocus() } } }
    fun save(m: Map<Int, RemoteAction>) = vm.update { it.copy(remoteButtons = encodeRemoteButtons(m)) }
    DisposableEffect(Unit) { onDispose { RemoteCapture.listener = null } }

    SettingsHeading(R.string.set_h_remote_buttons)
    SwitchRow(stringResource(R.string.set_b_number_buttons), stringResource(R.string.set_b_number_buttons_expl), s.numberButtonsForChannels) { on ->
        vm.update { it.copy(numberButtonsForChannels = on) }
    }
    buttons.forEach { (code, action) ->
        // null = Remove
        ChoiceRow(keyName(code), stringResource(R.string.set_b_btn_expl), RemoteAction.entries + listOf<RemoteAction?>(null), action,
            { it?.let { a -> stringResource(a.labelRes) } ?: stringResource(R.string.set_b_btn_remove) }) { picked ->
            // A removed row goes: focus moves to Add a Button first, or it falls to the section list.
            if (picked == null) { runCatching { addRow.requestFocus() }; refocus++ }
            save(if (picked == null) buttons - code else buttons + (code to picked))
        }
    }
    SettingRow(stringResource(R.string.set_b_btn_add), stringResource(if (waiting) R.string.set_b_btn_press else R.string.set_b_btn_add_expl), null,
        androidx.compose.ui.Modifier.focusRequester(addRow)) {
        waiting = true
        RemoteCapture.listener = { code ->
            RemoteCapture.listener = null; waiting = false
            if (code >= 0 && code !in buttons) save(buttons + (code to suggestedAction(code)))
        }
    }
}
