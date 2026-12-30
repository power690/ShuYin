package com.xiaowei.player.data.db

import com.xiaowei.player.data.xi.XiStore
import com.xiaowei.player.data.xi.decodeFavorite
import com.xiaowei.player.data.xi.encode

class FavoriteDao(private val db: AppDatabase) {

    suspend fun getAllSongIds(): List<Long> = getAllSongIdsSync()

    fun getAllSongIdsSync(): List<Long> =
        db.list(XiStore.TABLE_FAVORITES) { decodeFavorite(it).songId }

    suspend fun isFavorite(songId: Long): Boolean = isFavoriteSync(songId)

    fun isFavoriteSync(songId: Long): Boolean =
        db.read(XiStore.TABLE_FAVORITES, songId.toString()) != null

    suspend fun insert(entity: FavoriteEntity) = insertSync(entity)

    fun insertSync(entity: FavoriteEntity) {
        db.write(XiStore.TABLE_FAVORITES, entity.songId.toString(), entity.encode())
    }

    suspend fun delete(songId: Long) = deleteSync(songId)

    fun deleteSync(songId: Long) {
        db.delete(XiStore.TABLE_FAVORITES, songId.toString())
    }

    suspend fun clear() = clearSync()

    fun clearSync() {
        db.clear(XiStore.TABLE_FAVORITES)
    }
}
