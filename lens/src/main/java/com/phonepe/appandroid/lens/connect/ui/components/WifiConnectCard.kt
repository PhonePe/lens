package com.phonepe.appandroid.lens.connect.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.phonepe.appandroid.lens.connect.ui.theme.AccentBlue
import com.phonepe.appandroid.lens.connect.ui.theme.CardDark
import com.phonepe.appandroid.lens.connect.ui.theme.CardLight
import com.phonepe.appandroid.lens.connect.ui.theme.PrimaryGreen
import com.phonepe.appandroid.lens.connect.ui.theme.TextPrimary
import com.phonepe.appandroid.lens.connect.ui.theme.TextSecondary
import com.phonepe.appandroid.lens.connect.util.copyToClipboard
import com.phonepe.appandroid.lens.core.runtime.wifiUrl

@Composable
internal fun WifiConnectCard(
    deviceIp: String,
    port: Int,
    serverRunning: Boolean,
    failed: Boolean = false,
    isPinSet: Boolean = false
) {
    val context = LocalContext.current
    val url = wifiUrl(deviceIp, port)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CardDark)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {

            // ── Card header ──────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("📶", fontSize = 20.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Wi-Fi Connection", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                }
                // PIN status badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isPinSet) PrimaryGreen.copy(0.15f) else Color(0xFFFF9800).copy(0.15f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        if (isPinSet) "🔐 PIN Protected" else "⚠️ PIN Required",
                        fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                        color = if (isPinSet) PrimaryGreen else Color(0xFFFF9800)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Divider(color = TextSecondary.copy(alpha = 0.12f))
            Spacer(modifier = Modifier.height(16.dp))

            if (!serverRunning) {
                // ── Starting / failed state ──────────────────────────────────
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (failed) {
                        Text("Server is not running. See below to retry.", fontSize = 13.sp, color = TextSecondary)
                    } else {
                        CircularProgressIndicator(color = PrimaryGreen, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Starting server…", fontSize = 13.sp, color = TextSecondary)
                    }
                }
            } else if (url == null) {
                Text(
                    "No local network address. Connect to Wi-Fi and restart Lens, or use ADB above.",
                    fontSize = 13.sp, color = TextSecondary
                )
            } else {
                Text("Scan or open:", fontSize = 12.sp, color = TextSecondary, fontWeight = FontWeight.Medium)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    url,
                    modifier = Modifier.fillMaxWidth()
                        .background(CardLight, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = PrimaryGreen,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // QR Code
                    Card(
                        modifier = Modifier.size(130.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White)
                    ) {
                        Box(modifier = Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
                            QRCodeImage(url)
                        }
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { copyToClipboard(context, url) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = PrimaryGreen.copy(0.18f), contentColor = PrimaryGreen
                            )
                        ) {
                            Text("📋", fontSize = 14.sp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy", fontSize = 12.sp)
                        }
                        FilledTonalButton(
                            onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(context, "No browser found", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = AccentBlue.copy(0.18f), contentColor = AccentBlue
                            )
                        ) {
                            Text("🌐", fontSize = 14.sp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Open", fontSize = 12.sp)
                        }
                    }
                }

                // ── PIN warning (shown when PIN not set) ──────────────────────
                if (!isPinSet) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFFF9800).copy(0.10f)),
                        border = BorderStroke(1.dp, Color(0xFFFF9800).copy(0.5f))
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("⚠️", fontSize = 18.sp)
                            Column {
                                Text("PIN not set", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF9800))
                                Text(
                                    "Set a PIN in Browser security below to allow Wi-Fi connections.",
                                    fontSize = 11.sp, color = TextSecondary, lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QRCodeImage(url: String) {
    val bitmap = remember(url) { generateQRCode(url) }
    bitmap?.let {
        Image(bitmap = it.asImageBitmap(), contentDescription = "QR Code", modifier = Modifier.fillMaxSize())
    }
}

private fun generateQRCode(text: String, size: Int = 512): Bitmap? = try {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
    for (x in 0 until size) for (y in 0 until size)
        bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    bmp
} catch (_: Exception) { null }
