package com.github.shirorikka.takanashi.data.user

import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * [UserDataStore] 的生产实现：SharedPreferences 里保存一份 JSON 文档。
 *
 * - 读写都切到 [ioDispatcher]（默认 IO 线程），不阻塞主线程；
 * - 读-改-写由 [Mutex] 串行化，不同功能并发更新不会互相覆盖；
 * - 数据缺失、JSON 损坏或字段非法（如未知主题枚举值）时宽容回退默认值，不抛异常；
 *   损坏后下一次 [update] 会写回合法 JSON 覆盖坏数据。
 */
class SharedPrefsUserDataStore(
    private val prefs: SharedPreferences,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : UserDataStore {

    private val mutex = Mutex()
    private val json = Json {
        // 未来版本新增的字段：旧版本读取时忽略，不当作损坏
        ignoreUnknownKeys = true
        // 未知枚举值或 null 回退到字段默认值（UserData 每个字段都必须有默认值）
        coerceInputValues = true
        encodeDefaults = true
    }

    override suspend fun read(): UserData = withContext(ioDispatcher) {
        decode(prefs.getString(KEY_USER_DATA, null))
    }

    override suspend fun update(transform: (UserData) -> UserData): UserData = mutex.withLock {
        withContext(ioDispatcher) {
            val current = decode(prefs.getString(KEY_USER_DATA, null))
            val updated = transform(current).sanitized()
            val encoded = json.encodeToString(UserData.serializer(), updated)
            prefs.edit().putString(KEY_USER_DATA, encoded).commit()
            updated
        }
    }

    private fun decode(raw: String?): UserData {
        if (raw.isNullOrBlank()) return UserData()
        return try {
            json.decodeFromString(UserData.serializer(), raw).sanitized()
        } catch (cause: Exception) {
            // 损坏的数据宽容回退默认；下一次 update 会用合法 JSON 覆盖
            UserData()
        }
    }

    companion object {
        /** SharedPreferences 中保存用户数据 JSON 的键；改名会丢失已保存的用户偏好。 */
        const val KEY_USER_DATA = "user_data_json"
    }
}
