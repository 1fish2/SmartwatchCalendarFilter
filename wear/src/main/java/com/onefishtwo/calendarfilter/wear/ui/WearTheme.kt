package com.onefishtwo.calendarfilter.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme

@Composable
fun WearCalendarFilterTheme(
    content: @Composable () -> Unit,
) {
    val dynamicScheme = dynamicColorScheme(LocalContext.current)
    MaterialTheme(
        colorScheme = dynamicScheme ?: ColorScheme(),
        content = content,
    )
}
