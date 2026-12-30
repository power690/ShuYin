package com.xiaowei.player.data.db

import com.xiaowei.player.data.xi.XiStore
import com.xiaowei.player.data.xi.decodePlaybackState
import com.xiaowei.player.data.xi.encode

class PlaybackStateDao(private val db: AppDatabase) {

    suspend fun get(): PlaybackStateEntity? = getSync()

    fun getSync(): PlaybackStateEntity? =
        db.read(XiStore.TABLE_PLAYBACK_STATE, "0")?.let(::decodePlaybackState)

    suspend fun upsert(entity: PlaybackStateEntity) = upsertSync(entity)

    fun upsertSync(entity: PlaybackStateEntity) {
        db.write(XiStore.TABLE_PLAYBACK_STATE, "0", entity.encode())
    }

    suspend fun clear() = clearSync()

    fun clearSync() {
        db.clear(XiStore.TABLE_PLAYBACK_STATE)
    }
}
