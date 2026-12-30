package com.xiaowei.player.data.xi

import java.io.InputStream

object XiStore {
    const val TABLE_META = 0
    const val TABLE_FAVORITES = 1
    const val TABLE_PLAYBACK_STATE = 2
    const val TABLE_USER_PROFILE = 3
    const val TABLE_SEARCH_HISTORY = 4
    const val TABLE_DESKTOP_LYRIC = 5
    const val TABLE_WEBDAV_ACCOUNT = 6
    const val TABLE_SONG_CACHE = 7
    const val TABLE_PREFS = 8

    init {
        System.loadLibrary("xistore")
    }

    external fun nativeOpen(path: String): Int
    external fun nativeGet(table: Int, key: ByteArray): ByteArray?
    external fun nativeKeys(table: Int): Array<ByteArray>
    external fun nativeCount(table: Int): Int
    external fun nativePut(table: Int, key: ByteArray, value: ByteArray?)
    external fun nativeRemove(table: Int, key: ByteArray)
    external fun nativeClear(table: Int)
    external fun nativeStreamOpen(table: Int, key: ByteArray): Long
    external fun nativeStreamRead(stream: Long, buf: ByteArray, off: Int, len: Int): Int
    external fun nativeStreamClose(stream: Long)
    external fun nativeSave(): Int
    external fun nativeClose()

    fun get(table: Int, key: String): ByteArray? = nativeGet(table, key.toByteArray(Charsets.UTF_8))

    fun keys(table: Int): List<String> =
        nativeKeys(table).map { it.toString(Charsets.UTF_8) }

    fun put(table: Int, key: String, value: ByteArray) {
        nativePut(table, key.toByteArray(Charsets.UTF_8), value)
    }

    fun remove(table: Int, key: String) {
        nativeRemove(table, key.toByteArray(Charsets.UTF_8))
    }

    fun openStream(table: Int, key: String): InputStream? {
        val handle = nativeStreamOpen(table, key.toByteArray(Charsets.UTF_8))
        return if (handle == 0L) null else XiInputStream(handle)
    }
}

internal class XiInputStream(private var handle: Long) : InputStream() {

    override fun read(): Int {
        val one = ByteArray(1)
        val n = read(one, 0, 1)
        return if (n <= 0) -1 else one[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (handle == 0L) {
            return -1
        }
        if (len == 0) {
            return 0
        }
        val n = XiStore.nativeStreamRead(handle, b, off, len)
        if (n <= 0) {
            close()
            return -1
        }
        return n
    }

    override fun close() {
        if (handle != 0L) {
            XiStore.nativeStreamClose(handle)
            handle = 0L
        }
    }
}
