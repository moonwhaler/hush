package com.nordinary.hush.ext

import android.app.Service
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.net.Uri
import android.os.IBinder
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.getSystemService
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

/**
 * The app's default [SharedPreferences], the file that holds all user settings.
 */
fun Context.defaultPreferences(): SharedPreferences =
  getSharedPreferences("${packageName}_preferences", Context.MODE_PRIVATE)

/**
 * Whether the user has unlocked the phone since its start. The database, the settings and the sounds are out of reach
 * before that.
 */
val Context.isUserUnlocked: Boolean
  get() = requireNotNull(getSystemService<UserManager>()).isUserUnlocked

/**
 * Starts an activity with [Intent] action [Settings.ACTION_APPLICATION_DETAILS_SETTINGS] for the
 * current context's package name.
 */
fun Context.startAppDetailsSettingsActivity() {
  try {
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
      .setData(Uri.fromParts("package", packageName, null))
      .also { startActivity(it) }
  } catch (e: ActivityNotFoundException) {
    Log.w(this::class.simpleName, "startAppDetailsSettingsActivity: failed to start activity", e)
  }
}

/**
 * Creates a callback flow that binds to the given [ServiceType] and collects the [Flow] returned by
 * the given [block] on a separate coroutine within its scope. It then emits all the collected
 * values on the returned flow. Its purpose is to provide [Flow]s from [BinderType] to its callers.
 */
inline fun <reified ServiceType : Service, reified BinderType : IBinder, ReturnType> Context.bindServiceCallbackFlow(
  crossinline block: (BinderType) -> Flow<ReturnType>,
): Flow<ReturnType> = callbackFlow {
  var collectionJob: Job? = null
  val connection = object : ServiceConnection {
    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
      collectionJob = launch {
        BinderType::class.java.cast(service)
          ?.let { block.invoke(it) }
          ?.collect(this@callbackFlow::trySend)
      }
    }

    override fun onServiceDisconnected(name: ComponentName?) {
      collectionJob?.cancel()
      collectionJob = null
    }
  }

  Intent(this@bindServiceCallbackFlow, ServiceType::class.java)
    .also { bindService(it, connection, Context.BIND_AUTO_CREATE) }

  awaitClose {
    unbindService(connection)
    collectionJob?.cancel()
  }
}
