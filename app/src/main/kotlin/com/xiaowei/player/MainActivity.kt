package com.xiaowei.player

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.xiaowei.player.data.DarkModePrefs
import com.xiaowei.player.data.LyricsParser
import com.xiaowei.player.data.SetupWizardPrefs
import com.xiaowei.player.data.UpdateChecker
import com.xiaowei.player.player.DesktopLyricService
import com.xiaowei.player.player.PlaybackService
import com.xiaowei.player.ui.ShuYinApp
import com.xiaowei.player.ui.screens.SetupWizardScreen
import com.xiaowei.player.ui.screens.UpdateCheckerHost
import com.xiaowei.player.ui.theme.ZMusicTheme
import android.widget.Toast
import com.xiaowei.player.i18n.Strings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.util.Locale

private const val SHOW_LOGIN_COUNTDOWN_OVERLAY = false

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private var showSplash by mutableStateOf(true)

    private var festivalSplash by mutableStateOf(false)

    private var newYearSplash by mutableStateOf(false)

    private var showSetupWizard by mutableStateOf(false)

    private var floatingLyricEnabled by mutableStateOf(false)

    private var isSystemDarkTheme by mutableStateOf(false)

    private var currentOrientation by mutableStateOf(Configuration.ORIENTATION_UNDEFINED)

    private val darkModePrefs by lazy { DarkModePrefs.get(this) }

    private val setupWizardPrefs by lazy { SetupWizardPrefs.get(this) }

    private var cachedLyrics: List<DesktopLyricService.FloatingLyricLine> = emptyList()
    private var cachedLyricSongId: Long = -1L

    private var pendingDeleteSong: com.xiaowei.player.data.Song? = null

    private val deleteRequestLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val song = pendingDeleteSong ?: return@registerForActivityResult
        pendingDeleteSong = null
        if (result.resultCode == RESULT_OK) onSongDeleted(song)
    }

    private fun onSongDeleted(song: com.xiaowei.player.data.Song) {
        val manager = viewModel.playerManager
        manager.playlist.indices
            .filter { manager.playlist[it].source == song.source && manager.playlist[it].id == song.id }
            .sortedDescending()
            .forEach { manager.removeFromQueue(it) }
        viewModel.removeFavorites(listOf(song.id))
        viewModel.refresh(song.source == "webdav")
        Toast.makeText(this, Strings.get("song_delete_done", song.title), Toast.LENGTH_SHORT).show()
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result.values.any { it }
        viewModel.onPermissionResult(granted)
        if (granted) checkNotificationPermission()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        
        checkAndRequestManageStoragePermission()
    }

    private val localNetworkPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted &&
            com.xiaowei.player.data.WebDavPrefs.get(this).activeAccount() != null
        ) {
            viewModel.refreshFromWebDav()
        }
    }

    private fun ensureLocalNetworkPermission() {
        if (Build.VERSION.SDK_INT < 37) return
        if (ContextCompat.checkSelfPermission(this, "android.permission.ACCESS_LOCAL_NETWORK")
            == PackageManager.PERMISSION_GRANTED
        ) return
        try {
            localNetworkPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
        } catch (_: Exception) {
        }
    }

    
    private var wasManageStorageGranted = false

    override fun attachBaseContext(newBase: Context) {
        val langCode = com.xiaowei.player.data.LocalePrefs.get(newBase).languageCode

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
        val wrappedContext = newBase.createConfigurationContext(config)
        super.attachBaseContext(wrappedContext)
    }

    private fun getSystemLocale(): Locale {
        val systemConfig = android.content.res.Resources.getSystem().configuration
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {

            systemConfig.locales[0]
        } else {

            @Suppress("DEPRECATION")
            systemConfig.locale ?: Locale.getDefault()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestedOrientation =
            if (resources.configuration.smallestScreenWidthDp >= 600)
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT

        showSplash = savedInstanceState == null

        festivalSplash = showSplash && com.xiaowei.player.data.SpringFestivalSplash.isActive(Locale.getDefault())

        newYearSplash = showSplash && com.xiaowei.player.data.InternationalNewYearSplash.isActive(Locale.getDefault())

        if (showSplash) {
            lifecycleScope.launch(Dispatchers.IO) {
                val serverMillis = com.xiaowei.player.data.ServerTimeClient.fetchEpochMillis(3000L) ?: return@launch
                val locale = Locale.getDefault()
                val serverActive = com.xiaowei.player.data.SpringFestivalSplash.isActive(locale, serverMillis)
                val serverNewYear = com.xiaowei.player.data.InternationalNewYearSplash.isActive(locale, serverMillis)
                withContext(Dispatchers.Main) {
                    if (showSplash) {
                        festivalSplash = serverActive
                        newYearSplash = serverNewYear
                    }
                }
            }
        }

        showSetupWizard = !setupWizardPrefs.wizardCompleted

        isSystemDarkTheme = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        currentOrientation = resources.configuration.orientation

        com.xiaowei.player.data.LocalePrefs.get(this).languageCode?.let {
            com.xiaowei.player.i18n.Strings.setCurrentLanguage(it)
        }

        if (DesktopLyricService.isRunning()) {
            floatingLyricEnabled = true
        }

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
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wasManageStorageGranted = android.os.Environment.isExternalStorageManager()
        }
        if (!showSetupWizard) {
            checkPermissionAndLoad()
        }

        lifecycleScope.launch {
            viewModel.library.collect { (application as ShuYinApp).publishLibrary(it) }
        }

        setContent {
            val effectiveDark = darkModePrefs.isDarkTheme(isSystemDarkTheme)
            LaunchedEffect(effectiveDark) {
                reassertSystemBarAppearance()
            }
            ZMusicTheme(darkTheme = effectiveDark) {

                LaunchedEffect(showSplash) {
                    if (showSplash) {
                        delay(1200L)
                        showSplash = false
                    }
                }

                val state by viewModel.library.collectAsState()
                val playerState by viewModel.playerManager.state.collectAsState()
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(
                    playerState.currentSong?.id,
                    playerState.positionMs / 50L,
                    playerState.isPlaying,
                    floatingLyricEnabled
                ) {
                    if (!floatingLyricEnabled) return@LaunchedEffect
                    pushLyricToService(playerState.currentSong, playerState.positionMs, playerState.positionUpdateNanos, playerState.isPlaying)
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                ) { _ ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        if (showSetupWizard) {
                            SetupWizardScreen(
                                onFinish = { backupFile: java.io.File? ->
                                    if (backupFile != null && backupFile.exists() &&
                                        com.xiaowei.player.data.BackupManager.restoreBackup(this@MainActivity, backupFile)
                                    ) {
                                        com.xiaowei.player.data.BackupManager.restartApp(this@MainActivity)
                                        return@SetupWizardScreen
                                    }
                                    setupWizardPrefs.wizardCompleted = true
                                    showSetupWizard = false
                                    try {
                                        viewModel.playerManager.updateAudioFocusHandling(
                                            com.xiaowei.player.data.AudioMixPrefs.get(this@MainActivity).mixWithOthers
                                        )
                                    } catch (_: Exception) {
                                    }
                                    checkPermissionAndLoad()
                                }
                            )
                        } else {
                            ShuYinApp(
                                library = state,
                                playerState = playerState,
                                playerPlaylist = viewModel.playerManager.playlist,
                                onPlaySong = { song, list -> viewModel.playAllFrom(list, song) },
                                onAddSong = { song -> viewModel.addToQueue(song) },
                                onDeleteSong = { song ->
                                    lifecycleScope.launch {
                                        when (val result = withContext(Dispatchers.IO) { viewModel.requestDeleteSong(song) }) {
                                            MainViewModel.DeleteResult.Done -> onSongDeleted(song)
                                            is MainViewModel.DeleteResult.NeedsConsent -> {
                                                pendingDeleteSong = song
                                                deleteRequestLauncher.launch(
                                                    androidx.activity.result.IntentSenderRequest.Builder(result.intentSender).build()
                                                )
                                            }
                                            MainViewModel.DeleteResult.Failed ->
                                                Toast.makeText(this@MainActivity, Strings.get("song_delete_failed"), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                onRefresh = {

                                    if (com.xiaowei.player.data.WebDavPrefs.get(this@MainActivity).activeAccount() != null) {
                                        viewModel.refresh(true)
                                        return@ShuYinApp
                                    }
                                    val customPath = com.xiaowei.player.data.CustomPathPrefs
                                        .get(this@MainActivity).path.trim()
                                    if (customPath.isNotBlank()) {

                                        val hasManagePerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                            android.os.Environment.isExternalStorageManager()
                                        } else {
                                            ContextCompat.checkSelfPermission(
                                                this@MainActivity,
                                                Manifest.permission.READ_EXTERNAL_STORAGE
                                            ) == PackageManager.PERMISSION_GRANTED
                                        }
                                        if (hasManagePerm) {
                                            viewModel.refresh()
                                        } else {
                                            requestManageStoragePermission()
                                        }
                                    } else {

                                        if (state.permissionGranted) viewModel.refresh()
                                        else permissionLauncher.launch(requiredPermissions())
                                    }
                                },
                                onSearch = viewModel::setSearchQuery,
                                onTogglePlayPause = viewModel.playerManager::togglePlayPause,
                                onSkipNext = viewModel.playerManager::skipToNext,
                                onSkipPrev = viewModel.playerManager::skipToPrevious,
                                onSeek = viewModel.playerManager::seekTo,
                                onCyclePlayMode = viewModel.playerManager::cyclePlayMode,
                                onPlayAtIndex = viewModel.playerManager::playAtIndex,
                                onRemoveFromQueue = viewModel.playerManager::removeFromQueue,
                                onClearQueue = viewModel.playerManager::clearQueue,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onRemoveFavorites = viewModel::removeFavorites,
                                floatingLyricEnabled = floatingLyricEnabled,
                                onToggleFloatingLyric = { toggleFloatingLyric() },
                                onCustomPathConfirm = { path -> viewModel.refreshFromPath(path) },
                                onWebDavChanged = { viewModel.refreshFromWebDav() }
                            )

                            UpdateCheckerHost(
                                onCheckRequested = { },
                                manualTrigger = null
                            )
                        }

                        AnimatedVisibility(
                            visible = showSplash,
                            exit = fadeOut(animationSpec = tween(durationMillis = 300))
                        ) {
                            val splashBitmap = remember(festivalSplash, newYearSplash, effectiveDark, currentOrientation) {
                                val resId = when {
                                    festivalSplash -> if (effectiveDark) R.drawable.splash_cny_dark else R.drawable.splash_cny_light
                                    newYearSplash -> if (effectiveDark) R.drawable.splash_ny_dark else R.drawable.splash_ny_light
                                    effectiveDark -> R.drawable.splash_dark
                                    else -> R.drawable.splash_light
                                }
                                (ContextCompat.getDrawable(this@MainActivity, resId) as android.graphics.drawable.BitmapDrawable).bitmap
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(Unit) {
                                        awaitEachGesture {
                                            while (true) {
                                                awaitPointerEvent().changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                    .background(
                                        if (festivalSplash || newYearSplash) Color(
                                            splashBitmap.getPixel(0, splashBitmap.height / 2)
                                        ) else if (effectiveDark) Color(0xFF16161E) else Color(0xFFFCE7DA)
                                    )
                            ) {
                                Image(
                                    bitmap = splashBitmap.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                        if (SHOW_LOGIN_COUNTDOWN_OVERLAY) {
                            val loginGate = com.xiaowei.player.ShuYinApp.instance.loginPlaybackGate
                            val loginCountdown by loginGate.countdownMillis.collectAsState()
                            if (loginCountdown != 0L) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 100.dp, end = 12.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (loginCountdown < 0L) "\u5df2\u7b7e\u5230" else {
                                            val totalSeconds = (loginCountdown / 1000L).toInt()
                                            "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
                                        },
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun toggleFloatingLyric() {
        if (floatingLyricEnabled) {
            DesktopLyricService.setCloseCallback(null)
            stopService(Intent(this, DesktopLyricService::class.java))
            floatingLyricEnabled = false
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            startActivity(Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ))
            return
        }
        startService(Intent(this, DesktopLyricService::class.java))
        floatingLyricEnabled = true
        DesktopLyricService.setCloseCallback { floatingLyricEnabled = false }
        val state = viewModel.playerManager.state.value
        pushLyricToService(state.currentSong, state.positionMs, state.positionUpdateNanos, state.isPlaying)
    }

    private fun pushLyricToService(currentSong: com.xiaowei.player.data.Song?, positionMs: Long, positionUpdateNanos: Long, isPlaying: Boolean) {
        if (!DesktopLyricService.isRunning()) {
            android.util.Log.d("KARAOKE_DBG", "pushLyric: service not running, skip")
            return
        }
        if (currentSong == null) {
            android.util.Log.d("KARAOKE_DBG", "pushLyric: currentSong null")
            DesktopLyricService.updateLyric(emptyList(), -1, positionMs, positionUpdateNanos, isPlaying)
            return
        }
        if (currentSong.id != cachedLyricSongId) {
            cachedLyricSongId = currentSong.id
            val rawLyricsLen = currentSong.lyrics?.length ?: 0
            val parsed = LyricsParser.parse(currentSong.lyrics)
            val wordsCount = parsed.sumOf { it.words.size }
            android.util.Log.d("KARAOKE_DBG", "pushLyric: new song id=${currentSong.id} title=${currentSong.title} rawLyricsLen=$rawLyricsLen parsedLines=${parsed.size} totalWords=$wordsCount")
            cachedLyrics = parsed.map {
                DesktopLyricService.FloatingLyricLine(
                    it.timeMs,
                    it.text,
                    it.words.map { w -> DesktopLyricService.FloatingLyricWord(w.timeMs, w.text) }
                )
            }
        }
        val idx = LyricsParser.findCurrentLine(
            cachedLyrics.map { com.xiaowei.player.data.LyricLine(it.timeMs, it.text) },
            positionMs
        )
        val curLine = if (idx in cachedLyrics.indices) cachedLyrics[idx] else null
        android.util.Log.d("KARAOKE_DBG", "pushLyric: pos=${positionMs}ms idx=$idx lineText='${curLine?.text?.take(20)}' words=${curLine?.words?.size ?: 0} isPlaying=$isPlaying")
        DesktopLyricService.updateLyric(cachedLyrics, idx, positionMs, positionUpdateNanos, isPlaying)
    }

    private fun checkPermissionAndLoad() {
        if (com.xiaowei.player.data.WebDavPrefs.get(this).activeAccount() != null) {
            ensureLocalNetworkPermission()
            viewModel.onPermissionResult(true)
            checkNotificationPermission()
            return
        }
        val perms = requiredPermissions()
        val allGranted = perms.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
            viewModel.onPermissionResult(true)
            checkNotificationPermission()
        } else {
            permissionLauncher.launch(perms)
        }
    }

    private fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        }
    }

    private fun requestManageStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {

            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
                ).apply {
                    data = Uri.parse("package:$packageName")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            } catch (_: Exception) {

                try {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                } catch (_: Exception) {

                    android.widget.Toast.makeText(
                        this,
                        com.xiaowei.player.i18n.Strings.get("system_not_supported"),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        } else {

            permissionLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
        }
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {

            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                
                checkAndRequestManageStoragePermission()
            }
        } else {

            val enabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
            if (!enabled) {
                openAppNotificationSettings()
                
            } else {
                
                checkAndRequestManageStoragePermission()
            }
        }
    }

    
    private fun checkAndRequestManageStoragePermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (android.os.Environment.isExternalStorageManager()) {
            wasManageStorageGranted = true
            return
        }
        requestManageStoragePermission()
    }

    private fun openAppNotificationSettings() {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
            }
            startActivity(intent)
        } catch (_: Exception) {

            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
                startActivity(intent)
            } catch (_: Exception) {}
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isSystemDarkTheme = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        currentOrientation = newConfig.orientation
        if (showSplash) {
            window.setBackgroundDrawableResource(
                if (darkModePrefs.isDarkTheme(isSystemDarkTheme)) R.drawable.splash_window_dark
                else R.drawable.splash_window_light
            )
        }
        reassertSystemBarAppearance()
    }

    override fun onStop() {
        super.onStop()

        if (isChangingConfigurations) return
        val state = viewModel.playerManager.state.value
        if (state.currentSong != null && state.isPlaying) {
            if (!PlaybackService.isRunning) {
                PlaybackService.startService(this)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (floatingLyricEnabled && !DesktopLyricService.isRunning()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
                startService(Intent(this, DesktopLyricService::class.java))
            } else {
                floatingLyricEnabled = false
            }
        }
        
        
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wasManageStorageGranted = android.os.Environment.isExternalStorageManager()
        }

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
            val forceLightIcons =
                com.xiaowei.player.ui.theme.StatusBarStyle.forceLightIcons.value
            val lightBars = !forceLightIcons && !darkModePrefs.isDarkTheme(isSystemDarkTheme)
            val controller = androidx.core.view.WindowCompat.getInsetsController(
                window, window.decorView
            )
            controller.isAppearanceLightStatusBars = lightBars
            controller.isAppearanceLightNavigationBars = lightBars
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
        } catch (_: Exception) {}
    }
}
