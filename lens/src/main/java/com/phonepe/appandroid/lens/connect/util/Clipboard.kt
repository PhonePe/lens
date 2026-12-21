package com.phonepe.appandroid.lens.connect.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

internal fun copyToClipboard(context: Context, text: String) {
    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cb.setPrimaryClip(ClipData.newPlainText("LENS", text))
    Toast.makeText(context, "📋 Copied to clipboard", Toast.LENGTH_SHORT).show()
}
