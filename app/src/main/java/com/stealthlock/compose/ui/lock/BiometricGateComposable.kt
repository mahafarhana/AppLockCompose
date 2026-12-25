package com.stealthlock.compose.ui.lock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stealthlock.compose.data.LockModule
import com.stealthlock.compose.ui.theme.ObsidianColors

@Composable
fun BiometricGateComposable(
    fallbackModule: LockModule?,
    errorText: String?,
    onTriggerBiometric: () -> Unit,
    onUseFallback: () -> Unit,
    onCancel: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .clickable(onClick = onTriggerBiometric),
            shape = CircleShape,
            color = ObsidianColors.SurfaceContainer,
            border = BorderStroke(
                1.dp,
                if (errorText != null) ObsidianColors.ErrorCrimson else ObsidianColors.PrimaryCobalt.copy(alpha = 0.6f)
            )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Fingerprint,
                    contentDescription = "Authenticate with fingerprint",
                    tint = if (errorText != null) ObsidianColors.ErrorCrimson else ObsidianColors.PrimaryCobalt,
                    modifier = Modifier.size(40.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (errorText != null) {
            Text(text = errorText, color = ObsidianColors.ErrorCrimson, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (fallbackModule != null) {
            TextButton(onClick = onUseFallback) {
                Text(
                    text = "Use ${fallbackModule.name}",
                    color = ObsidianColors.OnSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        } else {
            TextButton(onClick = onCancel) {
                Text(
                    text = "Cancel",
                    color = ObsidianColors.OnSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        }
    }
}
