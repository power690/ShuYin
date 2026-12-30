package com.xiaowei.player.data.db

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.xiaowei.player.data.WebDavMusicSource
import com.xiaowei.player.data.xi.XiStore
import com.xiaowei.player.data.xi.encode
import com.xiaowei.player.data.xi.encodePrefs
import com.xiaowei.player.data.xi.legacyPrefsDirs
import com.xiaowei.player.data.xi.parsePrefsXml
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors

class AppDatabase private constructor(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor()
    private val ioLock = Any()
    private var pendingSave = false

    private val favoriteDao = FavoriteDao(this)
    private val playbackStateDao = PlaybackStateDao(this)
    private val userProfileDao = UserProfileDao(this)
    private val searchHistoryDao = SearchHistoryDao(this)
    private val desktopLyricSettingsDao = DesktopLyricSettingsDao(this)
    private val webDavAccountDao = WebDavAccountDao(this)

    fun favoriteDao(): FavoriteDao = favoriteDao

    fun playbackStateDao(): PlaybackStateDao = playbackStateDao

    fun userProfileDao(): UserProfileDao = userProfileDao

    fun searchHistoryDao(): SearchHistoryDao = searchHistoryDao

    fun desktopLyricSettingsDao(): DesktopLyricSettingsDao = desktopLyricSettingsDao

    fun webDavAccountDao(): WebDavAccountDao = webDavAccountDao

    internal fun read(table: Int, key: String): ByteArray? = synchronized(ioLock) {
        XiStore.get(table, key)
    }

    internal fun <T> list(table: Int, decode: (ByteArray) -> T): List<T> = synchronized(ioLock) {
        XiStore.keys(table).mapNotNull { key -> XiStore.get(table, key)?.let(decode) }
    }

    internal fun count(table: Int): Int = synchronized(ioLock) {
        XiStore.nativeCount(table)
    }

    internal fun write(table: Int, key: String, value: ByteArray) {
        synchronized(ioLock) {
            XiStore.put(table, key, value)
            pendingSave = true
        }
        scheduleSave()
    }

    internal fun delete(table: Int, key: String) {
        synchronized(ioLock) {
            XiStore.remove(table, key)
            pendingSave = true
        }
        scheduleSave()
    }

    internal fun clear(table: Int) {
        synchronized(ioLock) {
            XiStore.nativeClear(table)
            pendingSave = true
        }
        scheduleSave()
    }

    internal fun openStream(table: Int, key: String): InputStream? = XiStore.openStream(table, key)

    internal fun openCacheStream(key: String): InputStream? =
        openStream(XiStore.TABLE_SONG_CACHE, key)

    internal fun writeCache(key: String, value: ByteArray) {
        write(XiStore.TABLE_SONG_CACHE, key, value)
    }

    internal fun flushSync(): Boolean = drainSaves()

    private fun scheduleSave() {
        executor.execute { drainSaves() }
    }

    private fun drainSaves(): Boolean {
        var ok = true
        while (true) {
            synchronized(ioLock) {
                if (!pendingSave) {
                    return ok
                }
                pendingSave = false
            }
            synchronized(ioLock) {
                if (XiStore.nativeSave() != 0) {
                    ok = false
                }
            }
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private const val FILE_NAME = "shuyin.xi"
        private const val LEGACY_DB_NAME = "shuyin.db"

        fun get(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun build(context: Context): AppDatabase {
            val db = AppDatabase(context)
            val file = File(context.getDatabasePath(FILE_NAME).parentFile, FILE_NAME)
            val status = XiStore.nativeOpen(file.absolutePath)
            if (status < 0) {
                file.renameTo(File(file.parentFile, "$FILE_NAME.corrupt"))
                XiStore.nativeOpen(file.absolutePath)
            }
            migrate(context, db)
            return db
        }

        private fun migrate(context: Context, db: AppDatabase) {
            File(context.filesDir, "xi_migrate_report.txt").delete()
            migrateLegacyPrefs(context, db)
            val legacyDb = context.getDatabasePath(LEGACY_DB_NAME)
            if (legacyDb.isFile) {
                migrateLegacyDatabase(context, legacyDb, db)
                if (db.flushSync()) {
                    deleteLegacyDatabase(legacyDb)
                }
            }
            if (db.read(XiStore.TABLE_META, "migrated") != null) {
                return
            }
            val caches = migrateLegacyCaches(context, db)
            db.write(XiStore.TABLE_META, "migrated", byteArrayOf(1))
            if (db.flushSync()) {
                for (file in caches) {
                    file.delete()
                }
            }
        }

        private fun deleteLegacyDatabase(file: File) {
            val dir = file.parentFile
            val name = file.name
            file.delete()
            File(dir, "$name-wal").delete()
            File(dir, "$name-shm").delete()
            File(dir, "$name-journal").delete()
        }

        private fun migrateLegacyPrefs(context: Context, db: AppDatabase) {
            val dirs = legacyPrefsDirs(context)
            val files = ArrayList<File>()
            val seen = HashSet<String>()
            for (dir in dirs) {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".xml") && seen.add(f.name)) {
                        files.add(f)
                    }
                }
            }
            val migrated = ArrayList<File>()
            for (file in files) {
                val name = file.name.removeSuffix(".xml")
                try {
                    val map = parsePrefsXml(file)
                    if (map.isNotEmpty()) {
                        db.write(XiStore.TABLE_PREFS, name, encodePrefs(map))
                        migrated.add(file)
                    }
                } catch (_: Exception) {
                }
            }
            db.write(XiStore.TABLE_META, "migrated_prefs", byteArrayOf(1))
            if (db.flushSync()) {
                for (file in migrated) {
                    file.delete()
                }
            }
        }

        private fun migrateLegacyCaches(context: Context, db: AppDatabase): List<File> {
            val dir = context.filesDir ?: return emptyList()
            val files = dir.listFiles() ?: return emptyList()
            val migrated = ArrayList<File>()
            for (f in files) {
                val name = f.name
                if (!f.isFile || !name.startsWith(WebDavMusicSource.CACHE_PREFIX)) {
                    continue
                }
                val key = name.removePrefix(WebDavMusicSource.CACHE_PREFIX)
                if (key.isEmpty() || f.length() == 0L) {
                    f.delete()
                    continue
                }
                db.write(XiStore.TABLE_SONG_CACHE, key, f.readBytes())
                migrated.add(f)
            }
            return migrated
        }

        private fun migrateLegacyDatabase(context: Context, file: File, db: AppDatabase) {
            try {
                SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { sq ->
                    sq.rawQuery("SELECT songId, addedAt FROM favorites", null).use { c ->
                        while (c.moveToNext()) {
                            val entity = FavoriteEntity(
                                songId = c.long("songId", 0L),
                                addedAt = c.long("addedAt", System.currentTimeMillis())
                            )
                            db.write(XiStore.TABLE_FAVORITES, entity.songId.toString(), entity.encode())
                        }
                    }
                    sq.rawQuery("SELECT * FROM playback_state WHERE id = 0", null).use { c ->
                        if (c.moveToNext()) {
                            val entity = PlaybackStateEntity(
                                songIdsJson = c.string("songIdsJson") ?: "[]",
                                currentIndex = c.int("currentIndex", 0),
                                positionMs = c.long("positionMs", 0L),
                                playModeName = c.string("playModeName") ?: ""
                            )
                            db.write(XiStore.TABLE_PLAYBACK_STATE, "0", entity.encode())
                        }
                    }
                    sq.rawQuery("SELECT * FROM user_profile WHERE id = 0", null).use { c ->
                        if (c.moveToNext()) {
                            val entity = UserProfileEntity(
                                name = c.string("name") ?: "",
                                avatarUri = c.string("avatarUri"),
                                profileCompletedAt = c.longOrNull("profileCompletedAt"),
                                loginStreak = c.int("loginStreak", 0),
                                lastLoginDay = c.longOrNull("lastLoginDay"),
                                songCount = c.int("songCount", 0)
                            )
                            db.write(XiStore.TABLE_USER_PROFILE, "0", entity.encode())
                        }
                    }
                    sq.rawQuery("SELECT keyword, addedAt FROM search_history", null).use { c ->
                        while (c.moveToNext()) {
                            val entity = SearchHistoryEntity(
                                keyword = c.string("keyword") ?: "",
                                addedAt = c.long("addedAt", System.currentTimeMillis())
                            )
                            db.write(XiStore.TABLE_SEARCH_HISTORY, entity.keyword, entity.encode())
                        }
                    }
                    sq.rawQuery("SELECT * FROM desktop_lyric_settings WHERE id = 0", null).use { c ->
                        if (c.moveToNext()) {
                            val entity = DesktopLyricSettingsEntity(
                                fontSize = c.float("fontSize", 20f),
                                textColor = c.int("textColor", 0xFFFFFFFF.toInt()),
                                positionX = c.int("positionX", 0),
                                positionY = c.int("positionY", 200),
                                enabled = c.int("enabled", 0) != 0
                            )
                            db.write(XiStore.TABLE_DESKTOP_LYRIC, "0", entity.encode())
                        }
                    }
                    sq.rawQuery("SELECT * FROM webdav_account", null).use { c ->
                        while (c.moveToNext()) {
                            val entity = WebDavAccountEntity(
                                id = c.string("id") ?: "",
                                name = c.string("name") ?: "",
                                url = c.string("url") ?: "",
                                username = c.string("username") ?: "",
                                password = c.string("password") ?: "",
                                path = c.string("path") ?: "",
                                isActive = c.int("isActive", 0) != 0,
                                sortOrder = c.int("sortOrder", 0)
                            )
                            db.write(XiStore.TABLE_WEBDAV_ACCOUNT, entity.id, entity.encode())
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        private fun Cursor.string(column: String): String? {
            val idx = getColumnIndex(column)
            return if (idx < 0 || isNull(idx)) null else getString(idx)
        }

        private fun Cursor.long(column: String, default: Long): Long {
            val idx = getColumnIndex(column)
            return if (idx < 0 || isNull(idx)) default else getLong(idx)
        }

        private fun Cursor.longOrNull(column: String): Long? {
            val idx = getColumnIndex(column)
            return if (idx < 0 || isNull(idx)) null else getLong(idx)
        }

        private fun Cursor.int(column: String, default: Int): Int {
            val idx = getColumnIndex(column)
            return if (idx < 0 || isNull(idx)) default else getInt(idx)
        }

        private fun Cursor.float(column: String, default: Float): Float {
            val idx = getColumnIndex(column)
            return if (idx < 0 || isNull(idx)) default else getFloat(idx)
        }
    }
}
