package org.imdtv.iptvtv.ui

import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.ui.theme.LocalTheme
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import org.imdtv.iptvtv.data.model.Kind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.db.ProviderType

/** Add a playlist, or edit [editId]'s URL, login and user agent (its EPG sources are managed in Settings). */
@Composable
fun ProviderFormScreen(vm: AppViewModel, settingsVm: org.imdtv.iptvtv.ui.settings.SettingsViewModel, editId: Long? = null) {
    // Wait for the playlist being edited so the fields start filled in.
    val editing by produceState<ProviderEntity?>(null, editId) { value = editId?.let { vm.provider(it) } }
    if (editId != null && editing == null) return
    key(editing?.id) { ProviderForm(vm, settingsVm, editing) }
}

@Composable
private fun ProviderForm(vm: AppViewModel, settingsVm: org.imdtv.iptvtv.ui.settings.SettingsViewModel, editing: ProviderEntity?) {
    val state by vm.form.collectAsState()
    var type by rememberSaveable { mutableStateOf(editing?.type ?: ProviderType.XTREAM) }
    var url by rememberSaveable { mutableStateOf(editing?.url.orEmpty()) }
    var user by rememberSaveable { mutableStateOf(editing?.username.orEmpty()) }
    var pass by rememberSaveable { mutableStateOf(editing?.password.orEmpty().substringBefore('\n')) }
    // Stalker keeps "serial\ndeviceId\ndeviceId2\nmodel" in the password column (StalkerLogin); the form shows them as separate fields.
    val stalkerEdit = editing?.takeIf { it.type == ProviderType.STALKER }?.let { org.imdtv.iptvtv.data.source.StalkerLogin.from(it.username, it.password) }
    var deviceId by rememberSaveable { mutableStateOf(stalkerEdit?.deviceId.orEmpty()) }
    var deviceId2 by rememberSaveable { mutableStateOf(stalkerEdit?.deviceId2.orEmpty()) }
    var model by rememberSaveable { mutableStateOf(stalkerEdit?.model.orEmpty()) }
    var epg by rememberSaveable { mutableStateOf("") }
    var agent by rememberSaveable { mutableStateOf(editing?.userAgent.orEmpty()) }

    var name by rememberSaveable { mutableStateOf(editing?.name.orEmpty()) }
    /** Adding: the kinds not to load (as [ProviderEntity.contentOff]); later they're switches on the playlist's page. */
    var contentOff by rememberSaveable { mutableStateOf("") }
    var sendLogs by remember { mutableStateOf(false) }
    val firstRun = editing == null && vm.stack.collectAsState().value.size == 1
    var page by rememberSaveable { mutableStateOf(if (firstRun) SetupPage.WELCOME else SetupPage.FORM) }
    var themeDone by rememberSaveable { mutableStateOf(false) }
    // Where the form's focus starts: Save once there is something to send again or to correct, else its first row.
    var toSave by remember { mutableStateOf(false) }
    val start = remember { FocusRequester() }
    val save = remember { FocusRequester() }
    // What was typed may never have been saved (a failed add is removed), so the scrubber is given it directly.
    if (sendLogs) org.imdtv.iptvtv.ui.settings.SendLogsPage(listOf(user, pass, deviceId, deviceId2)) { sendLogs = false; runCatching { save.requestFocus() } }
    val phoneForm: @Composable (Modifier) -> Unit = { mod ->
        // Secrets are never sent to the phone (plain HTTP on the LAN): editing, they start blank and blank keeps them.
        val edit = editing != null
        val keep = stringResource(R.string.set_b_phone_blank_keeps)
        fun f(key: String, label: String, value: String, secret: Boolean, vararg t: ProviderType) =
            org.imdtv.iptvtv.data.support.PhoneField(key, if (secret && edit) "$label ($keep)" else label, value, secret, t.map { it.name }.toSet())
        val x = ProviderType.XTREAM; val m = ProviderType.M3U; val st = ProviderType.STALKER; val d = ProviderType.DISPATCHARR
        val fields = listOf(
            f("xurl", stringResource(R.string.set_b_server_url), url.takeIf { type == x }.orEmpty(), false, x),
            f("murl", stringResource(R.string.set_b_playlist_url), url.takeIf { type == m }.orEmpty(), edit, m), // an M3U address often holds the login
            f("surl", stringResource(R.string.set_b_portal_url), url.takeIf { type == st }.orEmpty(), false, st),
            f("durl", stringResource(R.string.set_b_server_url), url.takeIf { type == d }.orEmpty(), false, d),
            f("dkey", stringResource(R.string.dis_api_key), "", true, d),
            f("user", stringResource(R.string.set_b_username), user.takeIf { type == x }.orEmpty(), false, x),
            f("pass", stringResource(R.string.set_b_password), "", true, x),
            f("mac", stringResource(R.string.set_b_mac_form), "", true, st),
            f("serial", stringResource(R.string.set_b_serial_optional), "", true, st),
            f("deviceId", stringResource(R.string.set_b_device_id), "", true, st),
            f("deviceId2", stringResource(R.string.set_b_device_id2), "", true, st),
            f("model", stringResource(R.string.set_b_stb_model), model, false, st),
        ) + (if (edit) emptyList() else listOf(f("epg", stringResource(R.string.set_b_epg_urls), epg, false, m))) + listOf(
            f("agent", stringResource(R.string.set_b_user_agent), agent, false),
            f("name", stringResource(R.string.set_b_name_optional), name, false),
        )
        org.imdtv.iptvtv.ui.settings.PhoneFormQr(if (edit) "editplaylist" else "addplaylist",
            if (editing == null) stringResource(R.string.set_b_add_playlist) else stringResource(R.string.set_b_edit_playlist, editing.name),
            if (edit) emptyList() else FORM_TYPES.map { it.name }, type.name, fields,
            onSubmit = { form ->
                if (state.busy) return@PhoneFormQr
                fun get(k: String) = form[k]?.trim().orEmpty()
                fun secret(k: String, old: String) = get(k).ifEmpty { if (edit) old else "" }
                if (!edit) type = FORM_TYPES.find { it.name == form["type"] } ?: type
                when (type) {
                    ProviderType.XTREAM -> { url = get("xurl"); user = get("user"); pass = secret("pass", pass) }
                    ProviderType.M3U -> { url = secret("murl", url); epg = get("epg") }
                    ProviderType.DISPATCHARR -> { url = get("durl"); pass = secret("dkey", pass) }
                    ProviderType.PLEX, ProviderType.JELLYFIN, ProviderType.STREMIO, ProviderType.EMBY, ProviderType.SMB -> Unit // added under Media servers, never by this form
                    ProviderType.STALKER -> { url = get("surl"); user = secret("mac", user); pass = secret("serial", pass)
                        deviceId = secret("deviceId", deviceId); deviceId2 = secret("deviceId2", deviceId2); model = get("model") }
                }
                agent = get("agent"); name = get("name")
                if (page == SetupPage.WELCOME) { toSave = true; page = SetupPage.FORM } else runCatching { save.requestFocus() } // one OK on Save from here
            }, mod)
    }
    val scroll = rememberScrollState()
    val flow = state.busy || state.countries != null || state.popular != null || state.result != null
    // Every page but Welcome, which has its own; not over a form scrolled under it.
    if (flow || when (page) { SetupPage.WELCOME -> false; SetupPage.FORM -> scroll.value == 0; else -> true }) SetupLogo()
    when {
        state.busy -> {
            toSave = true // cancelled or failed: what was typed is still here
            LoadingScreen(state, onLeave = vm::leaveImport)
            return
        }
        state.countries != null -> { CountriesScreen(state, vm::chooseCountries); return }
        // First run, before favourites (or the summary when there are none): pick a theme.
        firstRun && state.job == FormJob.ADD && !themeDone && (state.popular != null || state.result != null) -> {
            ThemePickScreen(settingsVm.settings.collectAsState().value.theme, onPick = { t -> settingsVm.update { it.withTheme(t) } }, onDone = { themeDone = true })
            return
        }
        state.popular != null -> { FavouritesScreen(state, vm::pickFavourites); return }
        state.result != null -> {
            if (state.job == FormJob.RESTORE) LaunchedEffect(Unit) { settingsVm.cancelRestore() } // its logins are done with
            PlaylistDoneScreen(state, onFinish = { if (state.job != FormJob.EDIT) vm.done() else vm.back() }, onBack = if (firstRun) vm::done else null)
            return
        }
        firstRun && page == SetupPage.WELCOME -> {
            WelcomeScreen(phoneForm, onRemote = { page = SetupPage.FORM }, onRestore = { page = SetupPage.RESTORE }, onFollow = { page = SetupPage.FOLLOWER })
            return
        }
        firstRun && page == SetupPage.RESTORE -> {
            RestorePage(settingsVm, state.error, onRestore = { b, logins -> vm.restoreBackup(b, logins, settingsVm::restoreMessage) }) { settingsVm.cancelRestore(); page = SetupPage.WELCOME; vm.clearError() }
            return
        }
        firstRun && page == SetupPage.FOLLOWER -> {
            FollowerPage(settingsVm.sync, state.error, onPaired = vm::followMaster) { page = SetupPage.WELCOME; vm.clearError() }
            return
        }
    }
    if (firstRun) BackHandler { toSave = false; page = SetupPage.WELCOME; vm.clearError() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { (if (toSave) save else start).requestFocus() } }
    // One 1080p screen (960×540 dp): labels sit beside the fields, the phone code on the right.
    // Scrolls only when the Name box is open on the tallest (Stalker) form.
    Column(Modifier.verticalScroll(scroll).padding(horizontal = 48.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (editing == null) stringResource(R.string.set_b_add_playlist) else stringResource(R.string.set_b_edit_playlist, editing.name), style = MaterialTheme.typography.headlineSmall, color = Color.White, modifier = Modifier.padding(end = LOGO_ROOM))
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editing == null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FORM_TYPES.forEach { t ->
                        org.imdtv.iptvtv.ui.FocusBox({ type = t }, if (t == FORM_TYPES.first()) Modifier.focusRequester(start) else Modifier) { f ->
                            Text(typeName(t), fontSize = 15.sp, fontWeight = if (t == type) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
                                color = if (f) Color.Black else if (t == type) Color.White else LocalTheme.current.colors.muted,
                                modifier = Modifier.background(if (f) Color.White else if (t == type) Color(0x33FFFFFF) else Color(0x14FFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 8.dp))
                        }
                    }
                }
                FormField(stringResource(when (type) { ProviderType.XTREAM, ProviderType.DISPATCHARR -> R.string.set_b_server_url; ProviderType.M3U -> R.string.set_b_playlist_url; ProviderType.PLEX, ProviderType.JELLYFIN, ProviderType.STREMIO, ProviderType.EMBY, ProviderType.SMB -> R.string.set_b_server_url; ProviderType.STALKER -> R.string.set_b_portal_url }),
                    url, KeyboardType.Uri, modifier = if (editing != null) Modifier.focusRequester(start) else Modifier) { url = it }
                if (type == ProviderType.STALKER) {
                    FormField(stringResource(R.string.set_b_mac_form), user, KeyboardType.Password) { user = it }
                    FormField(stringResource(R.string.set_b_serial_optional), pass, KeyboardType.Password) { pass = it }
                    FormField(stringResource(R.string.set_b_device_id), deviceId, KeyboardType.Password) { deviceId = it }
                    FormField(stringResource(R.string.set_b_device_id2), deviceId2, KeyboardType.Password) { deviceId2 = it }
                    FormField(stringResource(R.string.set_b_stb_model), model, KeyboardType.Password) { model = it }
                } else if (type == ProviderType.XTREAM) {
                    // The password keyboard has the number row many providers' usernames need.
                    FormField(stringResource(R.string.set_b_username), user, KeyboardType.Password) { user = it }
                    FormField(stringResource(R.string.set_b_password), pass, KeyboardType.Password, secret = true) { pass = it }
                } else if (type == ProviderType.DISPATCHARR) {
                    FormField(stringResource(R.string.dis_api_key), pass, KeyboardType.Password, secret = true) { pass = it }
                    Text(stringResource(R.string.dis_key_hint), color = LocalTheme.current.colors.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 170.dp))
                } else if (editing == null) {
                    FormField(stringResource(R.string.set_b_epg_urls), epg, KeyboardType.Uri) { epg = it }
                }
                FormField(stringResource(R.string.set_b_user_agent), agent) { agent = it }
                org.imdtv.iptvtv.ui.settings.EditRow(stringResource(R.string.set_b_name_optional), stringResource(R.string.set_b_name_expl),
                    // Down goes to Save: the nearest-below search picked "Refresh guide now".
                    modifier = if (editing == null) Modifier else Modifier.focusProperties { down = save },
                    value = name.ifBlank { stringResource(R.string.set_b_automatic) }, initial = name, saveLabel = stringResource(R.string.set_b_confirm)) { name = it } // "Save" here read as the form's Save (user, 2026-11-15)
                if (editing == null) ContentRow(contentOff, save) { contentOff = it }
                FormButton(stringResource(R.string.set_b_save), Modifier.fillMaxWidth().focusRequester(save)) {
                    val secret = if (type == ProviderType.STALKER) org.imdtv.iptvtv.data.source.StalkerLogin(user, pass, deviceId, deviceId2, model).packed().orEmpty() else pass
                    vm.save(type, url, user, secret, epg, agent, editing, name, contentOff)
                }
                // Below Save, not above it: a line above pushed Save off the bottom of the Stalker form.
                state.error?.let {
                    Text(it, color = Color(0xFFFF8A80), fontSize = 13.sp, maxLines = 5)
                    // Saved without the new key: the playlist works, its recordings stay on this box.
                    if (state.keyAnyway) FormButton(stringResource(R.string.dis_save_anyway), Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        vm.save(type, url, user, editing?.password.orEmpty(), epg, agent, editing, name, contentOff, keyChecked = true)
                    }
                    FormButton(stringResource(R.string.set_b_send_logs), Modifier.fillMaxWidth().padding(top = 4.dp)) { sendLogs = true }
                }
            }
            Column(Modifier.width(240.dp).padding(top = 56.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                phoneForm(Modifier.fillMaxWidth())
            }
        }
    }
}

/** What to load from the new playlist: Live TV, Movies, Series. The last one on stays on. */
@Composable
private fun ContentRow(off: String, save: FocusRequester, onChange: (String) -> Unit) = Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
    Text(stringResource(R.string.set_b_content_load), color = LocalTheme.current.colors.muted, fontSize = 14.sp, modifier = Modifier.width(170.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(Kind.LIVE to R.string.set_a_kind_live, Kind.MOVIE to R.string.set_a_kind_movies, Kind.SERIES to R.string.set_a_kind_series).forEach { (k, label) ->
            val on = k.name !in off.split(',')
            org.imdtv.iptvtv.ui.FocusBox({ onChange(toggleKind(off, k)) }, Modifier.focusProperties { down = save }.semantics { selected = on }) { f ->
                Text((if (on) "✓ " else "") + stringResource(label), fontSize = 14.sp, color = if (f) Color.Black else if (on) Color.White else LocalTheme.current.colors.muted,
                    modifier = Modifier.background(if (f) Color.White else if (on) Color(0x33FFFFFF) else Color(0x14FFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

/** [off] (as [ProviderEntity.contentOff]) with [k] switched; unchanged when that would leave nothing to load. */
internal fun toggleKind(off: String, k: Kind): String {
    val set = off.split(',').filter { it.isNotEmpty() }.toSet()
    val next = if (k.name in set) set - k.name else set + k.name
    return if (next.size == Kind.entries.size) off else next.joinToString(",")
}

/** A [Field] with its label on the left, so the form fits one screen. */
@Composable
private fun FormField(label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    // A secret gets Show / Hide on its right (Right from the field), so what's typed can be checked.
    var shown by remember { mutableStateOf(false) }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, color = LocalTheme.current.colors.muted, fontSize = 14.sp, modifier = Modifier.width(170.dp))
        Column(Modifier.weight(1f)) { Field("", value, keyboard, secret && !shown, modifier, openOnOk = true, onChange = onChange) }
        if (secret) org.imdtv.iptvtv.ui.FocusBox(onClick = { shown = !shown }, modifier = Modifier.padding(start = 10.dp)) { f ->
            Text(stringResource(if (shown) R.string.set_b_hide else R.string.set_b_show), fontSize = 14.sp, color = if (f) Color.Black else Color.White,
                modifier = Modifier.width(90.dp)
                    .background(if (f) Color.White else Color(0x14FFFFFF), RoundedCornerShape(12.dp)).padding(vertical = 12.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** A wide button as the other screens' pills. */
@Composable
internal fun FormButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = org.imdtv.iptvtv.ui.FocusBox(onClick, modifier) { f ->
    Text(label, fontSize = 16.sp, color = if (f) Color.Black else Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().background(if (f) Color.White else Color(0x29FFFFFF), RoundedCornerShape(16.dp)).padding(vertical = 11.dp))
}

@Composable
fun Field(
    label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false,
    modifier: Modifier = Modifier, openOnOk: Boolean = false, onChange: (String) -> Unit,
) {
    // openOnOk: read-only until OK, so D-pad can pass through a form without a keyboard on every field.
    var editing by remember { mutableStateOf(!openOnOk) }
    val keyboardCtl = LocalSoftwareKeyboardController.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focus = LocalFocusManager.current
    OpenOnTap(interaction) { if (!editing) { editing = true; keyboardCtl?.show() } }
    Column {
        if (label.isNotEmpty()) Text(label, color = Color.LightGray)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = !label.startsWith("EPG"), readOnly = !editing,
            interactionSource = interaction,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = androidx.tv.material3.LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 20.sp)),
            cursorBrush = SolidColor(Color.White),
            // A text field keeps Up/Down as cursor moves, which traps a D-pad: use them to leave the field.
            modifier = modifier.onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> { focus.moveFocus(FocusDirection.Down); true }
                    Key.DirectionUp -> { focus.moveFocus(FocusDirection.Up); true }
                    // Not typing: Right reaches what's beside the field (a password's Show), not the cursor.
                    Key.DirectionRight -> if (editing) false else focus.moveFocus(FocusDirection.Right)
                    Key.DirectionCenter, Key.Enter -> if (editing) false else { editing = true; keyboardCtl?.show(); true }
                    else -> false
                }
            }.onFocusChanged { if (openOnOk && !it.isFocused) editing = false }.fillMaxWidth()
                .background(Color(0x14FFFFFF), RoundedCornerShape(12.dp))
                .border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
                .padding(12.dp),
        )
    }
}

private fun typeName(t: ProviderType) = if (t == ProviderType.M3U) t.name else t.name.lowercase().replaceFirstChar { it.uppercase() }

/** First run's pages. */
private enum class SetupPage { WELCOME, FORM, RESTORE, FOLLOWER }

/** The types this form adds (Plex and Jellyfin are added under Settings › Media servers). */
private val FORM_TYPES = listOf(ProviderType.XTREAM, ProviderType.M3U, ProviderType.DISPATCHARR, ProviderType.STALKER)
