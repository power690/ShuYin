package com.xiaowei.player.data.db

data class SearchHistoryEntity(
    val keyword: String,

    val addedAt: Long = System.currentTimeMillis()
)
