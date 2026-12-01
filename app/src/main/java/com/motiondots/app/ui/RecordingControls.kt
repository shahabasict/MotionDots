package com.motiondots.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.motiondots.app.recording.RecordingController
import com.motiondots.app.recording.SavedRecording
import kotlinx.coroutines.delay

/**
 * Record / marker / stop / share controls. The sensor tap must be attached to a running SensorBridge
 * (done in the Diagnostics MotionEngine card). Keep the app in the foreground with the screen on while recording.
 */
@Composable
fun RecordingControls(controller: RecordingController) {
    val context = LocalContext.current
    val view = LocalView.current

    var name by remember { mutableStateOf("drive1") }
    var mount by remember { mutableStateOf("phone flat on dash, top toward front") }
    var notes by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(controller.isRecording) }
    var rows by remember { mutableStateOf(0) }
    var markers by remember { mutableStateOf(0) }
    var saved by remember { mutableStateOf<SavedRecording?>(null) }
    var status by remember { mutableStateOf("") }

    // Poll counters while recording and keep the screen awake (sensors are throttled in the background).
    LaunchedEffect(recording) {
        view.keepScreenOn = recording
        while (recording) {
            rows = controller.rowCount
            markers = controller.markerCount
            delay(500)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text("Recording", fontSize = 16.sp)
        Text(
            "Keep this screen open and in the foreground while recording. Files are saved to the app's recordings folder.",
            color = Color.Gray, fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))

        if (!recording) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Session name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = mount, onValueChange = { mount = it }, label = { Text("How the phone is placed") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes (optional)") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    controller.start(name, mount, notes)
                    saved = null
                    status = "Recording..."
                    recording = true
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(backgroundColor = Color(0xFF00C853))
            ) { Text("START RECORDING") }
        } else {
            Text("REC  rows: $rows   markers: $markers", color = Color(0xFFD50000))
            Text("Tap a marker at the START of each real manoeuvre:", fontSize = 12.sp, color = Color.Gray)
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MarkerButton("ACCEL", controller, Modifier.weight(1f))
                MarkerButton("BRAKE", controller, Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MarkerButton("LEFT", controller, Modifier.weight(1f))
                MarkerButton("RIGHT", controller, Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MarkerButton("BUMP", controller, Modifier.weight(1f))
                MarkerButton("STEADY", controller, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    val result = controller.stop()
                    recording = false
                    saved = result
                    status = if (result != null) "Saved ${result.rows} rows (${"%.1f".format(result.durationS)} s)" else "Nothing was recording"
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(backgroundColor = Color(0xFFD50000))
            ) { Text("STOP AND SAVE", color = Color.White) }
        }

        if (status.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(status, fontSize = 13.sp)
        }
        saved?.let { s ->
            Text("CSV: ${s.csv.absolutePath}", fontSize = 11.sp, color = Color.Gray)
            Text("Report: ${s.report.absolutePath}", fontSize = 11.sp, color = Color.Gray)
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { context.startActivity(controller.shareIntent(s)) }, modifier = Modifier.fillMaxWidth()) {
                Text("SHARE CSV + REPORT")
            }
        }
    }
}

@Composable
private fun MarkerButton(label: String, controller: RecordingController, modifier: Modifier) {
    OutlinedButton(onClick = { controller.marker(label) }, modifier = modifier) { Text(label) }
}
