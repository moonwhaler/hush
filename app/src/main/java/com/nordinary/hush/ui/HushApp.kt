package com.nordinary.hush.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.nordinary.hush.R
import com.nordinary.hush.data.models.UserSoundDto
import com.nordinary.hush.repository.SettingsRepository.HomeTab
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.editor.EditorScreen
import com.nordinary.hush.ui.editor.importRoute
import com.nordinary.hush.ui.freesound.FreesoundScreen
import com.nordinary.hush.ui.home.HomeScreen
import com.nordinary.hush.ui.nav.EditorRoute
import com.nordinary.hush.ui.nav.FreesoundRoute
import com.nordinary.hush.ui.nav.HomeRoute
import com.nordinary.hush.ui.nav.LaunchRequest
import com.nordinary.hush.ui.nav.LicensesRoute
import com.nordinary.hush.ui.nav.PacksRoute
import com.nordinary.hush.ui.nav.RecorderRoute
import com.nordinary.hush.ui.nav.SettingsPageRoute
import com.nordinary.hush.ui.nav.SettingsRoute
import com.nordinary.hush.ui.packs.PacksScreen
import com.nordinary.hush.ui.recorder.RecorderScreen
import com.nordinary.hush.ui.settings.LicensesScreen
import com.nordinary.hush.ui.settings.SettingsPage
import com.nordinary.hush.ui.settings.SettingsPageScreen
import com.nordinary.hush.ui.settings.SettingsScreen
import com.nordinary.hush.ui.sounds.SoundActions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Composable
fun HushApp(initialTab: HomeTab, launchRequests: Flow<LaunchRequest>) {
  val navController = rememberNavController()
  val snackbarHostState = remember { SnackbarHostState() }
  val context = LocalContext.current
  val resources = LocalResources.current
  var tab by rememberSaveable { mutableStateOf(initialTab) }
  var focusedAlarmId by rememberSaveable { mutableStateOf<Int?>(null) }
  val scope = rememberCoroutineScope()
  val soundActions = remember(navController) {
    SoundActions(
      browsePacks = { navController.navigate(PacksRoute) { launchSingleTop = true } },
      searchFreesound = { navController.navigate(FreesoundRoute) { launchSingleTop = true } },
      record = { navController.navigate(RecorderRoute) { launchSingleTop = true } },
      import = { navController.navigate(importRoute(context, it)) },
      edit = { navController.navigate(it) },
      manage = { navController.navigate(SettingsPageRoute(SettingsPage.SOUNDS)) { launchSingleTop = true } },
    )
  }

  LaunchedEffect(launchRequests) {
    launchRequests.collect { request ->
      when (request) {
        is LaunchRequest.OpenTab -> {
          navController.popBackStack(HomeRoute, inclusive = false)
          tab = request.tab
          focusedAlarmId = request.alarmId
        }

        LaunchRequest.OpenSettings -> navController.navigate(SettingsRoute) { launchSingleTop = true }

        is LaunchRequest.OpenSettingsPage -> {
          navController.popBackStack(HomeRoute, inclusive = false)
          navController.navigate(SettingsRoute)
          navController.navigate(SettingsPageRoute(request.page))
        }

        is LaunchRequest.Message -> launch { snackbarHostState.showSnackbar(resources.getString(request.text)) }
      }
    }
  }

  CompositionLocalProvider(LocalSnackbarHostState provides snackbarHostState) {
    NavHost(
      navController = navController,
      startDestination = HomeRoute,
      enterTransition = { SlideOver.top(this, SlideDirection.Start) },
      exitTransition = { SlideOver.under(this, SlideDirection.Start) },
      popEnterTransition = { SlideOver.uncover(this) },
      popExitTransition = { SlideOver.away(this) },
      predictivePopEnterTransition = { _ -> SlideOver.uncover(this) },
      predictivePopExitTransition = { _ -> SlideOver.away(this) },
    ) {
      composable<HomeRoute> {
        HomeScreen(
          tab = tab,
          onTabChange = { tab = it },
          focusedAlarmId = focusedAlarmId,
          onAlarmFocused = { focusedAlarmId = null },
          soundActions = soundActions,
          onOpenSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } },
        )
      }

      composable<PacksRoute> {
        PacksScreen(onBack = navController::navigateUp)
      }

      composable<FreesoundRoute> {
        FreesoundScreen(
          onBack = navController::navigateUp,
          onOpenSettings = { navController.navigate(SettingsPageRoute(SettingsPage.FREESOUND)) },
          onOpenEditor = { navController.navigate(it) },
        )
      }

      composable<RecorderRoute> {
        RecorderScreen(
          onBack = navController::navigateUp,
          onRecorded = { sessionId ->
            navController.navigate(EditorRoute(sessionId, UserSoundDto.Kind.RECORDING)) {
              popUpTo<RecorderRoute> { inclusive = true }
            }
          },
        )
      }

      composable<EditorRoute> { entry ->
        val editing = entry.toRoute<EditorRoute>().soundId != null
        EditorScreen(
          onBack = navController::navigateUp,
          onSaved = {
            // An edited sound returns to where it was opened; a new one to the sounds it joins.
            if (editing) navController.navigateUp() else navController.popBackStack(HomeRoute, inclusive = false)
            scope.launch { snackbarHostState.showSnackbar(resources.getString(R.string.user_sound_saved)) }
          },
        )
      }

      composable<SettingsRoute> {
        SettingsScreen(
          onBack = navController::navigateUp,
          onOpen = { navController.navigate(SettingsPageRoute(it)) },
        )
      }

      composable<SettingsPageRoute> { entry ->
        SettingsPageScreen(
          page = entry.toRoute<SettingsPageRoute>().page,
          onBack = navController::navigateUp,
          onOpen = { navController.navigate(SettingsPageRoute(it)) },
          onOpenLicenses = { navController.navigate(LicensesRoute) },
          soundActions = soundActions,
        )
      }

      composable<LicensesRoute> {
        LicensesScreen(onBack = navController::navigateUp)
      }
    }
  }
}

/**
 * Screens slide over each other: an opened screen slides in across the whole width while the one below drifts a
 * quarter of the way, and going back reverses that.
 */
private object SlideOver {

  fun top(scope: AnimatedContentTransitionScope<NavBackStackEntry>, towards: SlideDirection): EnterTransition =
    scope.slideIntoContainer(towards, spec())

  fun under(scope: AnimatedContentTransitionScope<NavBackStackEntry>, towards: SlideDirection): ExitTransition =
    scope.slideOutOfContainer(towards, spec()) { it / PARALLAX }

  fun uncover(scope: AnimatedContentTransitionScope<NavBackStackEntry>): EnterTransition =
    scope.slideIntoContainer(SlideDirection.End, spec()) { it / PARALLAX }

  fun away(scope: AnimatedContentTransitionScope<NavBackStackEntry>): ExitTransition =
    scope.slideOutOfContainer(SlideDirection.End, spec())

  private fun <T> spec() = tween<T>(DURATION_MILLIS, easing = FastOutSlowInEasing)

  private const val DURATION_MILLIS = 350
  private const val PARALLAX = 4
}
