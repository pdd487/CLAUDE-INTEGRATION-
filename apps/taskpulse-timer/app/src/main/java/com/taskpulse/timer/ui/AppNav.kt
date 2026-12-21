package com.taskpulse.timer.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.taskpulse.timer.ui.automation.RuleEditScreen
import com.taskpulse.timer.ui.automation.RulesScreen
import com.taskpulse.timer.ui.feedback.FeedbackScreen
import com.taskpulse.timer.ui.log.ActivityLogScreen
import com.taskpulse.timer.ui.settings.PermissionsScreen
import com.taskpulse.timer.ui.settings.SettingsScreen
import com.taskpulse.timer.ui.settings.TemplateEditorScreen
import com.taskpulse.timer.ui.timers.TimerDetailScreen
import com.taskpulse.timer.ui.timers.TimerEditScreen
import com.taskpulse.timer.ui.timers.TimerListScreen

object Routes {
    const val TIMERS = "timers"
    const val RULES = "rules"
    const val FEEDBACK = "feedback"
    const val SETTINGS = "settings"
    const val PERMISSIONS = "permissions?onboarding={onboarding}"
    const val TEMPLATE = "template"
    const val LOG = "log"
    const val DETAIL = "timer/{id}"
    const val EDIT = "edit/{id}"
    const val RULE_EDIT = "rule/{id}"

    fun detail(id: Long) = "timer/$id"
    fun edit(id: Long) = "edit/$id"
    fun rule(id: Long) = "rule/$id"
    fun permissions(onboarding: Boolean) = "permissions?onboarding=$onboarding"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.TIMERS, "Timers", Icons.Filled.Timer),
    Tab(Routes.RULES, "If / Then", Icons.Filled.Bolt),
    Tab(Routes.FEEDBACK, "Updates", Icons.Filled.Lightbulb),
    Tab(Routes.SETTINGS, "Settings", Icons.Filled.Settings),
)

@Composable
fun TaskPulseNavHost(startOnboarding: Boolean, navRequest: NavRequest?, onNavHandled: () -> Unit) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val startRoute = androidx.compose.runtime.remember { if (startOnboarding) Routes.PERMISSIONS else Routes.TIMERS }

    LaunchedEffect(navRequest) {
        when (navRequest) {
            is NavRequest.Timer -> nav.navigate(Routes.detail(navRequest.id)) { launchSingleTop = true }
            NavRequest.NewTimer -> nav.navigate(Routes.edit(0)) { launchSingleTop = true }
            null -> Unit
        }
        if (navRequest != null) onNavHandled()
    }

    Scaffold(
        bottomBar = {
            if (tabs.any { it.route == currentRoute }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { nav.switchTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = startRoute,
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding())
        ) {
            composable(Routes.TIMERS) {
                TimerListScreen(
                    onOpen = { nav.navigate(Routes.detail(it)) },
                    onCreate = { nav.navigate(Routes.edit(0)) },
                    onLog = { nav.navigate(Routes.LOG) },
                )
            }
            composable(Routes.DETAIL, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                val id = entry.arguments?.getLong("id") ?: 0L
                TimerDetailScreen(
                    timerId = id,
                    onBack = { nav.popBackStack() },
                    onEdit = { nav.navigate(Routes.edit(id)) },
                )
            }
            composable(Routes.EDIT, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                val id = entry.arguments?.getLong("id") ?: 0L
                TimerEditScreen(
                    timerId = id,
                    onDone = { savedId ->
                        nav.popBackStack()
                        if (id == 0L && savedId > 0) nav.navigate(Routes.detail(savedId))
                    },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.RULES) {
                RulesScreen(onEdit = { nav.navigate(Routes.rule(it)) })
            }
            composable(Routes.RULE_EDIT, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                RuleEditScreen(ruleId = entry.arguments?.getLong("id") ?: 0L, onDone = { nav.popBackStack() })
            }
            composable(Routes.FEEDBACK) { FeedbackScreen() }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onPermissions = { nav.navigate(Routes.permissions(false)) },
                    onTemplate = { nav.navigate(Routes.TEMPLATE) },
                    onLog = { nav.navigate(Routes.LOG) },
                )
            }
            composable(
                Routes.PERMISSIONS,
                arguments = listOf(navArgument("onboarding") { type = NavType.BoolType; defaultValue = false })
            ) { entry ->
                val onboarding = entry.arguments?.getBoolean("onboarding") ?: false
                PermissionsScreen(
                    onboarding = onboarding || (startRoute == Routes.PERMISSIONS && nav.previousBackStackEntry == null),
                    onDone = {
                        if (nav.previousBackStackEntry == null) {
                            nav.navigate(Routes.TIMERS) { popUpTo(Routes.PERMISSIONS) { inclusive = true } }
                        } else nav.popBackStack()
                    }
                )
            }
            composable(Routes.TEMPLATE) { TemplateEditorScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.LOG) { ActivityLogScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
