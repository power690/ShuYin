package com.xiaowei.player.data.db

data class UserProfileEntity(
    val id: Int = 0,
    val name: String,
    val avatarUri: String? = null,
    val profileCompletedAt: Long? = null,
    val loginStreak: Int = 0,
    val lastLoginDay: Long? = null,
    val songCount: Int = 0
)
