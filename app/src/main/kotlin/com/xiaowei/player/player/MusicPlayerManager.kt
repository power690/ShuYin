package com.xiaowei.player.player

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.support.v4.media.session.MediaSessionCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.xiaowei.player.data.AudioMixPrefs
import com.xiaowei.player.data.PlaybackPrefs
import com.xiaowei.player.data.Song
import com.xiaowei.player.data.WebDavPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MusicPlayerManager(
    private val context: Context,
    private val playbackPrefs: PlaybackPrefs? = null,
    
    private val lyricsLoader: (suspend (Song) -> String?)? = null
) {

    private val scope = CoroutineScope(Dispatchers.Main + Job())

    private var lyricsReloadJob: Job? = null

    
    private fun tryReloadLyricsIfNeeded(song: Song) {
        
        if (song.source != "webdav") {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            if (!android.os.Environment.isExternalStorageManager()) return
        }
        
        if (song.hasLyrics) return
        
        val loader = lyricsLoader ?: return

        lyricsReloadJob?.cancel()
        lyricsReloadJob = scope.launch {
            
            delay(200)
            val lyrics = try { loader(song) } catch (_: Exception) { null }
            if (lyrics.isNullOrBlank()) return@launch
            
            val current = _state.value.currentSong ?: return@launch
            if (current.id != song.id) return@launch
            
            _state.update { s ->
                val cur = s.currentSong
                if (cur?.id == song.id) s.copy(currentSong = cur.copy(lyrics = lyrics))
                else s
            }
            
            val idx = playlist.indexOfFirst { it.id == song.id }
            if (idx in playlist.indices) {
                playlist = playlist.toMutableList().also { l ->
                    l[idx] = l[idx].copy(lyrics = lyrics)
                }
            }
        }
    }

    val player: ExoPlayer by lazy {

        val renderersFactory = androidx.media3.exoplayer.DefaultRenderersFactory(context)
            .setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableAudioTrackPlaybackParams(true)

        val mediaAudioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val dataSourceFactory = DataSource.Factory {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(30_000)
                .setAllowCrossProtocolRedirects(true)
            val headers = HashMap<String, String>()
            val account = WebDavPrefs.get(context).activeAccount()
            account?.let {
                headers["Authorization"] = it.authHeader()
            }
            httpFactory.setDefaultRequestProperties(headers)
            DefaultDataSource(context, httpFactory.createDataSource())
        }

        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory, io.github.eugenedibtsev.media3.ape.ApeSupport.extractorsFactory()))
            .setAudioAttributes(
                mediaAudioAttributes,
                !AudioMixPrefs.get(context).mixWithOthers
            )
            .setHandleAudioBecomingNoisy(true)
            .build().apply {
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
                    if (playbackState == Player.STATE_BUFFERING) {
                        scheduleBufferingSlowHint()
                        scheduleNetworkStallWatch()
                    } else {
                        cancelBufferingSlowHint()
                        cancelNetworkStallWatch()
                        if (playbackState == Player.STATE_READY) pausedByNetwork = false
                    }
                    if (playbackState == Player.STATE_ENDED) {

                        autoAdvanceToNext()
                    }
                }
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    _state.update { it.copy(isPlaying = playWhenReady) }
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {

                    _state.update { it.copy(isPlaying = player.playWhenReady) }
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    pausedByNetwork = false
                    cancelNetworkStallWatch()
                    cancelBufferingSlowHint()
                    if (player.playWhenReady) player.pause()
                    _state.update { it.copy(isPlaying = false, isBuffering = false) }
                    val song = _state.value.currentSong
                    if (song?.source == "webdav") {
                        android.widget.Toast.makeText(
                            context,
                            com.xiaowei.player.i18n.Strings.get("webdav_error_network"),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                        _state.value.playMode == PlayMode.SHUFFLE && playlist.size > 1) {
                        playAtIndexInternal(nextShuffleIndex())
                        return
                    }
                    val idx = currentMediaItemIndex
                    shuffleQueue.remove(idx)
                    _state.update { s ->
                        s.copy(
                            currentSong = playlist.getOrNull(idx),
                            currentIndex = idx
                        )
                    }

                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ||
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        savePlaybackStateSnapshot(positionMs = player.currentPosition)
                    }

                    
                    playlist.getOrNull(idx)?.let { tryReloadLyricsIfNeeded(it) }
                    scheduleNetworkStallWatch()
                }
            })
        }
    }

    val mediaSession: MediaSessionCompat by lazy {
        MediaSessionCompat(context, "ShuYinMusicSession").apply {
            isActive = true
        }
    }

    var playlist: List<Song> = emptyList()
        private set

    data class PlayerState(
        val currentSong: Song? = null,
        val isPlaying: Boolean = false,
        val isBuffering: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val positionUpdateNanos: Long = 0L,

        val playMode: PlayMode = PlayMode.SEQUENCE,

        val currentIndex: Int = -1
    )

    enum class PlayMode { SEQUENCE, SHUFFLE, REPEAT_ONE }

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var tickerJob: Job? = null

    private var bufferingHintJob: Job? = null
    private var bufferingHintShown = false
    private var networkStallJob: Job? = null
    private var pausedByNetwork = false
    private var stallSeconds = 0
    private var lastStallPositionMs = 0L

    private fun scheduleBufferingSlowHint() {
        val song = _state.value.currentSong ?: return
        if (song.source != "webdav") return
        if (bufferingHintShown) return
        cancelBufferingSlowHint()
        bufferingHintJob = scope.launch {
            delay(8000)
            if (player.playbackState == Player.STATE_BUFFERING &&
                player.playWhenReady &&
                !bufferingHintShown &&
                _state.value.currentSong?.id == song.id
            ) {
                bufferingHintShown = true
                android.widget.Toast.makeText(
                    context,
                    com.xiaowei.player.i18n.Strings.get("webdav_buffer_slow"),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun cancelBufferingSlowHint() {
        bufferingHintJob?.cancel()
        bufferingHintJob = null
    }

    private fun scheduleNetworkStallWatch() {
        val song = _state.value.currentSong
        if (song == null || song.source != "webdav") return
        cancelNetworkStallWatch()
        lastStallPositionMs = player.currentPosition
        networkStallJob = scope.launch {
            while (true) {
                delay(1000)
                if (player.playbackState != Player.STATE_BUFFERING) break
                val posNow = player.currentPosition
                val advancing = posNow != lastStallPositionMs
                lastStallPositionMs = posNow
                if (!advancing && player.playWhenReady) {
                    stallSeconds++
                    val thresholdMs = networkStallThresholdMs()
                    if (thresholdMs != null && stallSeconds * 1000L >= thresholdMs) {
                        pausedByNetwork = true
                        stallSeconds = 0
                        player.pause()
                        _state.update { it.copy(isPlaying = false) }
                        android.widget.Toast.makeText(
                            context,
                            com.xiaowei.player.i18n.Strings.get("network_not_connected"),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    stallSeconds = 0
                }
            }
        }
    }

    private fun cancelNetworkStallWatch() {
        networkStallJob?.cancel()
        networkStallJob = null
        stallSeconds = 0
    }

    private fun networkStallThresholdMs(): Long? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val network = cm.activeNetwork ?: return if (pausedByNetwork) 10_000L else 30_000L
        val caps = cm.getNetworkCapabilities(network)
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return if (pausedByNetwork) 10_000L else 30_000L
        }
        return if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) 30_000L else 10_000L
    }

    fun playQueue(songs: List<Song>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        playlist = songs
        lastShuffledIndex = startIndex.coerceIn(0, songs.lastIndex)
        rebuildShuffleQueue()

        player.setMediaItems(
            songs.map { it.toMediaItem() },
            startIndex.coerceIn(0, songs.lastIndex),
            0L
        )
        player.prepare()
        player.playWhenReady = true
        _state.update {
            it.copy(
                currentSong = songs[startIndex],
                currentIndex = startIndex
            )
        }
        startPlaybackService()
        startTicker()
        
        tryReloadLyricsIfNeeded(songs[startIndex])
    }

    fun playAtIndex(index: Int) {
        if (index < 0 || index >= playlist.size) return
        player.seekToDefaultPosition(index)
        player.prepare()
        player.playWhenReady = true
        _state.update {
            it.copy(
                currentSong = playlist[index],
                currentIndex = index
            )
        }
        startPlaybackService()
        startTicker()

        tryReloadLyricsIfNeeded(playlist[index])
    }

    fun requestPlaySong(song: Song) {
        if (playlist.isEmpty()) {
            playQueue(listOf(song), 0)
            showAddedToNextToast()
            return
        }
        val existingIdx = playlist.indexOfFirst { it.id == song.id }
        if (existingIdx >= 0) {
            moveSongToNext(existingIdx)
            showAddedToNextToast()
            return
        }
        val insertAt = (_state.value.currentIndex + 1).coerceIn(0, playlist.size)
        playlist = playlist.toMutableList().apply { add(insertAt, song) }
        try {
            player.addMediaItem(insertAt, song.toMediaItem())
        } catch (_: Exception) {
            player.addMediaItem(song.toMediaItem())
        }
        if (_state.value.currentSong == null) {
            playAtIndex(insertAt)
        } else {
            savePlaybackStateSnapshot(positionMs = player.currentPosition)
        }
        showAddedToNextToast()
    }

    private fun moveSongToNext(index: Int) {
        val current = _state.value.currentIndex
        if (index == current) return
        val target = if (index > current) current + 1 else current
        try {
            player.moveMediaItem(index, target)
        } catch (_: Exception) {
            return
        }
        playlist = playlist.toMutableList().apply {
            val item = removeAt(index)
            add(target, item)
        }
        val newCurrent = if (index < current) current - 1 else current
        _state.update {
            it.copy(
                currentSong = playlist.getOrNull(newCurrent),
                currentIndex = newCurrent
            )
        }
        savePlaybackStateSnapshot(positionMs = player.currentPosition)
    }

    private fun showAddedToNextToast() {
        android.widget.Toast.makeText(
            context,
            com.xiaowei.player.i18n.Strings.get("added_to_play_next"),
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    fun playAllFrom(songs: List<Song>, song: Song) {
        if (songs.isEmpty()) return
        val startIndex = songs.indexOfFirst { it.id == song.id }.let {
            if (it >= 0) it else 0
        }
        playQueue(songs, startIndex)
    }

    fun removeFromQueue(index: Int) {
        if (index < 0 || index >= playlist.size) return
        val current = _state.value.currentIndex
        val isRemovingCurrent = index == current

        player.removeMediaItem(index)

        playlist = playlist.toMutableList().apply { removeAt(index) }

        if (playlist.isEmpty()) {
            _state.update { it.copy(currentSong = null, currentIndex = -1) }
            savePlaybackStateSnapshot(positionMs = 0L)
            return
        }

        val newIndex = when {
            isRemovingCurrent -> current.coerceAtMost(playlist.size - 1)
            index < current -> current - 1
            else -> current
        }
        _state.update {
            it.copy(
                currentSong = playlist.getOrNull(newIndex),
                currentIndex = newIndex
            )
        }

        if (isRemovingCurrent) {
            player.seekToDefaultPosition(newIndex)
            player.prepare()
            player.playWhenReady = true
            startPlaybackService()
        }

        lastShuffledIndex = _state.value.currentIndex
        rebuildShuffleQueue()

        savePlaybackStateSnapshot(positionMs = player.currentPosition)
    }

    fun clearQueue() {
        player.clearMediaItems()
        player.stop()
        player.playWhenReady = false
        playlist = emptyList()
        _state.update { it.copy(currentSong = null, currentIndex = -1, isPlaying = false) }
        playbackPrefs?.clearSync()
    }

    fun togglePlayPause() {

        if (player.playWhenReady) {
            player.pause()
            _state.update { it.copy(isPlaying = false) }
        } else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
            _state.update { it.copy(isPlaying = true) }
            startPlaybackService()
        }
    }

    private var pendingSeekPositionMs: Long = -1L
    private var pendingSeekAtElapsed: Long = 0L

    private fun resolvePosition(raw: Long): Long {
        val target = pendingSeekPositionMs
        if (target < 0) return raw
        val since = android.os.SystemClock.elapsedRealtime() - pendingSeekAtElapsed
        if (since > 1500L || kotlin.math.abs(raw - target) <= 400L) {
            pendingSeekPositionMs = -1L
            return raw
        }
        return target
    }

    fun seekTo(positionMs: Long) {
        pendingSeekPositionMs = positionMs
        pendingSeekAtElapsed = android.os.SystemClock.elapsedRealtime()
        player.seekTo(positionMs)
        _state.update { it.copy(positionMs = positionMs) }
    }

    private val shuffleRandom = java.security.SecureRandom()
    private val shuffleQueue = ArrayDeque<Int>()
    private var lastShuffledIndex = -1

    private fun rebuildShuffleQueue() {
        shuffleQueue.clear()
        val n = playlist.size
        if (n <= 0) return
        val indices = ArrayList<Int>(n)
        for (i in 0 until n) indices.add(i)
        for (i in n - 1 downTo 1) {
            val j = shuffleRandom.nextInt(i + 1)
            val tmp = indices[i]
            indices[i] = indices[j]
            indices[j] = tmp
        }
        if (n > 1 && indices[0] == lastShuffledIndex) {
            val swapPos = 1 + shuffleRandom.nextInt(n - 1)
            val tmp = indices[0]
            indices[0] = indices[swapPos]
            indices[swapPos] = tmp
        }
        shuffleQueue.addAll(indices)
    }

    private fun nextShuffleIndex(): Int {
        if (playlist.isEmpty()) return _state.value.currentIndex
        if (shuffleQueue.isEmpty()) rebuildShuffleQueue()
        val next = shuffleQueue.removeFirstOrNull() ?: return _state.value.currentIndex
        lastShuffledIndex = next
        return next
    }

    fun skipToNext() {
        if (playlist.isEmpty()) return
        val current = _state.value.currentIndex
        if (current < 0) return
        val nextIndex = if (_state.value.playMode == PlayMode.SHUFFLE) nextShuffleIndex()
            else if (current + 1 < playlist.size) current + 1 else 0
        playAtIndexInternal(nextIndex)
    }

    fun skipToPrevious() {
        if (playlist.isEmpty()) return
        val current = _state.value.currentIndex
        if (current < 0) return
        val prevIndex = if (_state.value.playMode == PlayMode.SHUFFLE) nextShuffleIndex()
            else if (current - 1 >= 0) current - 1 else playlist.size - 1
        playAtIndexInternal(prevIndex)
    }

    private fun autoAdvanceToNext() {
        if (playlist.isEmpty()) return
        val current = _state.value.currentIndex
        if (current < 0) return
        when (_state.value.playMode) {
            PlayMode.SHUFFLE -> {

                playAtIndexInternal(nextShuffleIndex())
            }
            PlayMode.REPEAT_ONE -> {

                player.seekTo(0)
                player.playWhenReady = true
            }
            PlayMode.SEQUENCE -> {

                val nextIndex = if (current + 1 < playlist.size) current + 1 else 0
                playAtIndexInternal(nextIndex)
            }
        }
    }

    private fun playAtIndexInternal(index: Int) {
        if (index < 0 || index >= playlist.size) return
        player.seekTo(index, 0)
        player.playWhenReady = true
        _state.update {
            it.copy(
                currentSong = playlist[index],
                currentIndex = index
            )
        }
        startPlaybackService()
        
        tryReloadLyricsIfNeeded(playlist[index])
    }

    fun cyclePlayMode() {
        val next = when (_state.value.playMode) {
            PlayMode.SEQUENCE -> PlayMode.SHUFFLE
            PlayMode.SHUFFLE -> PlayMode.REPEAT_ONE
            PlayMode.REPEAT_ONE -> PlayMode.SEQUENCE
        }
        applyPlayMode(next)
        val msgKey = when (next) {
            PlayMode.SEQUENCE -> "play_mode_sequence"
            PlayMode.SHUFFLE -> "play_mode_shuffle"
            PlayMode.REPEAT_ONE -> "play_mode_repeat_one"
        }
        android.widget.Toast.makeText(
            context,
            com.xiaowei.player.i18n.Strings.get(msgKey),
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    private fun applyPlayMode(mode: PlayMode) {
        when (mode) {
            PlayMode.SEQUENCE -> {
                player.shuffleModeEnabled = false
                player.repeatMode = Player.REPEAT_MODE_OFF
                shuffleQueue.clear()
            }
            PlayMode.SHUFFLE -> {

                player.shuffleModeEnabled = false
                player.repeatMode = Player.REPEAT_MODE_OFF
                lastShuffledIndex = _state.value.currentIndex
                rebuildShuffleQueue()
            }
            PlayMode.REPEAT_ONE -> {
                player.shuffleModeEnabled = false
                player.repeatMode = Player.REPEAT_MODE_ONE
                shuffleQueue.clear()
            }
        }
        _state.update { it.copy(playMode = mode) }
    }

    fun updateAudioFocusHandling(mixWithOthers: Boolean) {
        try {
            val attrs = AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build()
            player.setAudioAttributes(attrs, !mixWithOthers)
        } catch (_: Exception) {
        }
    }

    fun release() {

        if (playlist.isNotEmpty()) {
            savePlaybackStateSnapshot(positionMs = player.currentPosition)
        }
        tickerJob?.cancel()
        cancelNetworkStallWatch()
        player.release()
        mediaSession.release()
    }

    private fun savePlaybackStateSnapshot(positionMs: Long) {
        val prefs = playbackPrefs ?: return
        if (playlist.isEmpty()) {
            prefs.clearSync()
            return
        }
        prefs.saveSync(
            PlaybackPrefs.SavedState(
                songIds = playlist.map { it.id },
                currentIndex = _state.value.currentIndex.coerceIn(0, playlist.lastIndex),
                positionMs = positionMs.coerceAtLeast(0L),
                playModeName = _state.value.playMode.name
            )
        )
    }

    fun restoreFromPrefs(allSongs: List<Song>): Boolean {
        val prefs = playbackPrefs ?: return false
        val saved = prefs.loadSync() ?: return false
        if (saved.songIds.isEmpty()) return false

        val songMap = allSongs.associateBy { it.id }
        val restoredPlaylist = saved.songIds.mapNotNull { songMap[it] }
        if (restoredPlaylist.isEmpty()) {

            prefs.clearSync()
            return false
        }

        val savedIndexId = saved.songIds.getOrNull(saved.currentIndex.coerceIn(0, saved.songIds.lastIndex))
        val restoredIndex = if (savedIndexId != null) {
            restoredPlaylist.indexOfFirst { it.id == savedIndexId }
        } else 0
        val safeIndex = restoredIndex.coerceAtLeast(0).coerceAtMost(restoredPlaylist.lastIndex)

        val restoredMode = runCatching {
            PlayMode.valueOf(saved.playModeName)
        }.getOrDefault(PlayMode.SEQUENCE)

        playlist = restoredPlaylist
        player.setMediaItems(
            restoredPlaylist.map { it.toMediaItem() },
            safeIndex,
            saved.positionMs.coerceAtLeast(0L)
        )

        player.prepare()
        player.playWhenReady = false
        applyPlayMode(restoredMode)

        _state.update {
            it.copy(
                currentSong = restoredPlaylist.getOrNull(safeIndex),
                currentIndex = safeIndex,
                positionMs = saved.positionMs.coerceAtLeast(0L),
                playMode = restoredMode,
                isPlaying = false
            )
        }
        startTicker()
        return true
    }

    private fun startPlaybackService() {
        try {
            if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                PlaybackService.startService(context)
            }
        } catch (_: Exception) {
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var saveCounter = 0
            while (true) {
                val pos = resolvePosition(player.currentPosition).coerceAtLeast(0)
                val dur = player.duration.coerceAtLeast(0)
                val nowNanos = System.nanoTime()
                _state.update { it.copy(positionMs = pos, durationMs = dur, positionUpdateNanos = nowNanos) }

                saveCounter++
                if (saveCounter >= 40 && playlist.isNotEmpty()) {
                    saveCounter = 0
                    savePlaybackStateSnapshot(positionMs = pos)
                }
                delay(50)
            }
        }
    }

    private fun Song.toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(displayArtist)
            .setAlbumTitle(displayAlbum)
            .setAlbumArtist(albumArtist ?: displayArtist)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()

        val playUri = when (source) {
            "webdav" -> {
                Uri.parse(data)
            }
            "custom_path", "mediastore_files" -> {

                try {
                    Uri.fromFile(java.io.File(data))
                } catch (_: Exception) {
                    Uri.parse(data)
                }
            }
            else -> {

                if (id > 0) {
                    ContentUris.withAppendedId(
                        android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                } else {

                    try {
                        if (data.startsWith("content://") || data.startsWith("file://")) {
                            Uri.parse(data)
                        } else if (data.isNotBlank()) {
                            Uri.fromFile(java.io.File(data))
                        } else {
                            Uri.EMPTY
                        }
                    } catch (_: Exception) {
                        Uri.parse(data)
                    }
                }
            }
        }
        return MediaItem.Builder()
            .setUri(playUri)
            .setMediaId(id.toString())
            .setMediaMetadata(metadata)
            .build()
    }

    companion object {
        private const val TAG = "MusicPlayerManager"
    }
}
