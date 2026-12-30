package com.xiaowei.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.setOutline
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xiaowei.player.LibraryState
import com.xiaowei.player.i18n.Strings
import com.xiaowei.player.navkit.stackBlurSigma
import com.xiaowei.player.navkit.OneShotSource
import com.xiaowei.player.navkit.OneShotTransition
import com.xiaowei.player.navkit.COMPRESS_SCALE_MIN
import com.xiaowei.player.navkit.COMPRESS_TRANSLATE_FRACTION
import com.xiaowei.player.navkit.ENTER_RADIUS_DP
import com.xiaowei.player.navkit.ENTER_SCALE_MIN
import com.xiaowei.player.navkit.progressiveBlur
import com.xiaowei.player.navkit.stackSceneSpringSpec
import com.xiaowei.player.navkit.supportsHardwareBlur
import com.xiaowei.player.player.MusicPlayerManager
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.xiaowei.player.ui.LiquidGlassNavBar
import com.xiaowei.player.ui.screens.AlbumDetailScreen
import com.xiaowei.player.ui.screens.ArtistDetailScreen
import com.xiaowei.player.ui.screens.EmptyScanScreen
import com.xiaowei.player.ui.screens.FavoriteScreen
import com.xiaowei.player.ui.screens.LibraryScreen
import com.xiaowei.player.ui.screens.LoadingScreen
import com.xiaowei.player.ui.screens.PlayerStyleScreen
import com.xiaowei.player.ui.screens.MineScreen
import com.xiaowei.player.ui.screens.NoPermissionScreen
import com.xiaowei.player.ui.screens.PlayerScreen
import com.xiaowei.player.ui.screens.ClassicPlayerScreen
import com.xiaowei.player.ui.screens.RecommendDetailScreen
import com.xiaowei.player.ui.screens.RecommendScreen
import com.xiaowei.player.ui.screens.SearchScreen
import com.xiaowei.player.ui.screens.OpenSourceLicenseScreen
import com.xiaowei.player.ui.screens.SettingsScreen
import com.xiaowei.player.ui.screens.SourceSettingsScreen
import com.xiaowei.player.ui.screens.SponsorScreen
import com.xiaowei.player.ui.screens.MaterialSettingsScreen
import com.xiaowei.player.ui.screens.NavBarSettingsScreen
import com.xiaowei.player.ui.screens.WebDavScreen
import com.xiaowei.player.data.WebDavClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect

private val PANE_RADIUS_DP = 16f

private fun DrawScope.drawPaneShadow(brush: Brush, widthPx: Float) {
    drawRect(
        brush = brush,
        topLeft = Offset(-widthPx, 0f),
        size = Size(widthPx, size.height)
    )
}

private fun Modifier.homePaneWidth(progress: () -> Float): Modifier = layout { measurable, constraints ->
    val width = (constraints.maxWidth * (1f - 0.5f * progress())).roundToInt()
    val placeable = measurable.measure(
        constraints.copy(minWidth = width, maxWidth = width)
    )
    layout(width, placeable.height) {
        placeable.place(0, 0)
    }
}

private enum class Tab(val labelKey: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Recommend("tab_recommend", Icons.Filled.Home),
    Library("tab_library", Icons.Filled.LibraryMusic),
    Search("tab_search", Icons.Filled.Search),
    Mine("tab_mine", Icons.Filled.Person)
}

sealed class Detail {
    data class Artist(val name: String) : Detail()
    data class Album(val albumId: Long) : Detail()

    data class RecommendDetail(val card: com.xiaowei.player.data.RecommendCard) : Detail()

    object Search : Detail()
    object Favorite : Detail()
    object Settings : Detail()
    object MaterialSettings : Detail()
    object NavBarSettings : Detail()
    object PlayerStyle : Detail()
    object Sponsor : Detail()
    object SourceSettings : Detail()
    object WebDav : Detail()
    object OpenSourceLicense : Detail()
    object None : Detail()
}

@Composable
fun ShuYinApp(
    library: LibraryState,
    playerState: MusicPlayerManager.PlayerState,
    playerPlaylist: List<com.xiaowei.player.data.Song>,
    onPlaySong: (com.xiaowei.player.data.Song, List<com.xiaowei.player.data.Song>) -> Unit,
    onAddSong: (com.xiaowei.player.data.Song) -> Unit,
    onRefresh: () -> Unit,
    onSearch: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onCyclePlayMode: () -> Unit,
    onPlayAtIndex: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onRemoveFavorites: (List<Long>) -> Unit = {},
    onDeleteSong: (com.xiaowei.player.data.Song) -> Unit = {},
    floatingLyricEnabled: Boolean = false,
    onToggleFloatingLyric: () -> Unit = {},
    onCustomPathConfirm: (String) -> Unit = {},
    onWebDavChanged: (Boolean) -> Unit = {}
) {
    var currentTab by rememberSaveable { mutableStateOf(Tab.Recommend.name) }

    var detail by remember { mutableStateOf<Detail>(Detail.None) }

    var displayedDetail by remember { mutableStateOf<Detail>(Detail.None) }
    var backgroundDetail by remember { mutableStateOf<Detail>(Detail.None) }
    var detailBackStack by remember { mutableStateOf<List<Detail>>(emptyList()) }
    var detailNavDir by remember { mutableStateOf(0) }
    val playerExpandedState = rememberSaveable { mutableStateOf(false) }
    var playerExpanded by playerExpandedState
    var lastSong by remember { mutableStateOf<com.xiaowei.player.data.Song?>(null) }
    var deleteTarget by remember { mutableStateOf<com.xiaowei.player.data.Song?>(null) }

    val enterProgress = remember { Animatable(0f) }
    val playerEnterProgress = remember { Animatable(0f) }
    val playerBackProgress = remember { Animatable(0f) }

    var predictiveDragActive by remember { mutableStateOf(false) }

    var backSettling by remember { mutableStateOf(false) }
    var wasPlayerExpanded by remember { mutableStateOf(false) }

    val supportsBlur = remember { supportsHardwareBlur }
    val supportsHomeLayer = remember { android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q }

    val contentBackdrop = rememberLayerBackdrop()
    val permBackdrop = rememberLayerBackdrop()

    var detailNonce by remember { mutableStateOf(0) }

    fun requestDetail(newDetail: Detail) {
        if (detail == newDetail && newDetail != Detail.None) {

            detailNonce++
            return
        }
        val existing = if (newDetail != Detail.None) detailBackStack.indexOfLast { it == newDetail } else -1
        if (existing >= 0) {
            detailBackStack = detailBackStack.take(existing)
            detail = newDetail
            detailNavDir = -1
        } else {
            if (detail != Detail.None && newDetail != Detail.None) {
                detailBackStack = detailBackStack + detail
                detailNavDir = 1
            } else {
                detailNavDir = 0
            }
            detail = newDetail
        }
        detailNonce++
    }
    fun popDetail() {
        if (detail == Detail.None) {
            if (displayedDetail != Detail.None || backgroundDetail != Detail.None) {
                detailNonce++
            }
            return
        }
        if (detailBackStack.isNotEmpty()) {
            detail = detailBackStack.last()
            detailBackStack = detailBackStack.dropLast(1)
            detailNavDir = -1
        } else {
            detail = Detail.None
            detailNavDir = 0
        }
        detailNonce++
    }

    LaunchedEffect(detailNonce) {
        val target = detail
        val previous = displayedDetail
        if (target != Detail.None) {

            if (previous == Detail.None) {

                backgroundDetail = Detail.None
                enterProgress.snapTo(0f)
                displayedDetail = target
                enterProgress.animateTo(1f, stackSceneSpringSpec())
            } else if (previous == target) {

                if (backgroundDetail != Detail.None) {
                    backgroundDetail = Detail.None
                }
                enterProgress.animateTo(1f, stackSceneSpringSpec())
            } else if (detailNavDir == -1) {

                if (backgroundDetail != Detail.None && backgroundDetail != target) {
                    enterProgress.animateTo(0f, stackSceneSpringSpec())
                    displayedDetail = backgroundDetail
                    backgroundDetail = Detail.None
                    enterProgress.snapTo(1f)
                }
                backgroundDetail = target
                enterProgress.animateTo(0f, stackSceneSpringSpec())
                displayedDetail = target
                enterProgress.snapTo(1f)
                backgroundDetail = Detail.None
            } else {

                backgroundDetail = previous
                enterProgress.snapTo(0f)
                displayedDetail = target
                enterProgress.animateTo(1f, stackSceneSpringSpec())
                backgroundDetail = Detail.None
            }
        } else if (previous != Detail.None) {

            if (backgroundDetail != Detail.None) {
                enterProgress.animateTo(0f, stackSceneSpringSpec())
                displayedDetail = backgroundDetail
                backgroundDetail = Detail.None
                enterProgress.snapTo(1f)
            }

            enterProgress.animateTo(0f, stackSceneSpringSpec())

            displayedDetail = Detail.None
            backgroundDetail = Detail.None

            enterProgress.snapTo(0f)
        } else {
            backgroundDetail = Detail.None
            enterProgress.snapTo(0f)
        }

    }

    val currentView = androidx.compose.ui.platform.LocalView.current

    val context = androidx.compose.ui.platform.LocalContext.current

    val orientationConfiguration = androidx.compose.ui.platform.LocalConfiguration.current

    val twoPane = orientationConfiguration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
            orientationConfiguration.smallestScreenWidthDp >= 600

    var oneShotDetailOpen by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                oneShotDetailOpen = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val landingColor = MaterialTheme.colorScheme.surfaceContainerLow.toArgb()

    fun openDetail(target: Detail, source: OneShotSource?) {
        val activity = context as? android.app.Activity
        val intent = when (target) {
            is Detail.Album -> OneShotTransition.albumIntent(context, target.albumId)
            is Detail.Artist -> OneShotTransition.artistIntent(context, target.name)
            is Detail.RecommendDetail -> OneShotTransition.recommendIntent(context, target.card.title)
            else -> null
        }
        val fallback: () -> Unit = {
            oneShotDetailOpen = false
            requestDetail(target)
        }
        if (twoPane || activity == null || intent == null ||
            !OneShotTransition.open(activity, intent, source, landingColor, fallback)
        ) {
            requestDetail(target)
        } else {
            oneShotDetailOpen = true
        }
    }

    LaunchedEffect(Unit) {
        val app = context.applicationContext as? com.xiaowei.player.ShuYinApp ?: return@LaunchedEffect
        if (app.expandPlayerRequest.value > 0) {
            app.expandPlayerRequest.value = 0
            playerExpanded = true
        }
        app.expandPlayerRequest.drop(1).collect {
            app.expandPlayerRequest.value = 0
            playerExpanded = true
        }
    }

    val themePrefs = remember { com.xiaowei.player.data.ThemePrefs.get(context) }
    val userMaterialStyle by themePrefs.materialStyleState
    val materialFrosted = userMaterialStyle == com.xiaowei.player.data.ThemePrefs.MATERIAL_STYLE_FROSTED
    val userNavBarStyle by themePrefs.navBarStyleState
    val isMd3Nav = userNavBarStyle != com.xiaowei.player.data.ThemePrefs.NAV_BAR_STYLE_MINIMAL ||
            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S
    val topNavMode = twoPane && !isMd3Nav
    val topNavTabs = listOf(Tab.Recommend, Tab.Library, Tab.Mine, Tab.Search)
    val playerStyle by themePrefs.playerStyleState

    val useClassicPlayer = playerStyle == com.xiaowei.player.data.ThemePrefs.PLAYER_STYLE_CLASSIC

    val systemDarkForBars = androidx.compose.foundation.isSystemInDarkTheme()

    LaunchedEffect(playerExpanded, orientationConfiguration.smallestScreenWidthDp) {
        if (!playerExpanded) {
            val activity = context as? android.app.Activity
            activity?.requestedOrientation =
                if (orientationConfiguration.smallestScreenWidthDp >= 600)
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        }
    }

    LaunchedEffect(playerExpanded) {
        currentView.keepScreenOn = playerExpanded
        try {
            val window = (currentView.context as? android.app.Activity)?.window
            if (window != null) {
                val controller = androidx.core.view.WindowCompat.getInsetsController(window, currentView)
                val forceLightStatusBar = playerExpanded && useClassicPlayer
                controller.isAppearanceLightStatusBars = !forceLightStatusBar && !systemDarkForBars
                controller.isAppearanceLightNavigationBars = !forceLightStatusBar && !systemDarkForBars
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    window.isStatusBarContrastEnforced = false
                    window.isNavigationBarContrastEnforced = false
                }
                if (!playerExpanded) {
                    controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                }
            }
        } catch (_: Exception) {
        }
        if (playerExpanded) {
            playerEnterProgress.animateTo(1f, stackSceneSpringSpec())
        } else {
            playerEnterProgress.animateTo(0f, stackSceneSpringSpec())
        }
    }

    LaunchedEffect(playerExpanded) {
        if (playerExpanded) {
            wasPlayerExpanded = true
            backSettling = false
            return@LaunchedEffect
        }
        if (wasPlayerExpanded) {
            backSettling = true
        }
        delay(600)
        try {
            val window = (currentView.context as? android.app.Activity)?.window
            if (window != null) {
                androidx.core.view.WindowCompat.getInsetsController(window, currentView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        } catch (_: Exception) {
        }
        delay(150)
        backSettling = false
    }

    val customPathPrefs = remember { com.xiaowei.player.data.CustomPathPrefs.get(context) }
    val hasCustomPath = customPathPrefs.pathState.value.trim().isNotEmpty()
    val hasManagePerm = remember(hasCustomPath) {
        if (hasCustomPath) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                android.os.Environment.isExternalStorageManager()
            } else {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.READ_EXTERNAL_STORAGE
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        } else false
    }

    val emptyScanButtonText = if (library.webDavActive) {
        Strings.get("rescan")
    } else if (hasCustomPath && !hasManagePerm) {
        Strings.get("grant_permission")
    } else {
        Strings.get("rescan")
    }

    val webDavEmptyTitle = if (library.webDavActive) {
        when (library.webDavErrorKey) {
            WebDavClient.ERROR_AUTH -> Strings.get("webdav_error_auth")
            WebDavClient.ERROR_NETWORK -> Strings.get("webdav_error_network")
            WebDavClient.ERROR_PATH -> Strings.get("webdav_error_path")
            WebDavClient.ERROR_UNKNOWN -> Strings.get("webdav_error_unknown")
            else -> Strings.get("webdav_no_songs")
        }
    } else {
        Strings.get("empty_songs")
    }

    val webDavEmptyMessage = if (library.webDavActive) {
        Strings.get("webdav_empty_hint")
    } else {
        Strings.get("empty_library")
    }

    val loadingMusicText = if (library.webDavActive) {
        Strings.get("webdav_loading_music")
    } else {
        Strings.get("loading_music")
    }

    var backPressedOnce by rememberSaveable { mutableStateOf(false) }
    val backScope = rememberCoroutineScope()

    var libraryPage by rememberSaveable { mutableStateOf(0) }

    val recommendListState = rememberSaveable(saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
        androidx.compose.foundation.lazy.LazyListState(0, 0)
    }

    val tabs = if (topNavMode) topNavTabs else Tab.values().toList()
    val mainPagerState = rememberPagerState(initialPage = tabs.indexOfFirst { it.name == currentTab }.coerceAtLeast(0)) { tabs.size }

    LaunchedEffect(mainPagerState.currentPage) {
        val newTab = tabs.getOrNull(mainPagerState.currentPage)?.name ?: Tab.Recommend.name
        if (newTab != currentTab) currentTab = newTab
    }

    LaunchedEffect(topNavMode) {
        val page = tabs.indexOfFirst { it.name == currentTab }
        if (page >= 0 && mainPagerState.currentPage != page) mainPagerState.scrollToPage(page)
    }

    val mainScope = rememberCoroutineScope()

    val currentSong = playerState.currentSong
    LaunchedEffect(currentSong) {
        if (currentSong != null) {
            lastSong = currentSong
        } else if (playerExpanded) {
            playerExpanded = false
        }
    }
    val inDetail = displayedDetail != Detail.None

    val coverColorEnabled = themePrefs.coverColorEnabledState.value
    LaunchedEffect(currentSong?.data, coverColorEnabled) {
        if (!coverColorEnabled) {
            themePrefs.coverColor = null
            return@LaunchedEffect
        }
        val data = currentSong?.data
        if (data == null) {
            themePrefs.coverColor = null
        } else {
            val seedLong = com.xiaowei.player.ui.theme.ThemeColorUtil.extractFromFilePath(data)
            themePrefs.coverColor = seedLong?.toInt()
        }
    }

    val predictiveBackSupported =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                com.xiaowei.player.data.PredictiveBackPrefs.get(context).enabled

    if (predictiveBackSupported) {
        PredictiveBackHandler(enabled = playerExpanded) { progress ->
            predictiveDragActive = true
            try {
                progress.collect { event ->
                    val p = event.progress.coerceIn(0f, 1f)
                    playerBackProgress.snapTo(p)
                    playerEnterProgress.snapTo(1f - p)
                }
                predictiveDragActive = false
                playerExpanded = false
                backScope.launch {
                    playerBackProgress.animateTo(1f, tween(180))
                    playerBackProgress.snapTo(0f)
                }
            } catch (e: CancellationException) {
                predictiveDragActive = false
                val stillExpanded = playerExpandedState.value
                backScope.launch {
                    playerBackProgress.animateTo(0f, stackSceneSpringSpec())
                }
                backScope.launch {
                    playerEnterProgress.animateTo(
                        if (stillExpanded) 1f else 0f,
                        stackSceneSpringSpec()
                    )
                }
                throw e
            }
        }
        PredictiveBackHandler(enabled = !playerExpanded && inDetail) { progress ->
            predictiveDragActive = true
            val restoreBg = detailBackStack.isNotEmpty() && backgroundDetail == Detail.None
            val restoreBgTarget = if (restoreBg) detailBackStack.last() else Detail.None
            if (restoreBg) {
                backgroundDetail = restoreBgTarget
            }
            try {
                progress.collect { event ->
                    enterProgress.snapTo(1f - event.progress.coerceIn(0f, 1f))
                }
                predictiveDragActive = false
                popDetail()
            } catch (e: CancellationException) {
                predictiveDragActive = false
                if (restoreBg && backgroundDetail == restoreBgTarget) {
                    backgroundDetail = Detail.None
                }
                detailNonce++
                throw e
            }
        }
    } else {
        BackHandler(enabled = playerExpanded) {
            playerExpanded = false
        }
        BackHandler(enabled = !playerExpanded && inDetail) {
            popDetail()
        }
    }
    BackHandler(enabled = !playerExpanded && !inDetail && !predictiveBackSupported) {
        if (backPressedOnce) {
            (context as? android.app.Activity)?.finish()
        } else {
            backPressedOnce = true
            android.widget.Toast.makeText(
                context,
                Strings.get("press_back_again_to_exit"),
                android.widget.Toast.LENGTH_SHORT
            ).show()
            backScope.launch {
                kotlinx.coroutines.delay(2000)
                backPressedOnce = false
            }
        }
    }
    BackHandler(enabled = !playerExpanded && backSettling) {
    }

    deleteTarget?.let { target ->
        com.xiaowei.player.ui.components.DeleteSongDialog(
            song = target,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                onDeleteSong(target)
            }
        )
    }

    Scaffold(
        bottomBar = {

            if (!playerExpanded) {
                Spacer(Modifier.navigationBarsPadding().height(80.dp))
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->

        val navBarHeight = innerPadding.calculateBottomPadding()
        val systemNavBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        val showMiniPlayer = currentSong != null && !playerExpanded && (!inDetail || twoPane)
        val bottomReserved: Dp =
            if (topNavMode) {
                systemNavBarHeight + (if (showMiniPlayer) 124.dp else 32.dp)
            } else if (isMd3Nav) {
                systemNavBarHeight + (if (showMiniPlayer) 156.dp else 80.dp)
            } else {
                systemNavBarHeight + (if (showMiniPlayer) 176.dp else 90.dp)
            }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            when {
                !library.permissionGranted -> {

                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .layerBackdrop(permBackdrop)
                        ) {
                            NoPermissionScreen(onRequest = onRefresh)
                        }

                        if (!playerExpanded) {
                            if (isMd3Nav) {
                                Md3NavBar(
                                    tabs = tabs.map { it.icon to it.labelKey },
                                    selectedTabIndex = { mainPagerState.targetPage },
                                    onTabSelected = { index ->
                                        if (mainPagerState.currentPage != index) {
                                            mainScope.launch {
                                                mainPagerState.animateScrollToPage(index)
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                )
                            } else {
                                LiquidGlassNavBar(
                                    backdrop = permBackdrop,
                                    tabs = tabs.map { it.icon to it.labelKey },
                                    selectedTabIndex = { mainPagerState.targetPage },
                                    onTabSelected = { index ->
                                        if (mainPagerState.currentPage != index) {
                                            mainScope.launch {
                                                mainPagerState.animateScrollToPage(index)
                                            }
                                        }
                                    },
                                    forceFrosted = materialFrosted,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = systemNavBarHeight + 24.dp)
                                )
                            }
                        }
                    }
                }
                else -> {

                    val contentAnimLayer = rememberGraphicsLayer()

                    val detailPaneModifier = if (twoPane) {
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.5f)
                            .align(Alignment.TopEnd)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
                    } else {
                        Modifier.fillMaxSize()
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .then(
                                if (twoPane) {
                                    Modifier
                                        .homePaneWidth {
                                            if (backgroundDetail != Detail.None) 1f else enterProgress.value
                                        }
                                        .windowInsetsPadding(
                                            WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
                                        )
                                } else {
                                    Modifier.fillMaxWidth()
                                }
                            )
                            .drawWithContent {
                                val detailP = enterProgress.value.coerceIn(0f, 1f)
                                val playerP = playerEnterProgress.value.coerceIn(0f, 1f)
                                val detailCover =
                                    if (twoPane) {
                                        0f
                                    } else if (backgroundDetail != Detail.None) {
                                        1f
                                    } else {
                                        detailP
                                    }
                                val compression = maxOf(detailCover, playerP)
                                val animating =
                                    enterProgress.isRunning || playerEnterProgress.isRunning ||
                                            predictiveDragActive

                                if (supportsHomeLayer && (compression > 0f || animating)) {
                                    contentAnimLayer.record {
                                        this@drawWithContent.drawContent()
                                    }
                                    val scale = COMPRESS_SCALE_MIN +
                                            (1f - COMPRESS_SCALE_MIN) * (1f - compression)
                                    contentAnimLayer.pivotOffset =
                                        Offset(size.width / 2f, size.height / 2f)
                                    contentAnimLayer.scaleX = scale
                                    contentAnimLayer.scaleY = scale

                                    contentAnimLayer.translationX =
                                        -compression * size.width * COMPRESS_TRANSLATE_FRACTION

                                    if (supportsBlur && compression > 0f && animating) {
                                        val blurSigma = stackBlurSigma(compression) * density
                                        contentAnimLayer.renderEffect =
                                            BlurEffect(blurSigma, blurSigma, TileMode.Clamp)
                                    }
                                    drawLayer(contentAnimLayer)
                                } else {
                                    drawContent()
                                }
                            }
                    ) {

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .layerBackdrop(contentBackdrop)
                        ) {
                            HorizontalPager(
                                state = mainPagerState,
                                modifier = Modifier.fillMaxSize(),

                                beyondViewportPageCount = 1
                            ) { page ->
                                val tab = tabs[page]
                                CompositionLocalProvider(LocalMainPagerState provides mainPagerState) {
                                when (tab) {
                                    Tab.Recommend -> {
                                        if (library.isLoading) LoadingScreen(message = loadingMusicText)
                                        else if (library.songs.isEmpty() && library.webDavSongs.isEmpty()) EmptyScanScreen(onRescan = onRefresh, buttonText = emptyScanButtonText, titleText = webDavEmptyTitle, messageText = webDavEmptyMessage)
                                        else RecommendScreen(
                                            library = library,
                                            playerState = playerState,
                                            onPlaySong = onPlaySong,
                                            onAddSong = onAddSong,
                                            onLongPressSong = { deleteTarget = it },
                                            onOpenArtist = { name, source -> openDetail(Detail.Artist(name), source) },
                                            onOpenAlbum = { id, source -> openDetail(Detail.Album(id), source) },
                                            onOpenPlayer = { playerExpanded = true },
                                            onRefresh = onRefresh,
                                            onOpenRecommendCard = { card, source -> openDetail(Detail.RecommendDetail(card), source) },
                                            detailOpen = (inDetail && !twoPane) || oneShotDetailOpen,
                                            topNavMode = topNavMode,
                                            listState = recommendListState,
                                            bottomPadding = bottomReserved
                                        )
                                    }
                                    Tab.Library -> {
                                        if (library.isLoading) LoadingScreen(message = loadingMusicText)
                                        else if (library.songs.isEmpty() && library.webDavSongs.isEmpty()) EmptyScanScreen(onRescan = onRefresh, buttonText = emptyScanButtonText, titleText = webDavEmptyTitle, messageText = webDavEmptyMessage)
                                        else LibraryScreen(
                                            library = library,
                                            playerState = playerState,
                                            onPlaySong = onPlaySong,
                                            onAddSong = onAddSong,
                                            onLongPressSong = { deleteTarget = it },
                                            onSearch = onSearch,
                                            onOpenArtist = { name, source -> openDetail(Detail.Artist(name), source) },
                                            onOpenAlbum = { id, source -> openDetail(Detail.Album(id), source) },
                                            onOpenPlayer = { playerExpanded = true },
                                            initialPage = libraryPage,
                                            onPageChanged = { libraryPage = it },
                                            topNavMode = topNavMode,
                                            bottomPadding = bottomReserved
                                        )
                                    }
                                    Tab.Search -> {
                                        if (library.isLoading) LoadingScreen(message = loadingMusicText)
                                        else if (library.songs.isEmpty() && library.webDavSongs.isEmpty()) EmptyScanScreen(onRescan = onRefresh, buttonText = emptyScanButtonText, titleText = webDavEmptyTitle, messageText = webDavEmptyMessage)
                                        else SearchScreen(
                                            library = library,
                                            playerState = playerState,
                                            onPlaySong = onPlaySong,
                                            onAddSong = onAddSong,
                                            onLongPressSong = { deleteTarget = it },
                                            onBack = {},
                                            onOpenPlayer = { playerExpanded = true },
                                            isActive = mainPagerState.currentPage == page,
                                            topNavMode = topNavMode,
                                            bottomPadding = bottomReserved
                                        )
                                    }
                                    Tab.Mine -> MineScreen(
                                        onOpenFavorite = { requestDetail(Detail.Favorite) },
                                        onOpenSettings = { requestDetail(Detail.Settings) },
                                        topNavMode = topNavMode,
                                        favoriteCount = remember(library.songs, library.favoriteIds) {
                                            library.songs.count { library.favoriteIds.contains(it.id) }
                                        },
                                        songCount = library.songs.size,
                                        bottomPadding = bottomReserved + 88.dp
                                    )
                                }
                                }
                            }
                        }

                        if (currentSong != null && !playerExpanded) {
                            if (isMd3Nav) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(
                                            bottom = systemNavBarHeight + 80.dp
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    MiniPlayerBar(
                                        song = currentSong,
                                        isPlaying = playerState.isPlaying,
                                        onPlayPause = onTogglePlayPause,
                                        onPrev = onSkipPrev,
                                        onNext = onSkipNext,
                                        onClick = { playerExpanded = true },
                                        md3 = true,
                                        positionMs = playerState.positionMs,
                                        durationMs = playerState.durationMs,
                                        onSeek = onSeek
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(
                                            bottom = systemNavBarHeight + (if (topNavMode) 24.dp else 94.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(modifier = Modifier.then(if (topNavMode) Modifier.widthIn(max = 320.dp) else Modifier)) {
                                        MiniPlayerBar(
                                            song = currentSong,
                                            isPlaying = playerState.isPlaying,
                                            onPlayPause = onTogglePlayPause,
                                            onPrev = onSkipPrev,
                                            onNext = onSkipNext,
                                            onClick = { playerExpanded = true },
                                            glassBackdrop = contentBackdrop,
                                            forceFrosted = materialFrosted
                                        )
                                    }
                                }
                            }
                        }

                        if (!playerExpanded) {
                            if (topNavMode) {
                                LiquidGlassNavBar(
                                    backdrop = contentBackdrop,
                                    tabs = topNavTabs.map { it.icon to it.labelKey },
                                    topStyle = true,
                                    selectedTabIndex = {
                                        val page = mainPagerState.targetPage.coerceIn(0, tabs.lastIndex)
                                        topNavTabs.indexOf(tabs[page]).coerceAtLeast(0)
                                    },
                                    onTabSelected = { index ->
                                        val pageIndex = tabs.indexOf(topNavTabs[index])
                                        if (mainPagerState.currentPage != pageIndex) {
                                            mainScope.launch {
                                                mainPagerState.animateScrollToPage(pageIndex)
                                            }
                                        }
                                    },
                                    onTabReselected = { index ->
                                        val tab = topNavTabs.getOrNull(index)
                                        if (tab == Tab.Recommend || tab == Tab.Library) {
                                            onRefresh()
                                        }
                                    },
                                    forceFrosted = materialFrosted,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .statusBarsPadding()
                                        .padding(top = 8.dp)
                                )
                            } else if (isMd3Nav) {
                                Md3NavBar(
                                    tabs = tabs.map { it.icon to it.labelKey },
                                    selectedTabIndex = { mainPagerState.targetPage },
                                    onTabSelected = { index ->
                                        if (mainPagerState.currentPage != index) {
                                            mainScope.launch {
                                                mainPagerState.animateScrollToPage(index)
                                            }
                                        }
                                        if (!twoPane && detail != Detail.None) {
                                            popDetail()
                                        }
                                    },
                                    onTabReselected = { index ->
                                        val tab = tabs.getOrNull(index)
                                        if (tab == Tab.Recommend || tab == Tab.Library) {
                                            onRefresh()
                                        }
                                    },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                )
                            } else {
                                LiquidGlassNavBar(
                                    backdrop = contentBackdrop,
                                    tabs = tabs.map { it.icon to it.labelKey },
                                    selectedTabIndex = { mainPagerState.targetPage },
                                    onTabSelected = { index ->
                                        if (mainPagerState.currentPage != index) {
                                            mainScope.launch {
                                                mainPagerState.animateScrollToPage(index)
                                            }
                                        }
                                        if (!twoPane && detail != Detail.None) {
                                            popDetail()
                                        }
                                    },
                                    onTabReselected = { index ->
                                        val tab = tabs.getOrNull(index)
                                        if (tab == Tab.Recommend || tab == Tab.Library) {
                                            onRefresh()
                                        }
                                    },
                                    forceFrosted = materialFrosted,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = systemNavBarHeight + 24.dp)
                                )
                            }
                        }
                    }

                    if (displayedDetail != Detail.None || backgroundDetail != Detail.None) {
                        @Composable
                        fun DetailScene(target: Detail) {
                            when (target) {
                                is Detail.Artist -> ArtistDetailScreen(
                                    artistName = target.name,
                                    library = library,
                                    playerState = playerState,
                                    onPlaySong = onPlaySong,
                                    onAddSong = onAddSong,
                                    onLongPressSong = { deleteTarget = it },
                                    onBack = { popDetail() },
                                    onOpenAlbum = { requestDetail(Detail.Album(it)) },
                                    onOpenPlayer = { playerExpanded = true }
                                )
                                is Detail.Album -> AlbumDetailScreen(
                                    albumId = target.albumId,
                                    library = library,
                                    playerState = playerState,
                                    onPlaySong = onPlaySong,
                                    onAddSong = onAddSong,
                                    onLongPressSong = { deleteTarget = it },
                                    onBack = { popDetail() },
                                    onOpenPlayer = { playerExpanded = true }
                                )
                                is Detail.RecommendDetail -> RecommendDetailScreen(
                                    card = target.card,
                                    playerState = playerState,
                                    onPlaySong = onPlaySong,
                                    onAddSong = onAddSong,
                                    onLongPressSong = { deleteTarget = it },
                                    onBack = { popDetail() },
                                    onOpenPlayer = { playerExpanded = true }
                                )
                                Detail.Search -> SearchScreen(
                                    library = library,
                                    playerState = playerState,
                                    onPlaySong = onPlaySong,
                                    onAddSong = onAddSong,
                                    onLongPressSong = { deleteTarget = it },
                                    onBack = { popDetail() },
                                    onOpenPlayer = { playerExpanded = true }
                                )
                                Detail.Favorite -> FavoriteScreen(
                                    library = library,
                                    playerState = playerState,
                                    onPlaySong = onPlaySong,
                                    onAddSong = onAddSong,
                                    onRemoveFavorites = onRemoveFavorites,
                                    onBack = { popDetail() },
                                    onOpenPlayer = { playerExpanded = true }
                                )
                                Detail.Settings -> SettingsScreen(
                                    onBack = { popDetail() },
                                    onToggleMixWithOthers = { mix ->
                                        try {
                                            com.xiaowei.player.ShuYinApp.instance.playerManager
                                                .updateAudioFocusHandling(mix)
                                        } catch (_: Exception) {
                                        }
                                    },
                                    onOpenMaterialSettings = { requestDetail(Detail.MaterialSettings) },
                                    onOpenNavBarSettings = { requestDetail(Detail.NavBarSettings) },
                                    onOpenPlayerStyle = { requestDetail(Detail.PlayerStyle) },
                                    onOpenSponsor = { requestDetail(Detail.Sponsor) },
                                    onOpenSourceSettings = { requestDetail(Detail.SourceSettings) },
                                    onOpenOpenSourceLicense = { requestDetail(Detail.OpenSourceLicense) }
                                )
                                Detail.SourceSettings -> SourceSettingsScreen(
                                    onBack = { popDetail() },
                                    onOpenWebDav = { requestDetail(Detail.WebDav) },
                                    onCustomPathConfirm = onCustomPathConfirm,
                                    onPriorityChanged = onRefresh
                                )
                                Detail.WebDav -> WebDavScreen(
                                    onBack = { popDetail() },
                                    onWebDavChanged = onWebDavChanged
                                )
                                Detail.MaterialSettings -> MaterialSettingsScreen(
                                    onBack = { popDetail() }
                                )
                                Detail.NavBarSettings -> NavBarSettingsScreen(
                                    onBack = { popDetail() }
                                )
                                Detail.PlayerStyle -> PlayerStyleScreen(
                                    onBack = { popDetail() }
                                )
                                Detail.Sponsor -> SponsorScreen(
                                    onBack = { popDetail() }
                                )
                                Detail.OpenSourceLicense -> OpenSourceLicenseScreen(
                                    onBack = { popDetail() }
                                )
                                Detail.None -> {  }
                            }
                        }

                        if (backgroundDetail != Detail.None) {
                            val bgAnimLayer = rememberGraphicsLayer()
                            Box(
                                modifier = detailPaneModifier
                                    .drawWithContent {
                                        val detailP = enterProgress.value.coerceIn(0f, 1f)
                                        val playerP = playerEnterProgress.value.coerceIn(0f, 1f)
                                        val compression = if (twoPane) playerP else maxOf(detailP, playerP)
                                        val animating =
                                            enterProgress.isRunning || playerEnterProgress.isRunning ||
                                                    predictiveDragActive

                                        if (compression > 0f || animating) {
                                            bgAnimLayer.record {
                                                this@drawWithContent.drawContent()
                                            }
                                            val scale = COMPRESS_SCALE_MIN +
                                                (1f - COMPRESS_SCALE_MIN) * (1f - compression)
                                            bgAnimLayer.pivotOffset =
                                                Offset(size.width / 2f, size.height / 2f)
                                            bgAnimLayer.scaleX = scale
                                            bgAnimLayer.scaleY = scale

                                            bgAnimLayer.translationX =
                                                -compression * size.width * COMPRESS_TRANSLATE_FRACTION

                                            if (supportsBlur && compression > 0f && animating) {
                                                val blurSigma = stackBlurSigma(compression) * density
                                                bgAnimLayer.renderEffect =
                                                    BlurEffect(blurSigma, blurSigma, TileMode.Clamp)
                                            }
                                            drawLayer(bgAnimLayer)
                                        } else {
                                            drawContent()
                                        }
                                    }
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {

                                    }
                            ) {
                                DetailScene(backgroundDetail)
                            }
                        }

                        if (displayedDetail != Detail.None) {
                            val detailAnimLayer = rememberGraphicsLayer()
                            val paneDividerColor = MaterialTheme.colorScheme.outlineVariant
                            val paneShape = RoundedCornerShape(
                                topStart = PANE_RADIUS_DP.dp,
                                bottomStart = PANE_RADIUS_DP.dp
                            )
                            val paneShadowWidth = 14.dp
                            val paneShadowBrush = Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.10f))
                            )
                            Box(
                                modifier = detailPaneModifier
                                    .drawWithContent {
                                        val enter = enterProgress.value
                                        val playerP =
                                            if (twoPane) playerEnterProgress.value.coerceIn(0f, 1f) else 0f
                                        val animating =
                                            enterProgress.isRunning ||
                                                    (twoPane && playerEnterProgress.isRunning) ||
                                                    predictiveDragActive

                                        if (twoPane && enter >= 1f && playerP <= 0f && !animating) {
                                            drawPaneShadow(paneShadowBrush, paneShadowWidth.toPx())
                                            drawContent()
                                            drawOutline(
                                                outline = paneShape.createOutline(size, layoutDirection, this),
                                                color = paneDividerColor,
                                                style = Stroke(width = 1.dp.toPx())
                                            )
                                        } else if (enter < 1f || playerP > 0f || animating) {
                                            val radiusDp = if (twoPane) {
                                                PANE_RADIUS_DP
                                            } else {
                                                ENTER_RADIUS_DP -
                                                    enter.toDouble().pow(8.0).toFloat() * ENTER_RADIUS_DP +
                                                    playerP * ENTER_RADIUS_DP
                                            }
                                            val edgeOutline =
                                                RoundedCornerShape(radiusDp.dp).createOutline(
                                                    size, layoutDirection, this
                                                )
                                            val paneOutline = paneShape.createOutline(size, layoutDirection, this)
                                            val paneStrokePx = 1.dp.toPx()
                                            val edgeStrokePx = 2.dp.toPx()
                                            detailAnimLayer.record {
                                                this@drawWithContent.drawContent()
                                                if (twoPane) {
                                                    drawOutline(
                                                        outline = paneOutline,
                                                        color = paneDividerColor,
                                                        style = Stroke(width = paneStrokePx)
                                                    )
                                                } else {
                                                    drawOutline(
                                                        outline = edgeOutline,
                                                        color = if (systemDarkForBars) {
                                                            Color.White.copy(alpha = 0.18f)
                                                        } else {
                                                            Color.Black.copy(alpha = 0.22f)
                                                        },
                                                        style = Stroke(width = edgeStrokePx)
                                                    )
                                                }
                                            }
                                            val enterScale = if (twoPane) {
                                                1f
                                            } else {
                                                ENTER_SCALE_MIN + (1f - ENTER_SCALE_MIN) * enter
                                            }
                                            val compressScale = COMPRESS_SCALE_MIN +
                                                (1f - COMPRESS_SCALE_MIN) * (1f - playerP)
                                            detailAnimLayer.pivotOffset =
                                                Offset(size.width / 2f, size.height / 2f)
                                            detailAnimLayer.scaleX = enterScale * compressScale
                                            detailAnimLayer.scaleY = enterScale * compressScale

                                            detailAnimLayer.translationX = (1f - enter) * size.width -
                                                playerP * size.width * COMPRESS_TRANSLATE_FRACTION

                                            detailAnimLayer.setOutline(if (twoPane) paneOutline else edgeOutline)
                                            detailAnimLayer.clip = true

                                            if (supportsBlur && playerP > 0f &&
                                                (playerEnterProgress.isRunning || predictiveDragActive)) {
                                                val blurSigma = stackBlurSigma(playerP) * density
                                                detailAnimLayer.renderEffect =
                                                    BlurEffect(blurSigma, blurSigma, TileMode.Clamp)
                                            }
                                            drawLayer(detailAnimLayer)
                                        } else {
                                            drawContent()
                                        }
                                    }
                                    .then(if (twoPane) Modifier.clip(paneShape) else Modifier)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {

                                    }
                            ) {
                                DetailScene(displayedDetail)
                            }
                        }
                    }
                }
            }

        }
    }

    AnimatedVisibility(
        visible = playerExpanded && currentSong != null,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it })
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = playerBackProgress.value
                    translationY = p * size.height * 0.25f
                    val s = 1f - 0.1f * p
                    scaleX = s
                    scaleY = s
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {

                }
        ) {
            currentSong?.let { song ->
                if (useClassicPlayer) {
                    ClassicPlayerScreen(
                        song = song,
                        playerState = playerState,
                        playlist = playerPlaylist,
                        isFavorite = library.favoriteIds.contains(song.id),
                        onToggleFavorite = { onToggleFavorite(song.id) },
                        onTogglePlayPause = onTogglePlayPause,
                        onNext = onSkipNext,
                        onPrev = onSkipPrev,
                        onSeek = onSeek,
                        onCyclePlayMode = onCyclePlayMode,
                        onPlayAtIndex = onPlayAtIndex,
                        onRemoveFromQueue = onRemoveFromQueue,
                        onClearQueue = onClearQueue,
                        onMinimize = { playerExpanded = false },
                        floatingLyricEnabled = floatingLyricEnabled,
                        onToggleFloatingLyric = onToggleFloatingLyric
                    )
                } else {
                    PlayerScreen(
                        song = song,
                        playerState = playerState,
                        playlist = playerPlaylist,
                        isFavorite = library.favoriteIds.contains(song.id),
                        onToggleFavorite = { onToggleFavorite(song.id) },
                        onTogglePlayPause = onTogglePlayPause,
                        onNext = onSkipNext,
                        onPrev = onSkipPrev,
                        onSeek = onSeek,
                        onCyclePlayMode = onCyclePlayMode,
                        onPlayAtIndex = onPlayAtIndex,
                        onRemoveFromQueue = onRemoveFromQueue,
                        onClearQueue = onClearQueue,
                        onMinimize = { playerExpanded = false },
                        floatingLyricEnabled = floatingLyricEnabled,
                        onToggleFloatingLyric = onToggleFloatingLyric
                    )
                }
            } ?: lastSong?.let { song ->
                if (useClassicPlayer) {
                    ClassicPlayerScreen(
                        song = song,
                        playerState = playerState,
                        playlist = playerPlaylist,
                        isFavorite = library.favoriteIds.contains(song.id),
                        onToggleFavorite = { onToggleFavorite(song.id) },
                        onTogglePlayPause = onTogglePlayPause,
                        onNext = onSkipNext,
                        onPrev = onSkipPrev,
                        onSeek = onSeek,
                        onCyclePlayMode = onCyclePlayMode,
                        onPlayAtIndex = onPlayAtIndex,
                        onRemoveFromQueue = onRemoveFromQueue,
                        onClearQueue = onClearQueue,
                        onMinimize = { playerExpanded = false },
                        floatingLyricEnabled = floatingLyricEnabled,
                        onToggleFloatingLyric = onToggleFloatingLyric
                    )
                } else {
                    PlayerScreen(
                        song = song,
                        playerState = playerState,
                        playlist = playerPlaylist,
                        isFavorite = library.favoriteIds.contains(song.id),
                        onToggleFavorite = { onToggleFavorite(song.id) },
                        onTogglePlayPause = onTogglePlayPause,
                        onNext = onSkipNext,
                        onPrev = onSkipPrev,
                        onSeek = onSeek,
                        onCyclePlayMode = onCyclePlayMode,
                        onPlayAtIndex = onPlayAtIndex,
                        onRemoveFromQueue = onRemoveFromQueue,
                        onClearQueue = onClearQueue,
                        onMinimize = { playerExpanded = false },
                        floatingLyricEnabled = floatingLyricEnabled,
                        onToggleFloatingLyric = onToggleFloatingLyric
                    )
                }
            }
        }
    }
}