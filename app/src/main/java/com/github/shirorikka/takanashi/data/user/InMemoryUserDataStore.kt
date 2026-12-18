package com.github.shirorikka.takanashi.data.user

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [UserDataStore] 的纯内存实现：JVM 单元测试用，不落盘。
 * 构造时可预置 [initial]，模拟已有用户数据；非法字段值与持久化实现一样回退默认。
 */
class InMemoryUserDataStore(
    initial: UserData = UserData(),
) : UserDataStore {

    private val mutex = Mutex()
    private var data: UserData = initial.sanitized()

    override suspend fun read(): UserData = mutex.withLock { data }

    override suspend fun update(transform: (UserData) -> UserData): UserData =
        mutex.withLock {
            transform(data).sanitized().also { data = it }
        }
}
