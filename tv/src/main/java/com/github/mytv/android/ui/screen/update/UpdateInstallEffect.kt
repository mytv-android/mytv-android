package com.github.mytv.android.ui.screen.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import com.github.mytv.core.util.utils.ApkInstallStatus
import com.github.mytv.core.util.utils.ApkInstaller

@Composable
internal fun UpdateInstallEffect(viewModel: UpdateViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var waitingForSettings by rememberSaveable { mutableStateOf(false) }
    val waiting by rememberUpdatedState(waitingForSettings)
    val appContext = context.applicationContext

    DisposableEffect(appContext) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == ApkInstallStatus.ACTION_UPDATE) {
                    ApkInstallStatus.stateFromBroadcast(intent)?.let {
                        ApkInstallStatus.update(it)
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            IntentFilter(ApkInstallStatus.ACTION_UPDATE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { appContext.unregisterReceiver(receiver) }
    }

    LaunchedEffect(viewModel.installPermissionRequired) {
        if (viewModel.installPermissionRequired && !waitingForSettings) {
            if (ApkInstaller.canInstallPackages(context)) {
                viewModel.consumeInstallPermissionRequest()
                viewModel.onInstallPermissionReturned()
            } else {
                waitingForSettings = true
                ApkInstaller.requestInstallPermission(context, viewModel.downloadedApkPath)
                viewModel.consumeInstallPermissionRequest()
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && waiting) {
                waitingForSettings = false
                viewModel.onInstallPermissionReturned()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}
