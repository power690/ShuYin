package com.xiaowei.player.data

import java.util.Calendar
import java.util.Locale

object InternationalNewYearSplash {

    private val DURATION_DAYS = 3

    private val REGIONS = setOf("CN", "HK", "TW", "MO")

    fun isActive(
        locale: Locale,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (locale.language.equals("zh", ignoreCase = true)) {
            val region = locale.country
            if (region.isEmpty() || region in REGIONS) return false
        }

        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        if (now.get(Calendar.MONTH) != Calendar.JANUARY) return false

        val day = now.get(Calendar.DAY_OF_MONTH)
        return day in 1..DURATION_DAYS
    }
}
