package com.onefishtwo.calendarfilter.mobile

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onefishtwo.calendarfilter.mobile.data.CalendarSyncWorker
import com.onefishtwo.calendarfilter.mobile.ui.CalendarFilterApp
import com.onefishtwo.calendarfilter.mobile.ui.MobileCalendarFilterTheme
import com.onefishtwo.calendarfilter.mobile.ui.MobileViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MobileViewModel by viewModels()

    private val calendarPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        viewModel.onPermissionResult(isGranted)
        if (isGranted) {
            CalendarSyncWorker.schedulePeriodicSync(applicationContext)
        }
    }

    private val writeCalendarPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        viewModel.onWriteCalendarPermissionResult(isGranted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Prevents translucent scrim over the Material 3 bottom NavigationBar.
            window.isNavigationBarContrastEnforced = false
        }

        CalendarSyncWorker.schedulePeriodicSync(applicationContext)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(uiState.pendingWritePermissionCalendar) {
                if (uiState.pendingWritePermissionCalendar != null) {
                    writeCalendarPermissionLauncher.launch(Manifest.permission.WRITE_CALENDAR)
                }
            }

            MobileCalendarFilterTheme {
                CalendarFilterApp(
                    uiState = uiState,
                    onRequestPermission = {
                        calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                    },
                    onToggleCalendar = viewModel::toggleCalendar,
                    onSelectAll = viewModel::selectAllCalendars,
                    onClearAll = viewModel::clearAllCalendars,
                    onSelectSyncWindow = viewModel::setSyncWindowDays,
                    onToggleIncludeAllDay = viewModel::setIncludeAllDayEvents,
                    onSyncNow = { viewModel.syncNow(showConfirmation = true) },
                    onClearStatusMessage = viewModel::clearStatusMessage,
                    onDismissAlert = viewModel::dismissAlertMessage,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissionAndSync()
    }
}
