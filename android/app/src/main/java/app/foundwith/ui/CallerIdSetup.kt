package app.foundwith.ui

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.foundwith.BuildConfig
import app.foundwith.call.RingPopup

/**
 * Setting up caller ID (Y, 29 Nov 2026), in two Android prompts: WhoHas as the caller ID app, then
 * "Display over other apps" for the card over the ringing screen. [ready] refreshes when you come back.
 */
class CallerIdSetup(val ready: Boolean, val available: Boolean, val start: () -> Unit)

@Composable
fun rememberCallerIdSetup(): CallerIdSetup {
    val context = LocalContext.current
    val available = BuildConfig.CALL_LOG && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    var ready by remember { mutableStateOf(RingPopup.isReady(context)) }
    LifecycleResumeEffect(Unit) {
        ready = RingPopup.isReady(context)
        onPauseOrDispose { }
    }
    val askOverlay = { if (!RingPopup.canOverlay(context)) context.openOverlaySettings() }
    val askRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        ready = RingPopup.isReady(context)
        askOverlay()
    }
    return CallerIdSetup(ready, available) {
        if (available && !RingPopup.isCallerId(context)) {
            val roles = context.getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                runCatching { askRole.launch(roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)) }
                    .onFailure { askOverlay() }
            } else askOverlay()
        } else askOverlay()
    }
}

private fun Context.openOverlaySettings() {
    runCatching {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
