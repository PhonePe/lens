package com.phonepe.appandroid.lens.connect

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.phonepe.appandroid.lens.connect.ui.LensConnectScreen
import com.phonepe.appandroid.lens.connect.ui.theme.BackgroundDark
import com.phonepe.appandroid.lens.connect.ui.theme.CardDark
import com.phonepe.appandroid.lens.connect.ui.theme.PrimaryGreen
import com.phonepe.appandroid.lens.connect.ui.theme.TextPrimary

/**
 * On-device Lens screen: starts the server and shows connection, port, PIN and session controls.
 *
 * Open it with [start], or with the deep link `lens://<applicationId>/connect`. The host is the
 * application id so several apps embedding Lens on one device never compete for the same link.
 */
class LensConnectActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BackgroundDark,
                    surface = CardDark,
                    onSurface = TextPrimary,
                    primary = PrimaryGreen,
                    onPrimary = Color.Black
                )
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(BackgroundDark)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    LensConnectScreen()
                }
            }
        }
    }

    companion object {
        const val DEEP_LINK_SCHEME = "lens"
        const val DEEP_LINK_PATH = "/connect"

        fun deepLink(context: Context): Uri =
            Uri.parse("$DEEP_LINK_SCHEME://${context.packageName}$DEEP_LINK_PATH")

        fun intent(context: Context): Intent = Intent(context, LensConnectActivity::class.java)

        fun start(context: Context) {
            val intent = intent(context)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}
