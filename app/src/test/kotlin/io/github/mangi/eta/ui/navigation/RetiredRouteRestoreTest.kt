package io.github.mangi.eta.ui.navigation

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import top.yukonga.miuix.kmp.nav.core.navBackStackOf

class RetiredRouteRestoreTest {
    @Test
    fun removesOnlyRetiredEntryFromAnInstalledVersionsSavedStack() {
        val encoded = """
            [
              {"type":"io.github.mangi.eta.ui.navigation.AppRoute.Home"},
              {"type":"io.github.mangi.eta.ui.navigation.AppRoute.Settings"},
              {"type":"io.github.mangi.eta.ui.navigation.AppRoute.PrivacyMasking"},
              {"type":"io.github.mangi.eta.ui.navigation.AppRoute.Permissions"}
            ]
        """.trimIndent()
        val restored = Json { ignoreUnknownKeys = true }.decodeFromString<List<AppRoute>>(encoded)
        val navigator = AgentNavigator(navBackStackOf(*restored.toTypedArray()))

        navigator.removeRetiredRoutes()

        assertEquals(listOf(AppRoute.Home, AppRoute.Settings, AppRoute.Permissions), navigator.backStack.toList())
        navigator.pop()
        assertEquals(AppRoute.Settings, navigator.current())
    }
}
