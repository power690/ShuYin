package com.xiaowei.player.data.db

data class FavoriteEntity(
    val songId: Long,

    val addedAt: Long = System.currentTimeMillis()
)
