package com.stealthlock.compose.ui.vault

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stealthlock.compose.ui.theme.ObsidianColors

/** Shown until the user has chosen their own PIN. */
@Composable
fun PinSetupScreen(onCreatePin: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun save() {
        when {
            pin.length !in 4..6 -> error = "Enter 4 to 6 digits"
            pin != confirm -> {
                error = "The PINs do not match"
                confirm = ""
            }
            else -> onCreatePin(pin)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianColors.Background)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Create your PIN",
            color = ObsidianColors.OnSurface,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "It opens AppLock and your locked apps, and works when fingerprint does not. " +
                "Remember it: a forgotten PIN cannot be recovered.\n\n" +
                "Next, you can choose Pattern, Fingerprint or Password to unlock instead.",
            color = ObsidianColors.OnSurfaceVariant,
            fontSize = 13.sp
        )
        PinField("PIN (4 to 6 digits)", pin, ImeAction.Next, {}) {
            pin = it
            error = null
        }
        PinField("Enter it again", confirm, ImeAction.Done, ::save) {
            confirm = it
            error = null
        }
        error?.let { Text(text = it, color = ObsidianColors.ErrorCrimson, fontSize = 13.sp) }
        Button(
            onClick = ::save,
            enabled = pin.length >= 4 && confirm.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("Save PIN")
        }
    }
}

@Composable
private fun PinField(
    label: String,
    value: String,
    imeAction: ImeAction,
    onDone: () -> Unit,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = { input -> onChange(input.filter { it in '0'..'9' }.take(6)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() })
    )
}
