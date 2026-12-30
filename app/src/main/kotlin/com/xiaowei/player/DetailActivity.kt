package com.xiaowei.player

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import com.itgsa.animation.sharedview.ViewAnimationType
import com.xiaowei.player.data.DarkModePrefs
import com.xiaowei.player.data.LocalePrefs
import com.xiaowei.player.navkit.OneShotTransition
import com.xiaowei.player.ui.screens.AlbumDetailScreen
import com.xiaowei.player.ui.screens.ArtistDetailScreen
import com.xiaowei.player.ui.screens.RecommendDetailScreen
import com.xiaowei.player.ui.theme.StatusBarStyle
import com.xiaowei.player.ui.theme.ZMusicTheme
import java.util.Locale
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb

class DetailActivity : ComponentActivity() {

    private val darkModePrefs by lazy { DarkModePrefs.get(this) }

    private val app by lazy { application as ShuYinApp }

    private var openedWithOneShot = false
    private var landingColor = 0
    private var isSystemDarkTheme by mutableStateOf(false)

    override fun attachBaseContext(newBase: Context) {
        val langCode = LocalePrefs.get(newBase).languageCode

        val locale = if (langCode != null) {
            val parts = langCode.split("-")
            if (parts.size >= 2) Locale(parts[0], parts[1]) else Locale(parts[0])
        } else {
            getSystemLocale()
        }

        Locale.setDefault(locale)

        val config = Configuration()
        config.setLocale(locale)

        config.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    private fun getSystemLocale(): Locale {
        val systemConfig = Resources.getSystem().configuration
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            systemConfig.locales[0]
        } else {
            @Suppress("DEPRECATION")
            systemConfig.locale ?: Locale.getDefault()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openedWithOneShot = intent.getBooleanExtra(OneShotTransition.EXTRA_ONE_SHOT, false)
        isSystemDarkTheme =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        requestedOrientation =
            if (resources.configuration.smallestScreenWidthDp >= 600)
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT

        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }

        try {
            val dm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION") windowManager.defaultDisplay
            }
            val currentMode = dm?.mode
            val bestMode = dm?.supportedModes
                ?.filter { mode ->
                    currentMode == null ||
                        (mode.physicalWidth == currentMode.physicalWidth &&
                        mode.physicalHeight == currentMode.physicalHeight)
                }
                ?.maxByOrNull { it.refreshRate }
            if (bestMode != null && bestMode.refreshRate > 60f) {
                val attrs = window.attributes
                attrs.preferredDisplayModeId = bestMode.modeId
                window.attributes = attrs
            }
        } catch (_: Exception) {
        }

        val albumId = intent.getLongExtra(OneShotTransition.EXTRA_ALBUM_ID, -1L)
        val artistName = intent.getStringExtra(OneShotTransition.EXTRA_ARTIST_NAME)
        val recommendTitle = intent.getStringExtra(OneShotTransition.EXTRA_RECOMMEND_TITLE)

        setContent {
            val dark = darkModePrefs.isDarkTheme(isSystemInDarkTheme())
            ZMusicTheme(darkTheme = dark) {
                val backgroundArgb = MaterialTheme.colorScheme.surfaceContainerLow.toArgb()
                SideEffect { landingColor = backgroundArgb }
                val library by app.sharedLibrary.collectAsState()
                val playerState by app.playerManager.state.collectAsState()
                val forceLightIcons by StatusBarStyle.forceLightIcons
                LaunchedEffect(dark, forceLightIcons) {
                    reassertSystemBarAppearance()
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    val current = library
                    if (current != null && artistName != null) {
                        ArtistDetailScreen(
                            artistName = artistName,
                            library = current,
                            playerState = playerState,
                            onPlaySong = { song, list -> app.playerManager.playAllFrom(list, song) },
                            onAddSong = { song -> app.playerManager.requestPlaySong(song) },
                            onBack = { finish() },
                            onOpenAlbum = { id ->
                                startActivity(OneShotTransition.albumIntent(this@DetailActivity, id))
                            },
                            onOpenPlayer = { openPlayer() }
                        )
                    } else if (current != null && albumId >= 0L) {
                        AlbumDetailScreen(
                            albumId = albumId,
                            library = current,
                            playerState = playerState,
                            onPlaySong = { song, list -> app.playerManager.playAllFrom(list, song) },
                            onAddSong = { song -> app.playerManager.requestPlaySong(song) },
                            onBack = { finish() },
                            onOpenPlayer = { openPlayer() }
                        )
                    } else if (current != null && recommendTitle != null) {
                        val card = current.recommends.firstOrNull { it.title == recommendTitle }
                        if (card != null) {
                            RecommendDetailScreen(
                                card = card,
                                playerState = playerState,
                                onPlaySong = { song, list -> app.playerManager.playAllFrom(list, song) },
                                onAddSong = { song -> app.playerManager.requestPlaySong(song) },
                                onBack = { finish() },
                                onOpenPlayer = { openPlayer() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isSystemDarkTheme =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    override fun onResume() {
        super.onResume()
        reassertSystemBarAppearance()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            reassertSystemBarAppearance()
        }
    }

    private fun reassertSystemBarAppearance() {
        try {
            val forceLightIcons = StatusBarStyle.forceLightIcons.value
            val lightBars = !forceLightIcons && !darkModePrefs.isDarkTheme(isSystemDarkTheme)
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = lightBars
            controller.isAppearanceLightNavigationBars = lightBars
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
        } catch (_: Exception) {}
    }

    override fun finish() {
        if (openedWithOneShot) {
            OneShotTransition.overrideBack(this, backgroundColor = landingColor)
        }
        super.finish()
    }

    private fun openPlayer() {
        app.expandPlayerRequest.value++
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
        if (openedWithOneShot) {
            OneShotTransition.overrideBack(this, ViewAnimationType.VIEW_ANIM_FOLLOW_SYSTEM, landingColor)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
