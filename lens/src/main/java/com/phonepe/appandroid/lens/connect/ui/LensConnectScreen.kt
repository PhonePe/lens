package com.phonepe.appandroid.lens.connect.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonepe.appandroid.lens.connect.ui.components.AdbConnectCard
import com.phonepe.appandroid.lens.connect.ui.components.SecuritySection
import com.phonepe.appandroid.lens.connect.ui.components.WifiConnectCard
import com.phonepe.appandroid.lens.connect.ui.theme.BackgroundDark
import com.phonepe.appandroid.lens.connect.ui.theme.CardDark
import com.phonepe.appandroid.lens.connect.ui.theme.ErrorRed
import com.phonepe.appandroid.lens.connect.ui.theme.PrimaryGreen
import com.phonepe.appandroid.lens.connect.ui.theme.TextPrimary
import com.phonepe.appandroid.lens.connect.ui.theme.TextSecondary
import com.phonepe.appandroid.lens.connect.ui.theme.WarningAmber
import com.phonepe.appandroid.lens.connect.viewmodel.LensConnectViewModel

@Composable
internal fun LensConnectScreen() {
    val viewModel: LensConnectViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    LensConnectContent(viewModel)
}

@Composable
internal fun LensConnectContent(viewModel: LensConnectViewModel) {
    val context       = LocalContext.current
    val hostApp       = remember(context) { context.applicationInfo.loadLabel(context.packageManager).toString() }
    val serverRunning by viewModel.serverRunning
    val deviceIp      by viewModel.deviceIp
    val currentPort   by viewModel.currentPort
    val preferredPort by viewModel.preferredPort
    val portText      by viewModel.portText
    val isPinSet      by viewModel.isPinSet
    val computerPort  by viewModel.computerPort
    val computerPortDetected by viewModel.computerPortDetected
    val computerPortText by viewModel.computerPortText
    // Only meaningful while the server is down: it tells "still starting" apart from "gave up".
    val startFailure  = if (serverRunning) null else viewModel.startFailure.value

    LaunchedEffect(Unit) {
        viewModel.loadSavedPort(context)
        viewModel.loadAuthState(context)
        if (!serverRunning) viewModel.startServer(context)
    }

    Box(modifier = Modifier.fillMaxSize().background(BackgroundDark)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ServerStatusBar(
                hostApp = hostApp,
                serverRunning = serverRunning,
                failed = startFailure != null,
                port = currentPort
            )

            AdbConnectCard(
                port = currentPort,
                preferredPort = preferredPort,
                serverRunning = serverRunning,
                startFailure = startFailure,
                portText = portText,
                onPortTextChanged = { viewModel.updatePortText(it) },
                onSavePort = { viewModel.savePortAndRestart(context) },
                onRetry = { viewModel.retryServer(context) },
                computerPort = computerPort ?: currentPort,
                computerPortDetected = computerPortDetected,
                computerPortText = computerPortText,
                onComputerPortTextChanged = { viewModel.updateComputerPortText(it) },
                onEditComputerPort = { viewModel.startEditingComputerPort() },
                onSaveComputerPort = { viewModel.saveComputerPort(context) }
            )

            WifiConnectCard(
                deviceIp = deviceIp,
                port = currentPort,
                serverRunning = serverRunning,
                failed = startFailure != null,
                isPinSet = isPinSet
            )

            SecuritySection(viewModel = viewModel)

            Spacer(modifier = Modifier.height(60.dp))
        }
    }
}

@Composable
private fun ServerStatusBar(hostApp: String, serverRunning: Boolean, failed: Boolean, port: Int) {
    val statusColor = when {
        serverRunning -> PrimaryGreen
        failed -> ErrorRed
        else -> WarningAmber
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardDark)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text("🔍", fontSize = 26.sp)
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text("Lens", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("Host app: $hostApp", fontSize = 13.sp, color = TextPrimary)
                Text(
                    when {
                        serverRunning -> "Port $port"
                        failed -> "Could not start server"
                        else -> "Starting server…"
                    },
                    fontSize = 12.sp, color = TextSecondary, fontFamily = FontFamily.Monospace
                )
            }
        }
        // Live indicator pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(statusColor.copy(0.15f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(statusColor))
            Text(
                when {
                    serverRunning -> "Running"
                    failed -> "Failed"
                    else -> "Starting"
                },
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = statusColor
            )
        }
    }
}
