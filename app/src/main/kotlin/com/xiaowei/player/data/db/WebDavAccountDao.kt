package com.xiaowei.player.data.db

import com.xiaowei.player.data.xi.XiStore
import com.xiaowei.player.data.xi.decodeWebDavAccount
import com.xiaowei.player.data.xi.encode

class WebDavAccountDao(private val db: AppDatabase) {

    fun getAllSync(): List<WebDavAccountEntity> =
        db.list(XiStore.TABLE_WEBDAV_ACCOUNT) { decodeWebDavAccount(it) }
            .sortedBy { it.sortOrder }

    fun getActiveIdSync(): String? =
        getAllSync().firstOrNull { it.isActive }?.id

    fun countSync(): Int = db.count(XiStore.TABLE_WEBDAV_ACCOUNT)

    fun deleteAllSync() {
        db.clear(XiStore.TABLE_WEBDAV_ACCOUNT)
    }

    fun insertAllSync(accounts: List<WebDavAccountEntity>) {
        for (account in accounts) {
            db.write(XiStore.TABLE_WEBDAV_ACCOUNT, account.id, account.encode())
        }
    }

    fun setActiveSync(accountId: String?) {
        for (account in getAllSync()) {
            val updated = account.copy(isActive = account.id == accountId && accountId != null)
            db.write(XiStore.TABLE_WEBDAV_ACCOUNT, updated.id, updated.encode())
        }
    }

    fun replaceAllSync(accounts: List<WebDavAccountEntity>) {
        deleteAllSync()
        insertAllSync(accounts)
    }
}
