package com.github.shirorikka.freetv.data.user

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [UserDataStore] 的纯内存实现：JVM 单元测试用，不落盘。
 * 构造时可预置 [initial]，模拟已有用户数据。
 */
class InMemoryUserDataStore(
    initial: UserData = UserData(),
) : UserDataStore {

    private val mutex = Mutex()
    private var data: UserData = initial

    override suspend fun read(): UserData = mutex.withLock { data }

    override suspend fun update(transform: (UserData) -> UserData): UserData =
        mutex.withLock {
            transform(data).also { data = it }
        }
}
