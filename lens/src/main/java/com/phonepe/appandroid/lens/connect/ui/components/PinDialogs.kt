package com.phonepe.appandroid.lens.connect.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonepe.appandroid.lens.connect.ui.theme.CardDark
import com.phonepe.appandroid.lens.connect.ui.theme.PrimaryGreen
import com.phonepe.appandroid.lens.connect.ui.theme.TextPrimary
import com.phonepe.appandroid.lens.connect.ui.theme.TextSecondary

@Composable
internal fun PinEntryDialog(title: String, subtitle: String, confirmLabel: String, onConfirm: (String) -> Boolean, onDismiss: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, containerColor = CardDark,
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(subtitle, fontSize = 13.sp, color = TextSecondary, lineHeight = 18.sp)
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = pin, onValueChange = { pin = it.filter { c -> c in '0'..'9' }.take(16); error = "" },
                    label = { Text("PIN (4–16 digits)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (pin.length >= 4) { if (!onConfirm(pin)) error = "Invalid PIN." } }),
                    isError = error.isNotEmpty(),
                    supportingText = if (error.isNotEmpty()) ({ Text(error, color = Color(0xFFf44336)) }) else null,
                    colors = pinFieldColors(), modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { if (pin.length < 4) error = "PIN must be at least 4 digits." else if (!onConfirm(pin)) error = "Could not set PIN." },
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryGreen)
            ) { Text(confirmLabel, color = Color.Black, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@Composable
internal fun ChangePinDialog(onConfirm: (String, String) -> Boolean, onDismiss: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val colors = pinFieldColors()
    AlertDialog(onDismissRequest = onDismiss, containerColor = CardDark,
        title = { Text("Change PIN", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = current, onValueChange = { current = it.filter { c -> c in '0'..'9' }.take(16); error = "" },
                    label = { Text("Current PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), colors = colors, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = newPin, onValueChange = { newPin = it.filter { c -> c in '0'..'9' }.take(16); error = "" },
                    label = { Text("New PIN (4–16 digits)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), colors = colors, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = confirmPin, onValueChange = { confirmPin = it.filter { c -> c in '0'..'9' }.take(16); error = "" },
                    label = { Text("Confirm new PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done), colors = colors, modifier = Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error, fontSize = 12.sp, color = Color(0xFFf44336))
            }
        },
        confirmButton = {
            Button(onClick = {
                when {
                    current.isEmpty() -> error = "Enter your current PIN."
                    newPin.length < 4 -> error = "New PIN must be at least 4 digits."
                    newPin != confirmPin -> error = "PINs do not match."
                    else -> { if (!onConfirm(current, newPin)) error = "Current PIN is incorrect." }
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = PrimaryGreen)) { Text("Update PIN", color = Color.Black, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@Composable
internal fun ConfirmDialog(title: String, message: String, confirmLabel: String, confirmColor: Color, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = CardDark,
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = { Text(message, fontSize = 13.sp, color = TextSecondary, lineHeight = 18.sp) },
        confirmButton = { Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = confirmColor)) { Text(confirmLabel, color = Color.White, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@Composable
internal fun pinFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = PrimaryGreen,
    unfocusedBorderColor = TextSecondary.copy(alpha = 0.3f),
    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
    cursorColor = PrimaryGreen, focusedLabelColor = PrimaryGreen, unfocusedLabelColor = TextSecondary
)
