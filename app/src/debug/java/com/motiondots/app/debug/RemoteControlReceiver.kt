package com.motiondots.app.debug

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.motiondots.app.recording.RemoteCommands
import com.motiondots.app.recording.RemoteControl
import java.io.File

/**
 * DEBUG BUILDS ONLY (declared in src/debug/AndroidManifest.xml, so release builds do not contain it).
 * Lets devtest/run.sh drive recording over adb without tapping the screen:
 *
 *   adb shell am broadcast -n com.motiondots.app/com.motiondots.app.debug.RemoteControlReceiver \
 *       -a com.motiondots.app.debug.START --es name A_stationary --es mount "flat on table"
 *
 * Actions: STATUS, START, MARKER, STOP (see [RemoteCommands]). The one-line answer is returned as the
 * broadcast result data (printed by `am broadcast`) and is also written to logcat under tag MotionDotsRemote.
 */
class RemoteControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action.orEmpty()
        val command = action.removePrefix(RemoteCommands.ACTION_PREFIX)
        val args = HashMap<String, String>()
        for (key in listOf("name", "mount", "notes", "label")) {
            intent.getStringExtra(key)?.let { args[key] = it }
        }

        val result = try {
            RemoteCommands.handle(command, args, RemoteControl.controller) { saved ->
                // Keep a private copy so `adb exec-out run-as com.motiondots.app cat ...` works even where
                // newer Android versions refuse adb access to /sdcard/Android/data.
                try {
                    val mirror = File(context.filesDir, "recordings").apply { mkdirs() }
                    saved.csv.copyTo(File(mirror, saved.csv.name), overwrite = true)
                    saved.report.copyTo(File(mirror, saved.report.name), overwrite = true)
                } catch (e: Exception) {
                    Log.w(TAG, "mirror copy failed: ${e.message}")
                }
            }
        } catch (e: Exception) {
            com.motiondots.app.recording.RemoteResult(false, "ERR exception ${e.javaClass.simpleName}")
        }

        Log.i(TAG, "$command -> ${result.text}")
        if (isOrderedBroadcast) setResult(if (result.ok) 1 else 2, result.text, null)
    }

    private companion object {
        const val TAG = "MotionDotsRemote"
    }
}
