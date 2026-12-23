package com.motiondots.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.motiondots.app.ui.MotionDotsApp
import com.motiondots.app.ui.Tab

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Hooks for the adb test script (devtest/run.sh); ignored by a normal launch from the launcher.
        //   adb shell am start -n com.motiondots.app/.MainActivity --es tab diagnostics --ez keep_awake true
        if (intent?.getBooleanExtra("keep_awake", false) == true) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val tab = if (intent?.getStringExtra("tab").equals("diagnostics", ignoreCase = true)) Tab.Diagnostics else Tab.Home

        setContent {
            MotionDotsApp(initialTab = tab)
        }
    }
}
