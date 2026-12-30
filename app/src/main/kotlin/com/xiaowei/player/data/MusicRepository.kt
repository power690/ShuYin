package com.xiaowei.player.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.mpatric.mp3agic.Mp3File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class MusicRepository(private val context: Context) {

    private class FileStat(val size: Long, val mtime: Long)

    private class ScanTree(
        val files: List<File>,
        val fileStats: Map<String, FileStat>,
        val dirSigs: Map<String, Long>
    )

    private class ScanCacheEntry(
        val path: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val dirSig: Long,
        val song: Song
    )

    suspend fun loadAllMusic(): List<Song> = withContext(Dispatchers.IO) {
        lrcDirCache.clear()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ARTIST_ID,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DISPLAY_NAME
        )

        val selection = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.M) {
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR LOWER(${MediaStore.Audio.Media.MIME_TYPE}) LIKE 'audio/%'"
        } else {
            "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        }
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        val songs = mutableListOf<Song>()

        try {
            context.contentResolver.query(
                collection, projection, selection, null, sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val artistIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST_ID)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumArtistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ARTIST)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val displayCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)

                coroutineScope {
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)

                        val rawData = cursor.getString(dataCol) ?: ""
                        val data = resolveRealFilePath(rawData)
                        var title = cursor.getString(titleCol) ?: com.xiaowei.player.i18n.Strings.get("unknown_title")
                        val mime = cursor.getString(mimeCol)
                        val displayName = cursor.getString(displayCol) ?: title
                        var artist = cursor.getString(artistCol) ?: ""
                        var album = cursor.getString(albumCol) ?: ""
                        var albumArtist = cursor.getString(albumArtistCol)
                        var duration = cursor.getLong(durationCol)
                        var track = cursor.getInt(trackCol)
                        var year = cursor.getInt(yearCol)

                        if (data.lowercase().endsWith(".wav")) {
                            val wavTag = cachedWavTag(data)
                            if (wavTag != null) {
                                wavTag.title?.let { title = it }
                                wavTag.artist?.let { artist = it }
                                wavTag.album?.let { album = it }
                                wavTag.albumArtist?.let { albumArtist = it }
                                if (year == 0 && wavTag.year > 0) year = wavTag.year
                                if (track == 0 && wavTag.track > 0) track = wavTag.track
                                if (duration <= 0L && wavTag.durationMs > 0L) duration = wavTag.durationMs
                            }
                        }

                        if (data.lowercase().endsWith(".ape")) {
                            val apeTag = ApeMetadataParser.parse(File(data))
                            if (apeTag != null) {
                                apeTag.title?.let { title = it }
                                apeTag.artist?.let { artist = it }
                                apeTag.album?.let { album = it }
                                apeTag.albumArtist?.let { albumArtist = it }
                                if (year == 0 && apeTag.year > 0) year = apeTag.year
                                if (track == 0 && apeTag.track > 0) track = apeTag.track
                                if (duration <= 0L && apeTag.durationMs > 0L) duration = apeTag.durationMs
                            }
                        }

                        val albumId = albumKey(album)

                        val lyrics = readLyrics(data, mime)

                        songs.add(
                            Song(
                                id = id,
                                title = title,
                                artist = artist,
                                artistId = cursor.getLong(artistIdCol),
                                album = album,
                                albumId = albumId,
                                albumArtist = albumArtist,
                                duration = duration,
                                data = data,
                                dateAdded = cursor.getLong(dateCol),
                                track = track,
                                year = year,
                                lyrics = lyrics,
                                mimeType = mime,
                                size = cursor.getLong(sizeCol),
                                quality = cachedQuality(data, duration)
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query MediaStore", e)
        }

        val apeSupplement = queryApeFilesFromMediaStore(songs)
        songs.addAll(apeSupplement)

        var deduped = dedupeSongs(songs)

        if (deduped.isEmpty() && Build.VERSION.SDK_INT <= Build.VERSION_CODES.M) {
            try {
                val externalRoot = Environment.getExternalStorageDirectory()
                if (externalRoot != null && externalRoot.exists() && externalRoot.isDirectory) {
                    val fileSongs = loadMusicFromPath(externalRoot.absolutePath)
                    if (fileSongs.isNotEmpty()) {
                        deduped = fileSongs
                    }
                }
            } catch (_: Exception) {
            }
        }

        Log.i(TAG, "Loaded ${deduped.size} songs from MediaStore")
        deduped
    }

    suspend fun loadMusicFromPath(rootPath: String): List<Song> = withContext(Dispatchers.IO) {
        val rootFile = File(rootPath)
        if (!rootFile.exists() || !rootFile.isDirectory) {
            Log.w(TAG, "Custom path does not exist or not a directory: $rootPath")
            return@withContext emptyList()
        }

        val supportedExtensions = setOf("mp3", "flac", "ogg", "m4a", "aac", "wav", "opus", "ape")
        val songs = mutableListOf<Song>()

        lrcDirCache.clear()

        try {

            val cache = loadScanCache()
            val scanTree = collectAudioFiles(rootFile, supportedExtensions)

            val audioFiles = scanTree.files.sortedByDescending { file ->
                scanTree.fileStats[file.absolutePath]?.mtime ?: 0L
            }

            val hitCount = AtomicInteger(0)
            val semaphore = Semaphore(SCAN_PARALLELISM)
            coroutineScope {
                val loaded = audioFiles.map { file ->
                    async {
                        semaphore.withPermit {
                            resolveSong(file, scanTree, cache, hitCount)
                        }
                    }
                }.awaitAll()
                songs.addAll(loaded.filterNotNull())
            }

            if (hitCount.get() != songs.size || cache.size != songs.size) {
                saveScanCache(songs, scanTree)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to scan custom path: $rootPath", e)
        }

        val deduped = dedupeSongs(songs)
        Log.i(TAG, "Loaded ${deduped.size} songs from custom path: $rootPath")
        deduped
    }

    private fun queryApeFilesFromMediaStore(existing: List<Song>): List<Song> {
        val knownPaths = HashSet<String>()
        for (song in existing) {
            if (song.data.isNotBlank()) knownPaths.add(song.data.lowercase())
        }
        val result = mutableListOf<Song>()
        try {
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Files.getContentUri("external")
            }
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Files.FileColumns.MIME_TYPE,
                MediaStore.Audio.Media.SIZE
            )
            val selection = "LOWER(${MediaStore.Audio.Media.DATA}) LIKE '%.ape' OR ${MediaStore.Files.FileColumns.MIME_TYPE} IN ('audio/ape','audio/x-ape')"
            context.contentResolver.query(collection, projection, selection, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)

                while (cursor.moveToNext()) {
                    val rawData = cursor.getString(dataCol) ?: ""
                    val data = resolveRealFilePath(rawData)
                    if (data.isBlank() || data.lowercase() in knownPaths) continue
                    knownPaths.add(data.lowercase())

                    var title = cursor.getString(titleCol) ?: com.xiaowei.player.i18n.Strings.get("unknown_title")
                    var artist = cursor.getString(artistCol) ?: ""
                    var album = cursor.getString(albumCol) ?: ""
                    var duration = cursor.getLong(durationCol)
                    var track = 0
                    var year = 0

                    val apeTag = ApeMetadataParser.parse(File(data))
                    if (apeTag != null) {
                        apeTag.title?.let { title = it }
                        apeTag.artist?.let { artist = it }
                        apeTag.album?.let { album = it }
                        if (duration <= 0L && apeTag.durationMs > 0L) duration = apeTag.durationMs
                        if (apeTag.year > 0) year = apeTag.year
                        if (apeTag.track > 0) track = apeTag.track
                    }

                    val lyrics = readLyrics(data, cursor.getString(mimeCol))
                    val artistId = artist.hashCode().toLong() and 0xFFFFFFFFL
                    val albumId = albumKey(album)

                    result.add(
                        Song(
                            id = cursor.getLong(idCol),
                            title = title,
                            artist = artist,
                            artistId = artistId,
                            album = album,
                            albumId = albumId,
                            albumArtist = null,
                            duration = duration,
                            data = data,
                            dateAdded = cursor.getLong(dateCol),
                            track = track,
                            year = year,
                            lyrics = lyrics,
                            mimeType = cursor.getString(mimeCol) ?: "audio/x-ape",
                            size = cursor.getLong(sizeCol),
                            source = "mediastore_files",
                            quality = cachedQuality(data, duration)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query APE files from MediaStore", e)
        }
        return result
    }

    private fun readSongFromFile(file: File): Song? {
        val filePath = file.absolutePath
        if (filePath.lowercase().endsWith(".ape")) {
            return readApeSongFromFile(file)
        }
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(filePath)
            val wavTag = if (filePath.lowercase().endsWith(".wav")) cachedWavTag(filePath) else null
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: wavTag?.title
                ?: file.nameWithoutExtension
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
                ?: wavTag?.artist
                ?: ""
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }
                ?: wavTag?.album
                ?: ""
            val albumArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                ?.takeIf { it.isNotBlank() }
                ?: wavTag?.albumArtist
            val durationStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val duration = durationStr?.toLongOrNull() ?: 0L
            val finalDuration = if (duration > 0) duration else (wavTag?.durationMs ?: 0L)
            val yearStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
            val yearRead = yearStr?.toIntOrNull() ?: 0
            val year = if (yearRead > 0) yearRead else (wavTag?.year ?: 0)
            val mimeTypeStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            val trackStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            val trackRead = trackStr?.split("/")?.firstOrNull()?.toIntOrNull() ?: 0
            val track = if (trackRead > 0) trackRead else (wavTag?.track ?: 0)

            val id = filePath.hashCode().toLong() and 0xFFFFFFFFL
            val albumId = albumKey(album)
            val artistId = artist.hashCode().toLong() and 0xFFFFFFFFL

            val lyrics = readLyrics(filePath, mimeTypeStr)

            return Song(
                id = id,
                title = title,
                artist = artist,
                artistId = artistId,
                album = album,
                albumId = albumId,
                albumArtist = albumArtist,
                duration = finalDuration,
                data = filePath,
                dateAdded = file.lastModified() / 1000,
                track = track,
                year = year,
                lyrics = lyrics,
                mimeType = mimeTypeStr,
                size = file.length(),
                source = "custom_path",
                quality = AudioQualityParser.parseFile(file, finalDuration)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read metadata: $filePath - ${e.message}")
            return null
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Failed to read metadata: $filePath - OOM")
            return null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    private fun readApeSongFromFile(file: File): Song? {
        val filePath = file.absolutePath
        return try {
            val apeTag = ApeMetadataParser.parse(file)
            val title = apeTag?.title?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            val artist = apeTag?.artist?.takeIf { it.isNotBlank() } ?: ""
            val album = apeTag?.album?.takeIf { it.isNotBlank() } ?: ""
            val albumArtist = apeTag?.albumArtist?.takeIf { it.isNotBlank() }
            val duration = apeTag?.durationMs ?: 0L
            val year = apeTag?.year ?: 0
            val track = apeTag?.track ?: 0

            val id = filePath.hashCode().toLong() and 0xFFFFFFFFL
            val albumId = albumKey(album)
            val artistId = artist.hashCode().toLong() and 0xFFFFFFFFL

            val lyrics = readLyrics(filePath, "audio/x-ape")

            Song(
                id = id,
                title = title,
                artist = artist,
                artistId = artistId,
                album = album,
                albumId = albumId,
                albumArtist = albumArtist,
                duration = duration,
                data = filePath,
                dateAdded = file.lastModified() / 1000,
                track = track,
                year = year,
                lyrics = lyrics,
                mimeType = "audio/x-ape",
                size = file.length(),
                source = "custom_path",
                quality = AudioQualityParser.parseFile(file, duration)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read APE metadata: $filePath - ${e.message}")
            null
        }
    }

    private fun resolveSong(
        file: File,
        tree: ScanTree,
        cache: Map<String, ScanCacheEntry>,
        hitCount: AtomicInteger
    ): Song? {
        val path = file.absolutePath
        val cached = cache[path]
        if (cached != null) {
            val stat = tree.fileStats[path]
            val sig = tree.dirSigs[file.parentFile?.absolutePath]
            if (stat != null &&
                cached.sizeBytes == stat.size &&
                cached.lastModifiedMs == stat.mtime &&
                cached.dirSig == sig
            ) {
                hitCount.incrementAndGet()
                return cached.song
            }
        }
        return readSongFromFile(file)
    }

    private suspend fun collectAudioFiles(
        dir: File,
        extensions: Set<String>
    ): ScanTree {
        val children = dir.listFiles()
            ?: return ScanTree(emptyList(), emptyMap(), emptyMap())
        val files = mutableListOf<File>()
        val stats = HashMap<String, FileStat>()
        val subDirs = mutableListOf<File>()
        val nonAudio = mutableListOf<Pair<String, Long>>()
        for (child in children) {
            if (child.isDirectory) {
                subDirs.add(child)
            } else if (child.isFile) {
                val ext = child.extension.lowercase()
                if (ext in extensions) {
                    files.add(child)
                    stats[child.absolutePath] = FileStat(child.length(), child.lastModified())
                } else {
                    nonAudio.add(child.name to child.lastModified())
                }
            }
        }
        val dirSigs = HashMap<String, Long>()
        dirSigs[dir.absolutePath] = dirSignature(nonAudio)
        if (subDirs.isEmpty()) {
            return ScanTree(files, stats, dirSigs)
        }
        val fromSubDirs = coroutineScope {
            subDirs.map { sub ->
                async { collectAudioFiles(sub, extensions) }
            }.awaitAll()
        }
        val mergedFiles = files.toMutableList()
        val mergedStats = HashMap(stats)
        for (r in fromSubDirs) {
            mergedFiles.addAll(r.files)
            mergedStats.putAll(r.fileStats)
            dirSigs.putAll(r.dirSigs)
        }
        return ScanTree(mergedFiles, mergedStats, dirSigs)
    }

    private fun dirSignature(entries: List<Pair<String, Long>>): Long {
        if (entries.isEmpty()) return 0L
        val sb = StringBuilder()
        for ((name, mtime) in entries.sortedBy { it.first }) {
            sb.append(name).append(':').append(mtime).append('|')
        }
        val digest = MessageDigest.getInstance("MD5")
            .digest(sb.toString().toByteArray(Charsets.UTF_8))
        var v = 0L
        for (i in 0 until 8) {
            v = (v shl 8) or (digest[i].toLong() and 0xFFL)
        }
        return v
    }

    private fun resolveRealFilePath(rawPath: String): String {
        if (rawPath.isBlank()) return rawPath

        if (File(rawPath).exists()) return rawPath

        if (rawPath.contains("%")) {
            try {
                val decoded = java.net.URLDecoder.decode(rawPath, "UTF-8")
                if (decoded != rawPath && File(decoded).exists()) {
                    return decoded
                }
            } catch (_: Exception) {

            }
        }

        return rawPath
    }

    private fun readLyrics(filePath: String, mime: String?): String? {
        if (filePath.isBlank()) return null
        val lrc = readLrcFile(filePath)
        if (!lrc.isNullOrBlank()) return lrc

        return try {
            val lower = filePath.lowercase()
            when {
                mime?.contains("flac", ignoreCase = true) == true || lower.endsWith(".flac") ->
                    FlacLyricsParser.readLyrics(filePath)
                mime?.contains("mp3", ignoreCase = true) == true || lower.endsWith(".mp3") ->
                    readMp3Uslt(filePath)
                mime?.contains("wav", ignoreCase = true) == true || lower.endsWith(".wav") ->
                    cachedWavTag(filePath)?.lyrics
                lower.endsWith(".ape") ->
                    ApeMetadataParser.parse(File(filePath))?.lyrics
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    
    suspend fun reloadLyrics(song: Song): String? = withContext(Dispatchers.IO) {
        if (song.data.isBlank()) return@withContext null
        try {
            readLyrics(song.data, song.mimeType)
        } catch (e: Exception) {
            Log.w(TAG, "reloadLyrics failed: ${song.data} - ${e.message}")
            null
        }
    }

    private val wavTagCache = ConcurrentHashMap<String, WavTagCacheEntry>()

    private class WavTagCacheEntry(
        val sizeBytes: Long,
        val mtime: Long,
        val tag: WavId3Parser.WavTag?
    )

    private val qualityCache = ConcurrentHashMap<String, QualityCacheEntry>()

    private class QualityCacheEntry(
        val sizeBytes: Long,
        val mtime: Long,
        val quality: String?
    )

    private fun cachedQuality(path: String, durationMs: Long): String? {
        if (path.isBlank()) return null
        if (path.startsWith("http://") || path.startsWith("https://")) return null
        val file = File(path)
        if (!file.exists() || !file.canRead()) return null
        val size = file.length()
        val mtime = file.lastModified()
        val cached = qualityCache[path]
        if (cached != null && cached.sizeBytes == size && cached.mtime == mtime) {
            return cached.quality
        }
        val quality = try {
            AudioQualityParser.parseFile(file, durationMs)
        } catch (_: Exception) {
            null
        }
        qualityCache[path] = QualityCacheEntry(size, mtime, quality)
        return quality
    }

    private fun cachedWavTag(path: String): WavId3Parser.WavTag? {
        if (path.isBlank()) return null
        if (path.startsWith("http://") || path.startsWith("https://")) return null
        val file = File(path)
        if (!file.exists() || !file.canRead()) return null
        val size = file.length()
        val mtime = file.lastModified()
        val cached = wavTagCache[path]
        if (cached != null && cached.sizeBytes == size && cached.mtime == mtime) {
            return cached.tag
        }
        val tag = try {
            WavId3Parser.readTag(file)
        } catch (_: Exception) {
            null
        }
        wavTagCache[path] = WavTagCacheEntry(size, mtime, tag)
        return tag
    }

    private val lrcDirCache = ConcurrentHashMap<String, Set<String>>()

    private fun readLrcFile(songPath: String): String? {
        val songFile = File(songPath)
        val dir = songFile.parentFile ?: return null
        val base = songFile.nameWithoutExtension
        val dirNames = lrcDirCache.getOrPut(dir.absolutePath) {
            dir.listFiles()?.mapTo(HashSet()) { it.name } ?: emptySet()
        }
        val candidates = listOf(
            "$base.lrc",
            "$base.LRC",
            "$base - 歌词.lrc",
            "$base.lrc.txt",
            "$base.ttml",
            "$base.TTML",
            "$base - 歌词.ttml",
            "$base.txt"
        )
        for (name in candidates) {
            if (name in dirNames) {
                val f = File(dir, name)
                if (f.canRead()) {
                    return f.readText(Charsets.UTF_8)
                }
            }
        }
        return null
    }

    private fun readMp3Uslt(filePath: String): String? {

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        return try {
            val mp3 = Mp3File(filePath, false)
            if (mp3.hasId3v2Tag()) {
                val tag = mp3.id3v2Tag
                val lyrics = tag.lyrics
                if (!lyrics.isNullOrBlank()) lyrics else null
            } else null
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: NoClassDefFoundError) {

            null
        }
    }

    private fun scanCacheFile(): File = File(context.filesDir, CACHE_FILE_NAME)

    private fun loadScanCache(): Map<String, ScanCacheEntry> {
        try {
            val file = scanCacheFile()
            if (!file.exists() || file.length() == 0L) return emptyMap()
            DataInputStream(BufferedInputStream(FileInputStream(file), 65536)).use { dis ->
                if (dis.readInt() != CACHE_MAGIC || dis.readInt() != CACHE_VERSION) return emptyMap()
                val count = dis.readInt()
                if (count < 0 || count > 1_000_000) return emptyMap()
                val map = HashMap<String, ScanCacheEntry>(count * 2)
                repeat(count) {
                    val path = readString(dis) ?: return emptyMap()
                    val sizeBytes = dis.readLong()
                    val lastModifiedMs = dis.readLong()
                    val dirSig = dis.readLong()
                    val song = readSong(dis)
                    map[path] = ScanCacheEntry(path, sizeBytes, lastModifiedMs, dirSig, song)
                }
                return map
            }
        } catch (e: Exception) {
            Log.w(TAG, "Scan cache invalid, ignored: ${e.message}")
            return emptyMap()
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Scan cache OOM, ignored")
            return emptyMap()
        }
    }

    private fun saveScanCache(songs: List<Song>, tree: ScanTree) {
        try {
            val target = scanCacheFile()
            val tmp = File(target.parentFile, CACHE_FILE_NAME + ".tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 65536)).use { dos ->
                dos.writeInt(CACHE_MAGIC)
                dos.writeInt(CACHE_VERSION)
                dos.writeInt(songs.size)
                for (song in songs) {
                    val path = song.data
                    val stat = tree.fileStats[path]
                    writeString(dos, path)
                    dos.writeLong(stat?.size ?: 0L)
                    dos.writeLong(stat?.mtime ?: 0L)
                    dos.writeLong(tree.dirSigs[File(path).parentFile?.absolutePath] ?: 0L)
                    writeSong(dos, song)
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                Log.w(TAG, "Failed to replace scan cache file")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save scan cache: ${e.message}")
        }
    }

    private fun writeSong(dos: DataOutputStream, song: Song) {
        dos.writeLong(song.id)
        writeString(dos, song.title)
        writeString(dos, song.artist)
        dos.writeLong(song.artistId)
        writeString(dos, song.album)
        dos.writeLong(song.albumId)
        writeString(dos, song.albumArtist)
        dos.writeLong(song.duration)
        writeString(dos, song.data)
        dos.writeLong(song.dateAdded)
        dos.writeInt(song.track)
        dos.writeInt(song.year)
        writeString(dos, song.genre)
        writeCompressed(dos, song.lyrics)
        writeString(dos, song.mimeType)
        dos.writeLong(song.size)
        writeString(dos, song.source)
        writeString(dos, song.quality)
    }

    private fun readSong(dis: DataInputStream): Song {
        val id = dis.readLong()
        val title = readString(dis) ?: ""
        val artist = readString(dis) ?: ""
        val artistId = dis.readLong()
        val album = readString(dis) ?: ""
        val albumId = dis.readLong()
        val albumArtist = readString(dis)
        val duration = dis.readLong()
        val data = readString(dis) ?: ""
        val dateAdded = dis.readLong()
        val track = dis.readInt()
        val year = dis.readInt()
        val genre = readString(dis)
        val lyrics = readCompressed(dis)
        val mimeType = readString(dis)
        val size = dis.readLong()
        val source = readString(dis) ?: "mediastore"
        val quality = readString(dis)
        return Song(
            id = id,
            title = title,
            artist = artist,
            artistId = artistId,
            album = album,
            albumId = albumId,
            albumArtist = albumArtist,
            duration = duration,
            data = data,
            dateAdded = dateAdded,
            track = track,
            year = year,
            genre = genre,
            lyrics = lyrics,
            mimeType = mimeType,
            size = size,
            source = source,
            quality = quality
        )
    }

    private fun writeString(dos: DataOutputStream, value: String?) {
        if (value == null) {
            dos.writeInt(-1)
            return
        }
        val bytes = value.toByteArray(Charsets.UTF_8)
        dos.writeInt(bytes.size)
        dos.write(bytes)
    }

    private fun readString(dis: DataInputStream): String? {
        val len = dis.readInt()
        if (len < 0) return null
        if (len > MAX_STRING_BYTES) throw IOException("corrupt scan cache")
        val bytes = ByteArray(len)
        dis.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun writeCompressed(dos: DataOutputStream, value: String?) {
        if (value == null) {
            dos.writeInt(-1)
            return
        }
        val bytes = value.toByteArray(Charsets.UTF_8)
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { gzip -> gzip.write(bytes) }
        val compressed = bos.toByteArray()
        dos.writeInt(compressed.size)
        dos.write(compressed)
    }

    private fun readCompressed(dis: DataInputStream): String? {
        val len = dis.readInt()
        if (len < 0) return null
        if (len > MAX_COMPRESSED_BYTES) throw IOException("corrupt scan cache")
        val compressed = ByteArray(len)
        dis.readFully(compressed)
        return GZIPInputStream(ByteArrayInputStream(compressed)).use { gzip ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val read = gzip.read(buffer)
                if (read < 0) break
                if (out.size() + read > MAX_DECOMPRESSED_BYTES) throw IOException("corrupt scan cache")
                out.write(buffer, 0, read)
            }
            String(out.toByteArray(), Charsets.UTF_8)
        }
    }

    private val artistSplitRegex: Regex by lazy {
        Regex("""\s*(?:[&,、|/;；]|feat\.?|ft\.?|vs\.?|和|与|并)\s*""", RegexOption.IGNORE_CASE)
    }

    private fun splitArtists(rawArtist: String): List<String> {
        if (rawArtist.isBlank()) return emptyList()
        val parts = artistSplitRegex.split(rawArtist)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val seen = LinkedHashSet<String>()
        for (p in parts) seen.add(p)
        return seen.toList()
    }

    fun buildArtists(songs: List<Song>): Pair<List<Artist>, Map<String, List<Song>>> {

        val appearCount = HashMap<String, Int>()
        val unknownArtistKey = com.xiaowei.player.i18n.Strings.get("unknown_artist")
        for (s in songs) {
            val names = splitArtists(s.artist)
            if (names.isEmpty()) {
                appearCount[unknownArtistKey] = (appearCount[unknownArtistKey] ?: 0) + 1
            } else {
                for (n in names) appearCount[n] = (appearCount[n] ?: 0) + 1
            }
        }

        val grouped = LinkedHashMap<String, MutableList<Song>>()
        for (s in songs) {
            val names = splitArtists(s.artist)
            val mainArtist = when {
                names.isEmpty() -> unknownArtistKey
                names.size == 1 -> names.first()
                else -> {
                    val matched = names.firstOrNull { (appearCount[it] ?: 0) >= 2 }
                    matched ?: s.displayArtist
                }
            }
            grouped.getOrPut(mainArtist) { mutableListOf() }.add(s)
        }

        val artists = grouped.entries.map { (name, list) ->
            val firstSong = list.first()
            Artist(
                id = if (list.size == 1 && splitArtists(name).size > 1) name.hashCode().toLong()
                     else firstSong.artistId,
                name = name,
                songCount = list.size,
                albumCount = list.distinctBy { it.albumId }.size,
                totalDuration = list.sumOf { it.duration },

                firstSongData = firstSong.data
            )
        }.sortedBy { it.displayName }

        val songMap = LinkedHashMap<String, List<Song>>()
        for (a in artists) {
            songMap[a.displayName] = grouped[a.name]?.toList() ?: emptyList()
        }
        return artists to songMap
    }

    fun buildAlbums(songs: List<Song>): List<Album> {
        return songs.groupBy { it.albumId }
            .map { (albumId, list) ->
                val first = list.first()
                val albumArtist = list.firstNotNullOfOrNull {
                    it.albumArtist?.takeIf { a -> a.isNotBlank() }
                } ?: list.groupBy { it.displayArtist }
                    .maxByOrNull { it.value.size }?.key
                    ?: first.displayArtist
                Album(
                    id = albumId,
                    name = first.album,
                    artist = albumArtist,
                    year = list.mapNotNull { if (it.year > 0) it.year else null }.maxOrNull() ?: 0,
                    songCount = list.size,
                    totalDuration = list.sumOf { it.duration },
                    firstSongData = first.data
                )
            }
            .sortedBy { it.displayName }
    }

    fun buildRecommendCards(
        songs: List<Song>,
        artists: List<Artist>,
        albums: List<Album>,
        artistSongMap: Map<String, List<Song>> = emptyMap()
    ): List<RecommendCard> {
        val cards = mutableListOf<RecommendCard>()

        val eligible = songs.filter { it.duration > 60_000 }
        if (eligible.isNotEmpty()) {
            val picked = eligible.shuffled().take(20)
            cards.add(
                RecommendCard(
                    title = com.xiaowei.player.i18n.Strings.get("recommend_random_title"),
                    subtitle = com.xiaowei.player.i18n.Strings.get("recommend_random_subtitle", picked.size),
                    songs = picked
                )
            )
        }

        val longTracks = songs.filter { it.duration > 5 * 60_000 }
            .sortedByDescending { it.duration }
            .take(30)
            .shuffled()
            .take(20)
        if (longTracks.isNotEmpty()) {
            cards.add(
                RecommendCard(
                    title = com.xiaowei.player.i18n.Strings.get("recommend_long_title"),
                    subtitle = com.xiaowei.player.i18n.Strings.get("recommend_long_subtitle", longTracks.size),
                    songs = longTracks
                )
            )
        }

        val shortPick = listOf(3, 4, 5, 6, 7, 8, 9, 10, 12, 15, 20, 30, 45, 60, 120)
            .map { it * 60_000 }
            .firstOrNull { limit -> songs.any { it.duration in 60_000..limit } }
            ?.let { limit ->
                limit to songs.filter { it.duration in 60_000..limit }
                    .sortedBy { it.duration }
                    .take(30)
                    .shuffled()
                    .take(20)
            }
        if (shortPick != null && shortPick.second.isNotEmpty()) {
            val (shortLimit, shortTracks) = shortPick
            cards.add(
                RecommendCard(
                    title = com.xiaowei.player.i18n.Strings.get("recommend_short_title"),
                    subtitle = if (shortLimit == 3 * 60_000) {
                        com.xiaowei.player.i18n.Strings.get("recommend_short_subtitle", shortTracks.size)
                    } else {
                        com.xiaowei.player.i18n.Strings.get("recommend_short_subtitle_n", shortTracks.size, shortLimit / 60_000)
                    },
                    songs = shortTracks
                )
            )
        }

        return cards
    }

    companion object {
        private const val TAG = "MusicRepository"
        private const val SCAN_PARALLELISM = 64
        private const val CACHE_MAGIC = 0x4D555343
        private const val MAX_STRING_BYTES = 1024 * 1024
        private const val MAX_COMPRESSED_BYTES = 4 * 1024 * 1024
        private const val MAX_DECOMPRESSED_BYTES = 8 * 1024 * 1024
        private const val CACHE_VERSION = 3
        private const val CACHE_FILE_NAME = ".music_scan_cache"
        private val COPY_SUFFIX_REGEX = Regex(""" \(\d+\)(\.[^.]+)?$""")

        fun albumKey(album: String): Long {
            return album.trim().lowercase().hashCode().toLong() and 0xFFFFFFFFL
        }

        fun dedupeSongs(songs: List<Song>): List<Song> {
            if (songs.size < 2) return songs
            val groups = LinkedHashMap<String, MutableList<Song>>()
            for (song in songs) {
                val key = if (song.size > 0L && song.duration > 0L) {
                    buildString {
                        append(song.title.trim().lowercase())
                        append('\u0000')
                        append(song.artist.trim().lowercase())
                        append('\u0000')
                        append(song.album.trim().lowercase())
                        append('\u0000')
                        append(song.duration)
                        append('\u0000')
                        append(song.size)
                    }
                } else {
                    '\u0001' + song.data
                }
                groups.getOrPut(key) { mutableListOf() }.add(song)
            }
            if (groups.size == songs.size) return songs
            val result = ArrayList<Song>(groups.size)
            for (group in groups.values) {
                if (group.size == 1) {
                    result.add(group[0])
                } else {
                    result.add(
                        group.minWith(
                            compareBy(
                                { song -> if (COPY_SUFFIX_REGEX.containsMatchIn(song.data.substringAfterLast('/'))) 1 else 0 },
                                { song -> song.dateAdded }
                            )
                        )
                    )
                }
            }
            return result
        }
    }
}
