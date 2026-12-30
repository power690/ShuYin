package com.xiaowei.player.data.db

import com.xiaowei.player.data.xi.XiStore
import com.xiaowei.player.data.xi.decodeSearchHistory
import com.xiaowei.player.data.xi.encode

class SearchHistoryDao(private val db: AppDatabase) {

    suspend fun getRecent(): List<String> = getRecentSync()

    fun getRecentSync(): List<String> =
        db.list(XiStore.TABLE_SEARCH_HISTORY) { decodeSearchHistory(it) }
            .sortedByDescending { it.addedAt }
            .take(10)
            .map { it.keyword }

    suspend fun insert(entity: SearchHistoryEntity) = insertSync(entity)

    fun insertSync(entity: SearchHistoryEntity) {
        db.write(XiStore.TABLE_SEARCH_HISTORY, entity.keyword, entity.encode())
    }

    suspend fun clear() = clearSync()

    fun clearSync() {
        db.clear(XiStore.TABLE_SEARCH_HISTORY)
    }
}
