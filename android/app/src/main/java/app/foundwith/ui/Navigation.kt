package app.foundwith.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import app.foundwith.Features
import androidx.activity.compose.ReportDrawn
import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import app.foundwith.ui.Wordmark
import androidx.compose.ui.unit.sp
import androidx.core.view.SoftwareKeyboardControllerCompat
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.foundwith.AppGraph
import app.foundwith.data.Gate
import kotlinx.coroutines.flow.Flow

object Routes {
    const val LOGIN = "login"
    const val HOME = "home"
    const val NUMBER = "number/{e164}"
    const val INVITE = "invite"
    const val SETTINGS = "settings"
    const val NOTIFICATIONS = "settings/notifications"
    const val NAME = "settings/name"
    const val DATA = "settings/data"
    const val BLOCKED = "settings/blocked"
    const val HELP = "help"
    const val HOW = "how-it-works"
    const val FIX = "phone-fix"

    fun number(e164: String) = "number/${android.net.Uri.encode(e164)}"
}

/**
 * The whole app. Sign-in goes straight to Home; everything else is one or two taps from there,
 * and Back always returns to where the person was. [openNumber] carries numbers from notifications.
 */
@Composable
fun AppRoot(graph: AppGraph, openNumber: Flow<String?>) {
    val nav = rememberNavController()
    val state by graph.model.state.collectAsStateWithLifecycle()
    val start = remember { if (graph.auth.isSignedIn) Routes.HOME else Routes.LOGIN }
    // Test builds only: every screen change, for the device tests (3 Dec 2026).
    if (app.foundwith.BuildConfig.DEBUG) DisposableEffect(nav) {
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, destination, _ ->
            android.util.Log.i("FoundWithNav", "at ${destination.route}")
        }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }

    LaunchedEffect(Unit) {
        openNumber.collect { e164 ->
            if (e164 == null) return@collect
            if (e164 == UPDATES) {
                graph.openUpdates.value = true
                nav.startOver(Routes.HOME)
            }
            else if (graph.auth.isSignedIn) {
                android.util.Log.i("FoundWithOpen", "opening a number's card")
                nav.navigate(Routes.number(e164)) { launchSingleTop = true }
            }
        }
    }

    // When the code is right at once, the code page's keyboard can still be on its way: it came up over Home and hid
    // the Allow contacts button (24 Dec 2026, Android 13). Left alone once the person taps the search box.
    val view = LocalView.current
    var signedIn by remember { mutableIntStateOf(0) }
    LaunchedEffect(signedIn) {
        if (signedIn > 0) repeat(8) {
            if (!view.onCheckIsTextEditor()) SoftwareKeyboardControllerCompat(view).hide()
            delay(250)
        }
    }

    // From the signed-out and suspended screens, sign-in opens only once the app's screens are back:
    // while those screens cover everything the navigation isn't there, and the move got lost, leaving
    // Home with no account (30 Nov 2026 emulator test).
    var toLogin by remember { mutableStateOf(false) }
    when (state.gate) {
        Gate.UPDATE_NEEDED -> return UpdateNeededScreen()
        Gate.SUSPENDED -> return SuspendedScreen(graph, onSignedOut = { toLogin = true })
        Gate.SIGNED_OUT -> return SignedOutScreen(graph, onSignIn = { toLogin = true })
        Gate.NONE -> Unit
    }
    LaunchedEffect(toLogin) {
        if (toLogin) { nav.startOver(Routes.LOGIN); toLogin = false }
    }

    // Phones use the full width. On tablets, foldables and landscape the app stays a readable
    // column in the middle, and it keeps clear of camera cut-outs at the sides.
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter,
    ) {
        NavHost(navController = nav, startDestination = start, modifier = Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            composable(Routes.LOGIN) {
                LoginScreen(graph, onDone = { signedIn++; nav.startOver(Routes.HOME) })
            }
            composable(Routes.HOME,
                exitTransition = { if (Features.circle && targetState.destination.route == Routes.NUMBER) fadeOut(tween(200)) else null },
                popEnterTransition = { if (Features.circle && initialState.destination.route == Routes.NUMBER) fadeIn(tween(200)) else null },
            ) {
                // Until the saved data is read: never a first-time Home that then changes, and never an
                // empty page (3 Dec 2026) — "Opening WhoHas…", with Try again if it takes long.
                if (!state.loaded) { Opening(graph); return@composable }
                // Tells Android that Home is on screen with its data: logged as "Fully drawn", and the
                // opening time Play Console shows.
                ReportDrawn()
                HomeScreen(
                    graph,
                    onNumber = { nav.navigate(Routes.number(it)) { launchSingleTop = true } },
                    onSettings = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                    onInvite = { nav.navigate(Routes.INVITE) { launchSingleTop = true } },
                    onHowItWorks = { nav.navigate(Routes.HOW) { launchSingleTop = true } },
                    onFix = { nav.navigate(Routes.FIX) { launchSingleTop = true } },
                )
            }
            // A number's page with the Circle opens quickly, growing a little, and goes the same way back (2 Jan 2027).
            composable(Routes.NUMBER, arguments = listOf(navArgument("e164") { type = NavType.StringType }),
                enterTransition = { if (Features.circle) fadeIn(tween(200)) + scaleIn(tween(300, easing = FastOutSlowInEasing), 0.94f) else null },
                popExitTransition = { if (Features.circle) fadeOut(tween(180)) + scaleOut(tween(220, easing = FastOutSlowInEasing), 0.94f) else null },
            ) { entry ->
                val e164 = entry.arguments?.getString("e164").orEmpty()
                CardScreen(graph, e164, onBack = { nav.popBackStack() },
                    onNumber = { nav.navigate(Routes.number(it)) },
                    onInviteFriends = { nav.navigate(Routes.INVITE) { launchSingleTop = true } })
            }
            composable(Routes.INVITE) { InviteScreen(graph, onBack = { nav.popBackStack() }) }
            composable(Routes.SETTINGS) {
                SettingsScreen(graph, onBack = { nav.popBackStack() },
                    onPage = { page -> nav.navigate("settings/$page".replace("settings/help", Routes.HELP)) { launchSingleTop = true } },
                    onInvite = { nav.navigate(Routes.INVITE) { launchSingleTop = true } })
            }
            composable(Routes.NOTIFICATIONS) {
                NotificationsScreen(graph, onBack = { nav.popBackStack() }, onFix = { nav.navigate(Routes.FIX) })
            }
            composable(Routes.NAME) { NameScreen(graph, onBack = { nav.popBackStack() }) }
            composable(Routes.DATA) {
                DataScreen(graph, onBack = { nav.popBackStack() }, onBlocked = { nav.navigate(Routes.BLOCKED) },
                    onSignedOut = { nav.startOver(Routes.LOGIN) }, onDeleted = { nav.startOver(Routes.LOGIN) })
            }
            composable(Routes.BLOCKED) { BlockedScreen(graph, onBack = { nav.popBackStack() }) }
            composable(Routes.HELP) { HelpScreen(onBack = { nav.popBackStack() }, onHowItWorks = { nav.navigate(Routes.HOW) }) }
            composable(Routes.HOW) { HowItWorksScreen(onBack = { nav.popBackStack() }, callsCount = Features.callsCanCount && graph.store.callsCount == true) }
            composable(Routes.FIX) { PhoneFixScreen(graph, onBack = { nav.popBackStack() }) }
        }
    }
}

/** Sent through [AppRoot]'s openNumber to show Updates (the evening note). */
const val UPDATES = "updates"

/** Opens [route] with nothing behind it, so Back leaves the app instead of returning to a stale screen. */
private fun NavHostController.startOver(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

/** While the saved data and the phone's contacts are read, after the opening screen (3 Dec 2026). */
@Composable
private fun Opening(graph: AppGraph) {
    var slow by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { delay(10_000); slow = true }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Wordmark(30.sp)
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            Text("Opening WhoHas…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (slow) TextButton(onClick = { scope.launch { graph.model.load(force = true) } }) { Text("Try again") }
        }
    }
}
