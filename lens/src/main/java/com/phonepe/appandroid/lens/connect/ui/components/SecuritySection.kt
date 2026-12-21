package com.phonepe.appandroid.lens.connect.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonepe.appandroid.lens.connect.ui.theme.AccentBlue
import com.phonepe.appandroid.lens.connect.ui.theme.BackgroundDark
import com.phonepe.appandroid.lens.connect.ui.theme.CardDark
import com.phonepe.appandroid.lens.connect.ui.theme.CardLight
import com.phonepe.appandroid.lens.connect.ui.theme.PrimaryGreen
import com.phonepe.appandroid.lens.connect.ui.theme.TextPrimary
import com.phonepe.appandroid.lens.connect.ui.theme.TextSecondary
import com.phonepe.appandroid.lens.connect.viewmodel.LensConnectViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun SecuritySection(viewModel: LensConnectViewModel) {
    val context     = LocalContext.current
    val isPinSet    by viewModel.isPinSet
    val clientCount by viewModel.connectedClientsCount

    var showSetPin    by remember { mutableStateOf(false) }
    var showChangePin by remember { mutableStateOf(false) }
    var showRemovePin by remember { mutableStateOf(false) }
    var showClients   by remember { mutableStateOf(false) }

    LaunchedEffect(showClients) { if (showClients) viewModel.loadAuthState(context) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CardDark)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            // Header
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🔐", fontSize = 20.sp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text("Browser security", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            if (isPinSet) "PIN protection active" else "Set a PIN to allow protected connections",
                            fontSize = 11.sp, color = if (isPinSet) PrimaryGreen else Color(0xFFFF9800)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isPinSet) PrimaryGreen.copy(0.15f) else Color(0xFFFF9800).copy(0.15f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(if (isPinSet) "🛡️ ON" else "⚠️ OFF", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (isPinSet) PrimaryGreen else Color(0xFFFF9800))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Divider(color = TextSecondary.copy(alpha = 0.12f))
            Spacer(modifier = Modifier.height(12.dp))

            // Action buttons
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isPinSet) {
                    FilledTonalButton(
                        onClick = { showSetPin = true }, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = PrimaryGreen.copy(0.2f), contentColor = PrimaryGreen)
                    ) { Text("🔒  Set PIN", fontWeight = FontWeight.SemiBold) }
                } else {
                    FilledTonalButton(
                        onClick = { showChangePin = true }, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = AccentBlue.copy(0.15f), contentColor = AccentBlue)
                    ) { Text("✏️  Change", fontSize = 13.sp) }
                    FilledTonalButton(
                        onClick = { showRemovePin = true }, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFf44336).copy(0.15f), contentColor = Color(0xFFf44336))
                    ) { Text("🗑️  Remove", fontSize = 13.sp) }
                }
            }

            // Info strip
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (!isPinSet) Color(0xFFFF9800).copy(0.08f) else PrimaryGreen.copy(0.07f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(if (!isPinSet) "⚠️" else "🛡️", fontSize = 16.sp)
                Text(
                    if (viewModel.requirePinForAdb) "All browser connections require a PIN, including ADB."
                    else "Wi-Fi requires a PIN. ADB connections do not.",
                    fontSize = 12.sp, color = TextSecondary, lineHeight = 16.sp
                )
            }

            // Connected clients (only when PIN is set)
            if (isPinSet) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardLight)
                        .clickable { viewModel.loadAuthState(context); showClients = !showClients }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("📡", fontSize = 16.sp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("$clientCount active session${if (clientCount != 1) "s" else ""}", fontSize = 13.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (clientCount > 0) {
                            FilledTonalButton(
                                onClick = { viewModel.revokeAllSessions(context); showClients = false },
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFf44336).copy(0.15f), contentColor = Color(0xFFf44336)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(30.dp)
                            ) { Text("⛔ Kick all", fontSize = 11.sp) }
                        }
                        Text(if (showClients) "▲" else "▼", fontSize = 11.sp, color = TextSecondary)
                    }
                }
                AnimatedVisibility(visible = showClients, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    ConnectedClientsList(viewModel)
                }
            }
        }
    }

    // Dialogs
    if (showSetPin) PinEntryDialog("Set PIN",
        "Choose a 4–16 digit PIN for protected browser connections.", "Set PIN",
        onConfirm = { pin -> viewModel.setPin(context, pin).also { if (it) showSetPin = false } },
        onDismiss = { showSetPin = false })

    if (showChangePin) ChangePinDialog(
        onConfirm = { cur, new -> viewModel.changePin(context, cur, new).also { if (it) showChangePin = false } },
        onDismiss = { showChangePin = false })

    if (showRemovePin) ConfirmDialog("Remove PIN?",
        "Protected connections will be blocked until you set a new PIN.",
        "Remove", Color(0xFFf44336),
        onConfirm = { viewModel.removePin(context); showRemovePin = false },
        onDismiss = { showRemovePin = false })
}

@Composable
private fun ConnectedClientsList(viewModel: LensConnectViewModel) {
    val context  = LocalContext.current
    val sessions = remember(viewModel.connectedClientsCount.value) { viewModel.activeSessions(context) }
    val fmt      = remember { SimpleDateFormat("HH:mm, dd MMM", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (sessions.isEmpty()) {
            Text("No active sessions.", fontSize = 12.sp, color = TextSecondary, modifier = Modifier.padding(8.dp))
        } else {
            sessions.forEach { session ->
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = BackgroundDark)) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("📡  ${session.remoteIp}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = PrimaryGreen)
                            Text(session.userAgent.take(50), fontSize = 10.sp, color = TextSecondary, modifier = Modifier.padding(top = 2.dp))
                            Text("Connected: ${fmt.format(Date(session.loginTime))}", fontSize = 10.sp, color = TextSecondary.copy(alpha = 0.6f), modifier = Modifier.padding(top = 2.dp))
                        }
                        IconButton(onClick = { viewModel.revokeSession(context, session.token) }, modifier = Modifier.size(34.dp)) {
                            Text("✕", fontSize = 15.sp, color = Color(0xFFf44336))
                        }
                    }
                }
            }
        }
    }
}
