package com.codewidget.studio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codewidget.studio.data.RenderStore
import com.codewidget.studio.update.UpdateManager
import com.codewidget.studio.update.UpdateScheduler
import com.codewidget.studio.update.UpdateState
import com.codewidget.studio.update.UpdateStatus
import com.codewidget.studio.widget.RefreshScheduler
import com.codewidget.studio.widget.WidgetManager
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

private val Bg = Color(0xFF0D1117)
private val Surface = Color(0xFF161B22)
private val Border = Color(0xFF30363D)
private val Primary = Color(0xFF58A6FF)
private val Success = Color(0xFF3FB950)
private val ErrorColor = Color(0xFFF85149)
private val TextMain = Color(0xFFF0F6FC)
private val TextMuted = Color(0xFF8B949E)

private data class ProtoStatus(
    val widgetCount: Int,
    val attempts: Int,
    val lastGoodId: Int,
    val lastUpdated: Long,
    val lastError: String?,
    val elapsedMs: Long,
)

private fun readStatus(context: android.content.Context): ProtoStatus {
    val store = RenderStore(context)
    return ProtoStatus(
        widgetCount = WidgetManager(context).widgetIds().size,
        attempts = store.attemptCount(),
        lastGoodId = store.lastGoodId(),
        lastUpdated = store.lastUpdated(),
        lastError = store.lastError(),
        elapsedMs = store.lastElapsedMs(),
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (intent?.getBooleanExtra(UpdateManager.EXTRA_INSTALL_UPDATE, false) == true) {
            installUpdate(this)
        }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Bg,
                    surface = Surface,
                    primary = Primary,
                    onBackground = TextMain,
                    onSurface = TextMain,
                ),
            ) {
                StatusScreen()
            }
        }
    }
}

private fun installUpdate(context: Context) {
    val intent = UpdateManager.installIntent(context)
    if (intent == null) {
        UpdateScheduler.checkNow(context)
        return
    }
    runCatching {
        if (!UpdateManager.canInstallPackages(context)) {
            context.startActivity(UpdateManager.unknownSourcesIntent(context))
        } else {
            context.startActivity(intent)
        }
    }
}

@Composable
private fun StatusScreen() {
    val context = LocalContext.current
    var refreshKey by remember { mutableStateOf(0) }
    val status by produceState(initialValue = readStatus(context), refreshKey) {
        while (true) {
            value = readStatus(context)
            delay(1000)
        }
    }
    val update by produceState(initialValue = UpdateManager.status(context)) {
        while (true) {
            value = UpdateManager.status(context)
            delay(1000)
        }
    }
    LaunchedEffect(Unit) {
        UpdateScheduler.ensurePeriodic(context)
        UpdateScheduler.checkNow(context)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "CodeWidget Studio",
            color = TextMain,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Phase 0 prototype (gate test)",
            color = Primary,
            fontSize = 14.sp,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Test state", color = TextMuted, fontSize = 12.sp)
            StatusRow("App version", "${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})")
            StatusRow("Widgets on home screen", status.widgetCount.toString())
            StatusRow("Render attempts", status.attempts.toString())
            StatusRow("Last good render", "#${status.lastGoodId}")
            StatusRow(
                "Last good time",
                if (status.lastUpdated == 0L) "-" else DateFormat.getTimeInstance().format(Date(status.lastUpdated)),
            )
            StatusRow("Last render time", "${status.elapsedMs} ms")
            StatusRow(
                "Last error",
                status.lastError ?: "none",
                valueColor = if (status.lastError == null) Success else ErrorColor,
            )
        }

        UpdateCard(update, context)

        Button(
            onClick = { RefreshScheduler.enqueueRender(context) },
            colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = Bg),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Refresh now", fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(4.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("How to run the gate test", color = TextMuted, fontSize = 12.sp)
            Text(
                "1. Long-press the home screen and add the widget \"CodeWidget Phase 0\".",
                color = TextMain,
                fontSize = 13.sp,
            )
            Text(
                "2. The widget shows \"Render #N\" and changes every ~15 s (prototype alarm interval).",
                color = TextMain,
                fontSize = 13.sp,
            )
            Text(
                "3. Close the app and turn the screen off. Wait until the counter reaches about +20.",
                color = TextMain,
                fontSize = 13.sp,
            )
            Text(
                "4. Reboot the phone. The counter must keep going up by itself.",
                color = TextMain,
                fontSize = 13.sp,
            )
            Text(
                "A red badge means the render failed and the last good image is shown.",
                color = TextMain,
                fontSize = 13.sp,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Prototype limits", color = TextMuted, fontSize = 12.sp)
            Text(
                "A widget is a static image. Periodic refresh is 15 minutes at best in the final app; this prototype refreshes every ~15 seconds for the gate test only.",
                color = TextMuted,
                fontSize = 12.sp,
            )
            Text(
                "The 15 s alarm is inexact. Android may delay it, more so in deep sleep.",
                color = TextMuted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun UpdateCard(update: UpdateStatus, context: Context) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Surface, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("App update", color = TextMuted, fontSize = 12.sp)
        StatusRow(
            "Update status",
            update.message,
            valueColor = when (update.state) {
                UpdateState.READY -> Success
                UpdateState.ERROR -> ErrorColor
                else -> TextMain
            },
        )
        if (update.state == UpdateState.READY) {
            Button(
                onClick = { installUpdate(context) },
                colors = ButtonDefaults.buttonColors(containerColor = Success, contentColor = Bg),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Install update ${update.versionName}", fontWeight = FontWeight.Bold)
            }
        } else {
            Button(
                onClick = { UpdateScheduler.checkNow(context) },
                colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = Primary),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Check for updates")
            }
        }
        Text(
            "The app checks GitHub every 15 minutes and when you open it. A new update is downloaded automatically. Android asks you to confirm the install.",
            color = TextMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun StatusRow(label: String, value: String, valueColor: Color = TextMain) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextMuted, fontSize = 13.sp)
        Text(
            value,
            color = valueColor,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
        )
    }
}
