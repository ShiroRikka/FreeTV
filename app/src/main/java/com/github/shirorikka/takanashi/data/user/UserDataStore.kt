package com.github.shirorikka.takanashi.data.user

/**
 * 本地用户数据的持久化边界。
 *
 * 生产实现为 [SharedPrefsUserDataStore]（SharedPreferences + JSON，读写切到 IO 线程），
 * 测试实现为 [InMemoryUserDataStore]。数据缺失或损坏时宽容回退默认值，不抛异常。
 * 写操作通过 [update] 基于存储中的最新快照读-改-写，避免不同功能用各自旧快照互相覆盖。
 */
interface UserDataStore {

    /** 读取当前用户数据快照；无数据或数据损坏时返回默认 [UserData]。 */
    suspend fun read(): UserData

    /**
     * 读取最新快照、应用 [transform] 并写回，返回写回后的快照。
     * 并发调用按调用顺序串行执行。
     */
    suspend fun update(transform: (UserData) -> UserData): UserData
}
