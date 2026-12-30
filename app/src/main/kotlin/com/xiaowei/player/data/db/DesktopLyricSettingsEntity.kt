package com.xiaowei.player.data.db

data class DesktopLyricSettingsEntity(
    val id: Int = 0,  
    val fontSize: Float = 20f,
    val textColor: Int = 0xFFFFFFFF.toInt(),  
    val positionX: Int = 0,
    val positionY: Int = 200,
    val enabled: Boolean = false
)
