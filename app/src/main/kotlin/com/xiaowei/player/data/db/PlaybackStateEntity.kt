package com.xiaowei.player.data.db

data class PlaybackStateEntity(
    val id: Int = 0,  

    val songIdsJson: String,
    val currentIndex: Int,
    val positionMs: Long,
    val playModeName: String
)
