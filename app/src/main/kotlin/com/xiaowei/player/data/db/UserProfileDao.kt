package com.xiaowei.player.data.db

import com.xiaowei.player.data.xi.XiStore
import com.xiaowei.player.data.xi.decodeUserProfile
import com.xiaowei.player.data.xi.encode

class UserProfileDao(private val db: AppDatabase) {

    suspend fun get(): UserProfileEntity? = getSync()

    fun getSync(): UserProfileEntity? =
        db.read(XiStore.TABLE_USER_PROFILE, "0")?.let(::decodeUserProfile)

    suspend fun upsert(entity: UserProfileEntity) = upsertSync(entity)

    fun upsertSync(entity: UserProfileEntity) {
        db.write(XiStore.TABLE_USER_PROFILE, "0", entity.encode())
    }

    suspend fun updateName(name: String) = updateNameSync(name)

    fun updateNameSync(name: String) = update { it.copy(name = name) }

    suspend fun updateAvatarUri(uri: String?) = updateAvatarUriSync(uri)

    fun updateAvatarUriSync(uri: String?) = update { it.copy(avatarUri = uri) }

    suspend fun updateProfileCompletedAt(ts: Long?) = updateProfileCompletedAtSync(ts)

    fun updateProfileCompletedAtSync(ts: Long?) = update { it.copy(profileCompletedAt = ts) }

    suspend fun updateLoginStreak(streak: Int) = updateLoginStreakSync(streak)

    fun updateLoginStreakSync(streak: Int) = update { it.copy(loginStreak = streak) }

    suspend fun updateLastLoginDay(day: Long?) = updateLastLoginDaySync(day)

    fun updateLastLoginDaySync(day: Long?) = update { it.copy(lastLoginDay = day) }

    suspend fun updateSongCount(count: Int) = updateSongCountSync(count)

    fun updateSongCountSync(count: Int) = update { it.copy(songCount = count) }

    private fun update(transform: (UserProfileEntity) -> UserProfileEntity) {
        val current = getSync() ?: return
        upsertSync(transform(current))
    }
}
