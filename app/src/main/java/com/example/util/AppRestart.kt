package com.example.util

import android.content.Context
import android.content.Intent

/** Starts the app again in a new process, so a restored database is opened cleanly. */
fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
    context.startActivity(Intent.makeRestartActivityTask(launch!!.component))
    Runtime.getRuntime().exit(0)
}
