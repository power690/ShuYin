package com.xiaowei.player.ui.screens

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xiaowei.player.LibraryState
import com.xiaowei.player.data.Album
import com.xiaowei.player.data.Artist
import com.xiaowei.player.data.ArtistCoverPrefs
import com.xiaowei.player.data.RecommendCard
import com.xiaowei.player.data.Song
import com.xiaowei.player.player.MusicPlayerManager
import com.xiaowei.player.ui.components.AlbumCover
import com.xiaowei.player.ui.components.BlurTopBarLayout
import com.xiaowei.player.ui.components.GradientScrim
import com.xiaowei.player.ui.components.SortButton
import com.xiaowei.player.ui.components.SortOption
import com.xiaowei.player.ui.components.SongRow
import com.xiaowei.player.ui.components.blurTopBar
import com.xiaowei.player.ui.components.sortSongs
import com.xiaowei.player.R
import com.xiaowei.player.i18n.Strings
import com.xiaowei.player.navkit.OneShotCapture
import com.xiaowei.player.navkit.OneShotSource
import com.xiaowei.player.navkit.OneShotTransition
import com.xiaowei.player.navkit.oneShotCapture
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.roundToInt
import kotlin.random.Random
import com.xiaowei.player.ui.pagerHandoff

@Composable
fun RecommendScreen(
    library: LibraryState,
    playerState: MusicPlayerManager.PlayerState,
    onPlaySong: (Song, List<Song>) -> Unit,
    onAddSong: (Song) -> Unit,
    onLongPressSong: (Song) -> Unit = {},
    topNavMode: Boolean = false,
    onOpenArtist: (String, OneShotSource?) -> Unit,
    onOpenAlbum: (Long, OneShotSource?) -> Unit,
    onOpenPlayer: () -> Unit,
    onRefresh: () -> Unit,
    onOpenRecommendCard: (RecommendCard, OneShotSource?) -> Unit,
    detailOpen: Boolean = false,
    listState: LazyListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState(0, 0) },

    bottomPadding: Dp = 168.dp
) {
    val hazeState = rememberHazeState()
    val oneShotSupported = remember { OneShotTransition.supported }
    val screenConfiguration = androidx.compose.ui.platform.LocalConfiguration.current
    val wideLandscape = screenConfiguration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
            screenConfiguration.smallestScreenWidthDp >= 600
    val captureWindow = (LocalContext.current as? android.app.Activity)?.window
    val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val titleScrolled by remember {
        derivedStateOf { blurSupported && listState.canScrollBackward }
    }
    val greetingKey = remember {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val pool = when (hour) {
            in 5..8 -> listOf("greeting_morning_1", "greeting_morning_2", "greeting_morning_3")
            in 9..11 -> listOf("greeting_forenoon_1", "greeting_forenoon_2", "greeting_forenoon_3")
            in 12..17 -> listOf("greeting_afternoon_1", "greeting_afternoon_2", "greeting_afternoon_3")
            in 18..23 -> listOf("greeting_evening_1", "greeting_evening_2", "greeting_evening_3")
            else -> listOf("greeting_night_1", "greeting_night_2")
        }
        pool[Random.nextInt(pool.size)]
    }

    val density = LocalDensity.current
    val scrollDistancePx = with(density) { 60.dp.toPx() }
    val scrollOffset = remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) {
                listState.firstVisibleItemScrollOffset.toFloat()
            } else {
                scrollDistancePx
            }
        }
    }
    val titleProgress = (scrollOffset.value / scrollDistancePx).coerceIn(0f, 1f)
    val titleTextScale = 1f - (0.15f * titleProgress)

    BlurTopBarLayout(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        topBar = {
            if (topNavMode) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(72.dp)
                )
            } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .blurTopBar(hazeState, titleScrolled)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                val baseStyle = if (wideLandscape) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineLarge
                Text(
                    text = Strings.get("app_name"),
                    style = baseStyle.copy(
                        fontSize = baseStyle.fontSize * titleTextScale,
                        lineHeight = baseStyle.lineHeight * titleTextScale
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            }
        },
        content = { topBarHeight ->
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (blurSupported) Modifier.hazeSource(hazeState) else Modifier),
                contentPadding = PaddingValues(top = topBarHeight, bottom = bottomPadding)
            ) {

            if (!wideLandscape) {
            item {
                Text(
                    text = Strings.get(greetingKey),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 2.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            item {
                Text(
                    text = Strings.get("recommend_for_you"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    fontWeight = FontWeight.Bold
                )
            }
            }

            item {
                val recommendCount = library.recommends.size
                val heroConfiguration = screenConfiguration
                val heroWide = wideLandscape
                val heroMaxHeight = maxOf(320, minOf(460, (heroConfiguration.screenHeightDp * 0.5f).roundToInt()))
                val heroCardHeight = if (!heroWide && heroConfiguration.screenWidthDp >= 600) {
                    (((heroConfiguration.screenWidthDp - 32) * 0.5f).roundToInt()).coerceIn(320, heroMaxHeight)
                } else {
                    200
                }
                val heroLoop = heroWide && recommendCount > 1
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val heroWideWidth = (maxWidth * 0.42f).coerceIn(360.dp, 520.dp).coerceAtMost(maxWidth - 96.dp)
                    val heroWideHeight = (heroWideWidth.value * 9f / 16f).roundToInt()
                    val heroStartPadding = (maxWidth - heroWideWidth) / 2
                    key(heroWide, heroLoop) {
                    val pagerState = rememberPagerState(
                        initialPage = if (heroLoop) recommendCount * 1024 else 0,
                        pageCount = { if (heroLoop) Int.MAX_VALUE else recommendCount }
                    )
                    if (recommendCount > 1) {
                        LaunchedEffect(pagerState, detailOpen) {
                            if (detailOpen) return@LaunchedEffect
                            snapshotFlow { pagerState.settledPage }.collectLatest {
                                var elapsed = 0L
                                while (elapsed < 3000) {
                                    if (pagerState.isScrollInProgress) elapsed = 0L
                                    delay(200)
                                    elapsed += 200
                                }
                                val nextPage = pagerState.currentPage + 1
                                pagerState.animateScrollToPage(if (heroLoop) nextPage else nextPage % recommendCount)
                            }
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            contentPadding = if (heroWide) {
                                PaddingValues(horizontal = heroStartPadding)
                            } else {
                                PaddingValues(horizontal = 16.dp)
                            },
                            pageSpacing = if (heroWide) 24.dp else 20.dp
                        ) { page ->
                            val card = library.recommends[if (heroLoop) page.mod(recommendCount) else page]
                            val oneShot = if (oneShotSupported) remember { OneShotCapture(captureWindow) } else null
                            RecommendCardItem(
                                card = card,
                                oneShot = oneShot,
                                onClick = {
                                    oneShot?.capture { onOpenRecommendCard(card, it) }
                                        ?: onOpenRecommendCard(card, null)
                                },
                                fillWidth = true,
                                cardHeight = if (heroWide) heroWideHeight else heroCardHeight
                            )
                        }
                    }
                    }
                }
        }

        if (library.hotAlbums.isNotEmpty()) {
            item {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = Strings.get("recommend_hot_albums"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    fontWeight = FontWeight.Bold
                )
            }
            item {
                val rowState = rememberLazyListState()
                LazyRow(
                    state = rowState,
                    modifier = Modifier.pagerHandoff { x ->
                        if (x < 0f) rowState.canScrollForward else rowState.canScrollBackward
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(library.hotAlbums, key = { album -> album.id.toString() + "_" + album.displayName }) { album ->
                        val oneShot = if (oneShotSupported) remember { OneShotCapture(captureWindow) } else null
                        AlbumTile(
                            album = album,
                            oneShot = oneShot,
                            onClick = {
                                oneShot?.capture { onOpenAlbum(album.id, it) }
                                    ?: onOpenAlbum(album.id, null)
                            }
                        )
                    }
                }
            }
        }

        if (library.hotArtists.isNotEmpty()) {
            item {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = Strings.get("library_artists"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    fontWeight = FontWeight.Bold
                )
            }
            item {
                val rowState = rememberLazyListState()
                LazyRow(
                    state = rowState,
                    modifier = Modifier.pagerHandoff { x ->
                        if (x < 0f) rowState.canScrollForward else rowState.canScrollBackward
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(library.hotArtists, key = { artist -> artist.id.toString() + "_" + artist.displayName }) { artist ->
                        val context = LocalContext.current
                        val selectionVersion = ArtistCoverPrefs.get(context).selectionVersionState.value
                        val tileCoverPath = remember(artist, library, selectionVersion) {
                            val saved = ArtistCoverPrefs.get(context).getSelectedCover(artist.displayName)
                            val belongs = saved != null &&
                                library.artistSongMap[artist.displayName]?.any { it.data == saved } == true
                            if (belongs) saved else null
                        }
                        val oneShot = if (oneShotSupported) remember { OneShotCapture(captureWindow) } else null
                        ArtistTile(
                            artist = artist,
                            coverPath = tileCoverPath,
                            oneShot = oneShot,
                            onClick = {
                                oneShot?.capture { onOpenArtist(artist.displayName, it) }
                                    ?: onOpenArtist(artist.displayName, null)
                            }
                        )
                    }
                }
            }
        }
        }

        }
    )
}

@Composable
private fun RecommendCardItem(
    card: RecommendCard,
    fillWidth: Boolean = false,
    cardHeight: Int = 140,
    oneShot: OneShotCapture? = null,
    onClick: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 900f),
        label = "recommendCardScale"
    )
    Card(
        modifier = Modifier
            .then(if (fillWidth) Modifier.fillMaxWidth()
                  else Modifier.width(220.dp))
            .height(cardHeight.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .oneShotCapture(oneShot, 20.dp)
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(),
                            onClick = onClick
                        )
                } else Modifier
            ),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AlbumCover(
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 16,
                coverSizePx = 384,
                filePath = card.songs.firstOrNull()?.data
            )
            GradientScrim(
                modifier = Modifier.fillMaxSize(),
                colors = listOf(
                    Color.Black.copy(alpha = 0.0f),
                    Color.Black.copy(alpha = 0.7f)
                )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
            ) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = card.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun AlbumTile(album: Album, oneShot: OneShotCapture? = null, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 900f),
        label = "albumTileScale"
    )
    Column(
        modifier = Modifier
            .width(140.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .oneShotCapture(oneShot, 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            )
            .padding(4.dp)
    ) {
        AlbumCover(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp),
            cornerRadius = 16,
            coverSizePx = 384,
            filePath = album.firstSongData
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = album.displayName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = album.displayAlbumDashArtist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ArtistTile(artist: Artist, coverPath: String? = null, oneShot: OneShotCapture? = null, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 900f),
        label = "artistTileScale"
    )
    Column(
        modifier = Modifier
            .width(140.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .oneShotCapture(oneShot, 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            )
            .padding(4.dp)
    ) {
        AlbumCover(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp),
            cornerRadius = 16,
            coverSizePx = 384,
            filePath = coverPath ?: artist.firstSongData
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = artist.displayName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun RecommendDetailScreen(
    card: RecommendCard,
    playerState: MusicPlayerManager.PlayerState,
    onPlaySong: (Song, List<Song>) -> Unit,
    onAddSong: (Song) -> Unit,
    onLongPressSong: (Song) -> Unit = {},
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit
) {
    val songs = card.songs

    val context = LocalContext.current

    val uniqueCovers = rememberUniqueCoverPaths(
        songs = songs,
        preferred = songs.firstOrNull()?.data
    )

    val deckKey = "recommend_" + card.title

    val initialCoverIndex = remember(deckKey, uniqueCovers) {
        val saved = ArtistCoverPrefs.get(context).getSelectedCover(deckKey)
        uniqueCovers.indexOf(saved).takeIf { it >= 0 } ?: 0
    }

    var sortOption by remember { mutableStateOf(SortOption.DEFAULT) }
    val sortedSongs = remember(songs, sortOption) { sortSongs(songs, sortOption) }

    val hazeState = rememberHazeState()
    val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val listState = rememberLazyListState()
    val titleScrolled by remember {
        derivedStateOf { blurSupported && listState.canScrollBackward }
    }

    BlurTopBarLayout(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .blurTopBar(hazeState, titleScrolled)
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBackIos,
                            contentDescription = Strings.get("back"),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp).offset(x = 4.6.dp)
                        )
                    }
                }
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        },
        content = { topBarHeight ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (blurSupported) Modifier.hazeSource(hazeState) else Modifier),
                contentPadding = PaddingValues(top = topBarHeight, bottom = 80.dp)
            ) {

            item {
                SwipeDeckHeaderCard(
                    title = card.title,
                    subtitle = card.subtitle,
                    covers = uniqueCovers,
                    initialIndex = initialCoverIndex,
                    onCoverChange = { path ->
                        ArtistCoverPrefs.get(context).setSelectedCover(deckKey, path)
                    }
                )
            }
            item { Spacer(Modifier.height(4.dp)) }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = Strings.get("recommend_songs"),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                fontWeight = FontWeight.Bold
            )
        }

        if (songs.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SortButton(
                        sortOption = sortOption,
                        onSortOptionChange = { sortOption = it }
                    )
                }
            }
        }

        if (songs.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = Strings.get("recommend_empty"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(sortedSongs, key = { song -> song.id.toString() + "_" + song.data }) { song ->
                SongRow(
                    song = song,
                    isPlaying = playerState.isPlaying && playerState.currentSong?.id == song.id,
                    isCurrent = playerState.currentSong?.id == song.id,
                    onClick = {
                        if (playerState.currentSong?.id == song.id) onOpenPlayer()
                        else onPlaySong(song, sortedSongs)
                    },
                    onAdd = { onAddSong(song) },
                    onLongClick = { onLongPressSong(song) }
                )
            }
        }
        }
        }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    library: LibraryState,
    playerState: MusicPlayerManager.PlayerState,
    onPlaySong: (Song, List<Song>) -> Unit,
    onAddSong: (Song) -> Unit,
    onLongPressSong: (Song) -> Unit = {},
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    isActive: Boolean = true,
    topNavMode: Boolean = false,

    bottomPadding: Dp = 100.dp
) {
    var query by remember { mutableStateOf("") }
    var searchedQuery by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val context = androidx.compose.ui.platform.LocalContext.current

    val historyDao = remember { com.xiaowei.player.data.db.AppDatabase.get(context).searchHistoryDao() }
    val scope = rememberCoroutineScope()

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val rootView = androidx.compose.ui.platform.LocalView.current

    fun hideKeyboardAndClearFocus() {
        keyboardController?.hide()
        focusManager.clearFocus()
        try {
            val imm = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                as? android.view.inputmethod.InputMethodManager
            imm?.hideSoftInputFromWindow(rootView.windowToken, 0)
        } catch (_: Exception) {
        }
    }

    var history by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(Unit) {
        history = withContext(Dispatchers.IO) { historyDao.getRecent() }
    }

    val hotKeywords = remember {
        Strings.get("search_hot_keywords").split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun addToHistory(keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return

        history = (listOf(k) + history.filter { it != k }).take(10)
        scope.launch {
            withContext(Dispatchers.IO) {
                historyDao.insert(
                    com.xiaowei.player.data.db.SearchHistoryEntity(
                        keyword = k,
                        addedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun clearHistory() {
        history = emptyList()
        scope.launch {
            withContext(Dispatchers.IO) { historyDao.clear() }
        }
    }

    LaunchedEffect(isActive) {
        if (!isActive) {
            hideKeyboardAndClearFocus()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                hideKeyboardAndClearFocus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val results = remember(searchedQuery, library.activeSongs) {
        val q = searchedQuery.trim()
        if (q.isEmpty()) emptyList()
        else library.activeSongs.filter {
            it.title.contains(q, true) ||
            it.artist.contains(q, true) ||
            it.album.contains(q, true)
        }
    }

    var sortOption by remember { mutableStateOf(SortOption.DEFAULT) }
    val sortedResults = remember(results, sortOption) { sortSongs(results, sortOption) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
        ) {

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .then(if (topNavMode) Modifier.padding(top = 72.dp) else Modifier)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .size(22.dp)
                )
                TextField(
                    value = query,
                    onValueChange = {
                        query = it
                        if (it.trim() != searchedQuery) searchedQuery = ""
                    },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .focusProperties { canFocus = isActive },
                    placeholder = {
                        Text(
                            text = Strings.get("search_hint"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            val k = query.trim()
                            if (k.isNotEmpty()) {
                                searchedQuery = k
                                addToHistory(k)
                            }
                            hideKeyboardAndClearFocus()
                        }
                    ),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary
                    ),
                    textStyle = MaterialTheme.typography.bodyLarge
                )
                if (query.isNotEmpty()) {
                    IconButton(onClick = {
                        query = ""
                        searchedQuery = ""
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = Strings.get("search_clear"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        val q = searchedQuery.trim()
        if (q.isEmpty()) {

            LazyColumn(
                contentPadding = PaddingValues(bottom = bottomPadding)
            ) {

                if (history.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = Strings.get("search_history"),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )

                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = Strings.get("search_clear_history"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = { clearHistory() })
                                    .padding(4.dp)
                            )
                        }
                    }
                    item {
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            history.forEach { keyword ->
                                SearchChip(
                                    text = keyword,
                                    onClick = {
                                        query = keyword
                                        searchedQuery = keyword
                                        addToHistory(keyword)

                                        hideKeyboardAndClearFocus()
                                    }
                                )
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = Strings.get("search_hot"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
                item {
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        hotKeywords.forEach { keyword ->
                            SearchChip(
                                text = keyword,
                                onClick = {
                                    query = keyword
                                    searchedQuery = keyword
                                    addToHistory(keyword)

                                    hideKeyboardAndClearFocus()
                                }
                            )
                        }
                    }
                }
            }
        } else if (results.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = Strings.get("search_no_result", q),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {

            LazyColumn(
                contentPadding = PaddingValues(bottom = bottomPadding)
            ) {
                item {
                    Text(
                        text = Strings.get("search_result_count", results.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SortButton(
                            sortOption = sortOption,
                            onSortOptionChange = { sortOption = it }
                        )
                    }
                }
                items(sortedResults, key = { song -> song.id.toString() + "_" + song.data }) { song ->
                    SongRow(
                        song = song,
                        isPlaying = playerState.isPlaying && playerState.currentSong?.id == song.id,
                        isCurrent = playerState.currentSong?.id == song.id,
                        onClick = {

                            hideKeyboardAndClearFocus()
                            if (playerState.currentSong?.id == song.id) onOpenPlayer()
                            else onPlaySong(song, sortedResults)
                        },
                        onAdd = { onAddSong(song) },
                        onLongClick = { onLongPressSong(song) }
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun SearchChip(text: String, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 900f),
        label = "searchChipScale"
    )
    Surface(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            ),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
