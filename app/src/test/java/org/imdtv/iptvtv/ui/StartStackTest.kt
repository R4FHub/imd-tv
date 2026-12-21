package org.imdtv.iptvtv.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.settings.ThemeId

class StartStackTest {
    @Test fun lastChannelOpensFullScreenOverGuide() =
        assertEquals(listOf(Screen.Live, Screen.Player("", live = true)), startStack(true, AppSettings(lastLiveChannelId = 5), true))

    @Test fun noLastChannelOrSettingOffShowsGuide() {
        val plus = ThemeId.CELESTIAL_PLUS // the glass themes open on Home instead (glassThemesOpenOnHome)
        assertEquals(listOf(Screen.Live), startStack(true, AppSettings(theme = plus, lastLiveChannelId = null), true))
        assertEquals(listOf(Screen.Live), startStack(true, AppSettings(theme = plus, lastChannelOnStart = false, lastLiveChannelId = 5), true))
        assertEquals(listOf(Screen.Live), startStack(true, AppSettings(theme = plus, lastLiveChannelId = 5), lastChannelExists = false))
    }

    @Test fun noProviderShowsSetup() = assertEquals(listOf(Screen.Setup()), startStack(false, AppSettings(lastLiveChannelId = 5), true))

    @Test fun theOpeningLogoOnlyWhereNoChannelStartsAtOnce() {
        assertEquals(false, opensWithLogo(startStack(true, AppSettings(lastLiveChannelId = 5), true)))
        assertEquals(true, opensWithLogo(startStack(true, AppSettings(lastChannelOnStart = false, lastLiveChannelId = 5), true)))
        assertEquals(true, opensWithLogo(startStack(false, AppSettings(lastLiveChannelId = 5), true))) // first run
        assertEquals(true, opensWithLogo(startStack(true, AppSettings(lastLiveChannelId = null), true)))
    }

    @Test fun themesWithAHomePageOpenOnIt() {
        val glass = AppSettings(theme = ThemeId.CELESTIAL_GLASS, lastChannelOnStart = false)
        assertEquals(listOf(Screen.Home), startStack(true, glass, true))
        assertEquals(listOf(Screen.Home), startStack(true, glass.copy(theme = ThemeId.LIQUID_GLASS), true))
        assertEquals(listOf(Screen.Home), startStack(true, glass.copy(theme = ThemeId.TV_FRIEND), true))
        assertEquals(listOf(Screen.Live), startStack(true, glass.copy(theme = ThemeId.TELETEXT), true))
        assertEquals(listOf(Screen.Live, Screen.Player("", live = true)), startStack(true, glass.copy(lastChannelOnStart = true, lastLiveChannelId = 5), true))
        assertEquals(true, opensWithLogo(listOf(Screen.Home)))
    }

    @Test fun homePageOffOpensOnLive() =
        assertEquals(listOf(Screen.Live), startStack(true, AppSettings(theme = ThemeId.CELESTIAL_GLASS, lastChannelOnStart = false, homeOn = false), true))
}
