package com.xiaowei.player.data.xi

import com.xiaowei.player.data.db.DesktopLyricSettingsEntity
import com.xiaowei.player.data.db.FavoriteEntity
import com.xiaowei.player.data.db.PlaybackStateEntity
import com.xiaowei.player.data.db.SearchHistoryEntity
import com.xiaowei.player.data.db.UserProfileEntity
import com.xiaowei.player.data.db.WebDavAccountEntity
import java.io.ByteArrayOutputStream

internal class XiWriter {
    private val out = ByteArrayOutputStream(64)
    private val scratch = ByteArray(8)

    fun int(value: Int): XiWriter {
        scratch[0] = value.toByte()
        scratch[1] = (value shr 8).toByte()
        scratch[2] = (value shr 16).toByte()
        scratch[3] = (value shr 24).toByte()
        out.write(scratch, 0, 4)
        return this
    }

    fun long(value: Long): XiWriter {
        for (i in 0 until 8) {
            scratch[i] = (value shr (8 * i)).toByte()
        }
        out.write(scratch, 0, 8)
        return this
    }

    fun float(value: Float) = int(value.toRawBits())

    fun bool(value: Boolean) = int(if (value) 1 else 0)

    fun string(value: String?): XiWriter {
        if (value == null) {
            return int(-1)
        }
        val bytes = value.toByteArray(Charsets.UTF_8)
        int(bytes.size)
        out.write(bytes, 0, bytes.size)
        return this
    }

    fun bytes(): ByteArray = out.toByteArray()
}

internal class XiReader(private val data: ByteArray) {
    private var pos = 0

    fun int(): Int {
        val v = (data[pos].toInt() and 0xff) or
            ((data[pos + 1].toInt() and 0xff) shl 8) or
            ((data[pos + 2].toInt() and 0xff) shl 16) or
            ((data[pos + 3].toInt() and 0xff) shl 24)
        pos += 4
        return v
    }

    fun long(): Long {
        var v = 0L
        for (i in 7 downTo 0) {
            v = (v shl 8) or (data[pos + i].toLong() and 0xff)
        }
        pos += 8
        return v
    }

    fun float(): Float = Float.fromBits(int())

    fun bool(): Boolean = int() != 0

    fun string(): String? {
        val len = int()
        if (len < 0) {
            return null
        }
        val s = String(data, pos, len, Charsets.UTF_8)
        pos += len
        return s
    }
}

internal fun FavoriteEntity.encode(): ByteArray = XiWriter().long(songId).long(addedAt).bytes()

internal fun decodeFavorite(data: ByteArray): FavoriteEntity {
    val r = XiReader(data)
    return FavoriteEntity(songId = r.long(), addedAt = r.long())
}

internal fun PlaybackStateEntity.encode(): ByteArray =
    XiWriter().string(songIdsJson).int(currentIndex).long(positionMs).string(playModeName).bytes()

internal fun decodePlaybackState(data: ByteArray): PlaybackStateEntity {
    val r = XiReader(data)
    return PlaybackStateEntity(
        songIdsJson = r.string() ?: "[]",
        currentIndex = r.int(),
        positionMs = r.long(),
        playModeName = r.string() ?: ""
    )
}

internal fun UserProfileEntity.encode(): ByteArray = XiWriter()
    .string(name)
    .string(avatarUri)
    .string(if (profileCompletedAt == null) null else profileCompletedAt.toString())
    .int(loginStreak)
    .string(if (lastLoginDay == null) null else lastLoginDay.toString())
    .int(songCount)
    .bytes()

internal fun decodeUserProfile(data: ByteArray): UserProfileEntity {
    val r = XiReader(data)
    return UserProfileEntity(
        name = r.string() ?: "",
        avatarUri = r.string(),
        profileCompletedAt = r.string()?.toLongOrNull(),
        loginStreak = r.int(),
        lastLoginDay = r.string()?.toLongOrNull(),
        songCount = r.int()
    )
}

internal fun SearchHistoryEntity.encode(): ByteArray =
    XiWriter().string(keyword).long(addedAt).bytes()

internal fun decodeSearchHistory(data: ByteArray): SearchHistoryEntity {
    val r = XiReader(data)
    return SearchHistoryEntity(keyword = r.string() ?: "", addedAt = r.long())
}

internal fun DesktopLyricSettingsEntity.encode(): ByteArray = XiWriter()
    .int(fontSize.toRawBits())
    .int(textColor)
    .int(positionX)
    .int(positionY)
    .bool(enabled)
    .bytes()

internal fun decodeDesktopLyricSettings(data: ByteArray): DesktopLyricSettingsEntity {
    val r = XiReader(data)
    return DesktopLyricSettingsEntity(
        fontSize = r.float(),
        textColor = r.int(),
        positionX = r.int(),
        positionY = r.int(),
        enabled = r.bool()
    )
}

internal fun WebDavAccountEntity.encode(): ByteArray = XiWriter()
    .string(id)
    .string(name)
    .string(url)
    .string(username)
    .string(password)
    .string(path)
    .bool(isActive)
    .int(sortOrder)
    .bytes()

internal fun decodeWebDavAccount(data: ByteArray): WebDavAccountEntity {
    val r = XiReader(data)
    return WebDavAccountEntity(
        id = r.string() ?: "",
        name = r.string() ?: "",
        url = r.string() ?: "",
        username = r.string() ?: "",
        password = r.string() ?: "",
        path = r.string() ?: "",
        isActive = r.bool(),
        sortOrder = r.int()
    )
}
