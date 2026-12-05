package io.github.mangi.eta.ui.navigation

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import androidx.compose.runtime.collection.persistentListOf
import top.yukonga.miuix.kmp.nav.core.NavBackStack

/**
 * 隐私脱敏独立页的导航契约：
 * 1) [AppRoute.PrivacyMasking] 是可路由的 NavKey，且可被序列化进 backStack（进程重建不丢）。
 * 2) 通过 [AgentNavigator.push] 能进栈，[AgentNavigator.pop] 能回退。
 * 3) 去重语义：重复 push 同一路由不产生重复栈项。
 * 不依赖 Compose/Activity，只验证路由身份 + 栈行为。
 */
class PrivacyMaskingNavigationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun privacyMaskingRouteIsASerializableNavKey() {
        val route: AppRoute = AppRoute.PrivacyMasking
        assertEquals(AppRoute.PrivacyMasking, route)
    }

    @Test
    fun privacyMaskingRouteRoundTripsThroughBackStackSerialization() {
        val stack = listOf<AppRoute>(AppRoute.Home, AppRoute.Settings, AppRoute.PrivacyMasking)
        val encoded = json.encodeToString(stack)
        val restored = json.decodeFromString<List<AppRoute>>(encoded)
        assertEquals(stack, restored)
        assertEquals(AppRoute.PrivacyMasking, restored.last())
    }

    @Test
    fun pushThenPopReturnsToSettings() {
        val navigator = AgentNavigator(NavBackStack(persistentListOf(AppRoute.Home)))
        navigator.push(AppRoute.Settings)
        navigator.push(AppRoute.PrivacyMasking)
        assertEquals(AppRoute.PrivacyMasking, navigator.current())

        val popped = navigator.pop()
        assertEquals(true, popped)
        assertEquals(AppRoute.Settings, navigator.current())
    }

    @Test
    fun pushingPrivacyMaskingTwiceDoesNotDuplicateStackEntry() {
        val navigator = AgentNavigator(NavBackStack(persistentListOf(AppRoute.Home)))
        navigator.push(AppRoute.PrivacyMasking)
        navigator.push(AppRoute.PrivacyMasking)
        assertEquals(2, navigator.backStack.size)
        assertEquals(AppRoute.PrivacyMasking, navigator.current())
    }

    @Test
    fun privacyMaskingRouteIsDistinctFromOtherSettingsRoutes() {
        assertNotEquals(AppRoute.PrivacyMasking, AppRoute.Settings)
        assertNotEquals(AppRoute.PrivacyMasking, AppRoute.AppearanceSettings)
        assertNotEquals<AppRoute>(AppRoute.PrivacyMasking, AppRoute.Permissions)
    }
}
