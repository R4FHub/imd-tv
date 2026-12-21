package org.imdtv.iptvtv.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.addons.TmdbStatus
import org.imdtv.iptvtv.data.settings.AppSettings

/** Settings › Add-ons: optional online services with the user's own account. Each add-on has a heading of its own. */
@Composable
fun AddonsRows(s: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit, first: Modifier) {
    SettingsHeading(R.string.addons_tmdb, top = false)
    SwitchRow(stringResource(R.string.addons_tmdb_on), stringResource(R.string.addons_tmdb_on_expl), s.tmdbOn, first) { on -> update { it.copy(tmdbOn = on) } }
    if (!s.tmdbOn) return
    EditRow(stringResource(R.string.addons_tmdb_key), stringResource(R.string.addons_tmdb_key_expl),
        if (s.tmdbKey.isEmpty()) stringResource(R.string.set_b_not_set) else "••••••", s.tmdbKey, secret = true) { k -> update { it.copy(tmdbKey = k.trim()) } }
    val client = (LocalContext.current.applicationContext as IptvApp).container.tmdbClient
    var status by remember { mutableStateOf<TmdbStatus?>(null) }
    var checks by remember { mutableStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    LaunchedEffect(s.tmdbKey, checks) {
        status = null
        if (s.tmdbKey.isBlank()) return@LaunchedEffect
        checking = true; status = client.check(s.tmdbKey); checking = false
    }
    val label = when {
        s.tmdbKey.isBlank() -> R.string.set_b_not_set
        checking -> R.string.addons_tmdb_checking
        status == TmdbStatus.OK -> R.string.addons_tmdb_works
        status == TmdbStatus.REFUSED -> R.string.addons_tmdb_refused
        status == TmdbStatus.BUSY -> R.string.addons_tmdb_busy
        else -> R.string.addons_tmdb_offline
    }
    // OK checks again; the explanation carries TMDB's required notice.
    SettingRow(stringResource(R.string.addons_tmdb_status), stringResource(R.string.addons_tmdb_notice), stringResource(label), busy = checking) { checks++ }
}
