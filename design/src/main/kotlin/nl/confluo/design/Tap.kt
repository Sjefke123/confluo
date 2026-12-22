package nl.confluo.design

import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier

fun Modifier.tap(onClick: () -> Unit): Modifier = clickable(onClick = onClick)
