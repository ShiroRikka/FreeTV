package com.github.shirorikka.takanashi.data.user

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** [InMemoryUserDataStore] 满足 [UserDataStore] 契约，并支持测试预置初始数据。 */
class InMemoryUserDataStoreTest : UserDataStoreContractTest() {

    override fun openFreshStore(): UserDataStore = InMemoryUserDataStore()

    @Test
    fun seededInitialDataIsReturnedWithoutUpdate() = runTest {
        val store = InMemoryUserDataStore(UserData(themeMode = ThemeMode.Dark))

        assertEquals(ThemeMode.Dark, store.read().themeMode)
    }
}
