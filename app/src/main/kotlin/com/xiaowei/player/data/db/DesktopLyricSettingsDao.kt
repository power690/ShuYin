package com.xiaowei.player.data.db

import com.xiaowei.player.data.xi.XiStore
import com.xiaowei.player.data.xi.decodeDesktopLyricSettings
import com.xiaowei.player.data.xi.encode

class DesktopLyricSettingsDao(private val db: AppDatabase) {

    suspend fun get(): DesktopLyricSettingsEntity? = getSync()

    fun getSync(): DesktopLyricSettingsEntity? =
        db.read(XiStore.TABLE_DESKTOP_LYRIC, "0")?.let(::decodeDesktopLyricSettings)

    suspend fun upsert(entity: DesktopLyricSettingsEntity) = upsertSync(entity)

    fun upsertSync(entity: DesktopLyricSettingsEntity) {
        db.write(XiStore.TABLE_DESKTOP_LYRIC, "0", entity.encode())
    }
}
