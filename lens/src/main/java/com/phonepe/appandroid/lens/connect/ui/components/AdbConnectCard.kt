package com.phonepe.appandroid.lens.connect.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonepe.appandroid.lens.connect.ui.theme.AccentBlue
import com.phonepe.appandroid.lens.connect.ui.theme.BackgroundDark
import com.phonepe.appandroid.lens.connect.ui.theme.CardDark
import com.phonepe.appandroid.lens.connect.ui.theme.CardLight
import com.phonepe.appandroid.lens.connect.ui.theme.ErrorRed
import com.phonepe.appandroid.lens.connect.ui.theme.PrimaryGreen
import com.phonepe.appandroid.lens.connect.ui.theme.TextPrimary
import com.phonepe.appandroid.lens.connect.ui.theme.TextSecondary
import com.phonepe.appandroid.lens.connect.ui.theme.WarningAmber
import com.phonepe.appandroid.lens.connect.util.copyToClipboard
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.runtime.LENS_CONNECT_TAG
import com.phonepe.appandroid.lens.core.runtime.LensAdbPort

@Composable
internal fun AdbConnectCard(
    port: Int,
    serverRunning: Boolean,
    preferredPort: Int = port,
    startFailure: String? = null,
    portText: String = port.toString(),
    onPortTextChanged: (String) -> Unit = {},
    onSavePort: () -> Unit = {},
    onRetry: () -> Unit = {},
    computerPort: Int = port,
    computerPortDetected: Boolean = false,
    computerPortText: String = computerPort.toString(),
    onComputerPortTextChanged: (String) -> Unit = {},
    onEditComputerPort: () -> Unit = {},
    onSaveComputerPort: () -> Unit = {}
) {
    val context    = LocalContext.current
    val adbCommand = LensAdbPort.forwardCommand(computerPort, port)
    val localUrl   = LensAdbPort.localUrl(computerPort)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CardDark)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {

            // ── Header ───────────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🔌", fontSize = 20.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text("ADB / USB Connection", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            if (Lens.options.requirePinForAdb) "PIN required" else "No Wi-Fi needed",
                            fontSize = 11.sp, color = TextSecondary
                        )
                    }
                }
                // Port badge — tap to edit
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(AccentBlue.copy(0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("⚙️", fontSize = 11.sp)
                    Text("Port $port", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Divider(color = TextSecondary.copy(alpha = 0.12f))
            Spacer(modifier = Modifier.height(16.dp))

            if (!serverRunning) {
                if (startFailure != null) {
                    // ── Failed state: say why, and let the user retry or pick another port ──
                    StatusNote(message = startFailure, tint = ErrorRed)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Retry", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp) }

                    Spacer(modifier = Modifier.height(14.dp))
                    Divider(color = TextSecondary.copy(alpha = 0.10f))
                    Spacer(modifier = Modifier.height(12.dp))
                    PortEditRow("Server port", port, portText, onPortTextChanged, onSavePort)
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(color = AccentBlue, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Starting server…", fontSize = 13.sp, color = TextSecondary)
                    }
                }
            } else {
                // ── Preferred port was busy: tell the user which port the steps below use ──
                if (port != preferredPort) {
                    StatusNote(
                        message = "Port $preferredPort was busy, so Lens is using port $port instead. " +
                            "The command below already forwards to $port.",
                        tint = WarningAmber
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // ── Step 1 ───────────────────────────────────────────────────
                AdbStep(number = 1, label = "Start an emulator or connect a device via USB")
                Spacer(modifier = Modifier.height(10.dp))

                // ── Step 2 — ADB command ─────────────────────────────────────
                AdbStep(number = 2, label = "Run in terminal:") {
                    Spacer(modifier = Modifier.height(6.dp))
                    CommandRow(command = adbCommand, context = context)
                }
                Spacer(modifier = Modifier.height(10.dp))

                // ── Step 3 — Open in browser ─────────────────────────────────
                AdbStep(number = 3, label = "Open on your computer:") {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Card(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(containerColor = CardLight)
                        ) {
                            Text(
                                localUrl,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                color = AccentBlue,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        IconButton(
                            modifier = Modifier.semantics { contentDescription = "Open Lens on this device" },
                            onClick = {
                                val deviceUrl = LensAdbPort.localUrl(port)
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(deviceUrl)))
                                } catch (_: ActivityNotFoundException) {
                                    copyToClipboard(context, deviceUrl)
                                }
                            }
                        ) { Text("🌐", fontSize = 16.sp) }
                        IconButton(
                            modifier = Modifier.semantics { contentDescription = "Copy computer URL" },
                            onClick = { copyToClipboard(context, localUrl) }
                        ) { Text("📋", fontSize = 16.sp) }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Android Studio Logcat: tag:$LENS_CONNECT_TAG", fontSize = 12.sp, color = TextSecondary)

                // ── Port edit row ─────────────────────────────────────────────
                Spacer(modifier = Modifier.height(14.dp))
                Divider(color = TextSecondary.copy(alpha = 0.10f))
                Spacer(modifier = Modifier.height(12.dp))
                PortEditRow("Server port (device)", port, portText, onPortTextChanged, onSavePort)
                Spacer(modifier = Modifier.height(10.dp))
                PortEditRow(
                    title = "Computer port",
                    port = computerPort,
                    portText = computerPortText,
                    onPortTextChanged = onComputerPortTextChanged,
                    onSavePort = onSaveComputerPort,
                    onStartEditing = onEditComputerPort,
                    subtitle = if (computerPortDetected) "Detected from your browser" else "Change if $port is taken on your computer",
                    placeholder = "$port"
                )
            }
        }
    }
}

/** The "Server port … Change" row that expands into an inline port editor. */
@Composable
private fun PortEditRow(
    title: String,
    port: Int,
    portText: String,
    onPortTextChanged: (String) -> Unit,
    onSavePort: () -> Unit,
    onStartEditing: () -> Unit = {},
    subtitle: String? = null,
    placeholder: String = "${Lens.DEFAULT_PORT}"
) {
    var editingPort by remember { mutableStateOf(false) }

    if (!editingPort) {
        // Collapsed: show port with "Change" button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 12.sp, color = TextSecondary)
                Text("$port", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, fontFamily = FontFamily.Monospace)
                subtitle?.let { Text(it, fontSize = 11.sp, color = TextSecondary.copy(alpha = 0.8f)) }
            }
            FilledTonalButton(
                onClick = { onStartEditing(); editingPort = true },
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = CardLight, contentColor = TextSecondary)
            ) { Text("Change", fontSize = 12.sp) }
        }
    } else {
        // Expanded: inline port editor
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = portText,
                onValueChange = { onPortTextChanged(it.filter(Char::isDigit)) },
                label = { Text(title, fontSize = 12.sp) },
                placeholder = { Text(placeholder) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSavePort(); editingPort = false }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentBlue,
                    unfocusedBorderColor = TextSecondary.copy(alpha = 0.3f),
                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                    cursorColor = AccentBlue, focusedLabelColor = AccentBlue, unfocusedLabelColor = TextSecondary
                ),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { onSavePort(); editingPort = false },
                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                shape = RoundedCornerShape(12.dp)
            ) { Text("Save", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            FilledTonalButton(
                onClick = { editingPort = false },
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = CardLight, contentColor = TextSecondary)
            ) { Text("✕", fontSize = 13.sp) }
        }
        if (portText.toIntOrNull().let { it != null && (!LensAdbPort.isValid(it)) }) {
            Spacer(modifier = Modifier.height(4.dp))
            Text("⚠️ Port must be between 1024 and 65535", fontSize = 11.sp, color = Color(0xFFFF9800))
        }
    }
}

/** A tinted warning box used for the fallback-port hint and the start failure message. */
@Composable
private fun StatusNote(message: String, tint: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(0.10f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text("⚠️", fontSize = 13.sp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(message, fontSize = 12.sp, color = tint)
    }
}

@Composable
private fun AdbStep(number: Int, label: String, extra: (@Composable () -> Unit)? = null) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        // Number badge
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(50))
                .background(AccentBlue.copy(0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text("$number", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AccentBlue)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp, color = TextPrimary)
            extra?.invoke()
        }
    }
}

@Composable
private fun CommandRow(command: String, context: Context) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = BackgroundDark)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(command, fontFamily = FontFamily.Monospace, color = PrimaryGreen, fontSize = 12.sp, modifier = Modifier.weight(1f))
            IconButton(
                onClick = { copyToClipboard(context, command) },
                modifier = Modifier.size(32.dp).semantics { contentDescription = "Copy ADB command" }
            ) {
                Text("📋", fontSize = 16.sp)
            }
        }
    }
}
