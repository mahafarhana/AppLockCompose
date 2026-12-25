package com.stealthlock.compose.ui.lock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stealthlock.compose.ui.theme.ObsidianColors

@Composable
fun PinPadComposable(
    pinLength: Int,
    randomizeKeys: Boolean,
    errorText: String?,
    onPinComplete: (String) -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safePinLength = pinLength.coerceIn(4, 6)
    val haptic = LocalHapticFeedback.current
    var entered by remember(safePinLength) { mutableStateOf("") }
    val digits = remember(randomizeKeys) {
        if (randomizeKeys) (0..9).shuffled() else listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 0)
    }

    fun pressDigit(digit: Int) {
        if (entered.length >= safePinLength) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClearError()
        val next = entered + digit.toString()
        entered = next
        if (next.length == safePinLength) {
            onPinComplete(next)
            entered = ""
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(safePinLength) { idx ->
                val filled = idx < entered.length
                val dotColor = when {
                    errorText != null -> ObsidianColors.ErrorCrimson
                    filled -> ObsidianColors.PrimaryCobalt
                    else -> Color.Transparent
                }
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                        .border(
                            width = 1.dp,
                            color = if (filled || errorText != null) dotColor else Color.White.copy(alpha = 0.28f),
                            shape = CircleShape
                        )
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Box(modifier = Modifier.height(20.dp), contentAlignment = Alignment.Center) {
            if (errorText != null) {
                Text(
                    text = errorText,
                    color = ObsidianColors.ErrorCrimson,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        val rows = listOf(
            digits.subList(0, 3),
            digits.subList(3, 6),
            digits.subList(6, 9)
        )

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    row.forEach { digit ->
                        PinDigitButton(digit = digit, onClick = { pressDigit(digit) })
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .clickable {
                            entered = ""
                            onClearError()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Clear",
                        color = ObsidianColors.OnSurfaceVariant,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                PinDigitButton(digit = digits[9], onClick = { pressDigit(digits[9]) })

                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (entered.isNotEmpty()) {
                                entered = entered.dropLast(1)
                            }
                            onClearError()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                        contentDescription = "Backspace",
                        tint = ObsidianColors.OnSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PinDigitButton(
    digit: Int,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .size(68.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = ObsidianColors.SurfaceContainer,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit.toString(),
                color = ObsidianColors.OnSurface,
                fontSize = 23.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
