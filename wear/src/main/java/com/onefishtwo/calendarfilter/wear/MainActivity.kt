package com.onefishtwo.calendarfilter.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onefishtwo.calendarfilter.wear.ui.WearCalendarFilterApp
import com.onefishtwo.calendarfilter.wear.ui.WearCalendarFilterTheme
import com.onefishtwo.calendarfilter.wear.ui.WearViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: WearViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            WearCalendarFilterTheme {
                WearCalendarFilterApp(
                    uiState = uiState,
                    onRequestSync = viewModel::requestSyncFromPhone,
                    onToggleCalendar = viewModel::toggleCalendar,
                    onCycleSyncWindow = viewModel::cycleSyncWindowDays,
                    onToggleIncludeAllDay = viewModel::toggleIncludeAllDay,
                    onDismissAlert = viewModel::dismissAlert,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshFromDataLayer()
    }
}
