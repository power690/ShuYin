package com.xiaowei.player.data.db

data class WebDavAccountEntity(
    val id: String,

    val name: String,

    val url: String,

    val username: String,

    val password: String,

    val path: String,

    val isActive: Boolean = false,

    val sortOrder: Int = 0
)
