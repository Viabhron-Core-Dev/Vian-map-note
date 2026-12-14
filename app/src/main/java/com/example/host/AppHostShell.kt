package com.example.host

import android.content.Intent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.map.activation.MapActivationBoundary
import com.example.map.activation.MapActivationLoadingScreen
import com.example.map.activation.MapActivationRecoveryScreen
import com.example.map.activation.MapActivationState
import com.example.map.activation.MapDeactivationResult
import com.example.map.activation.MapFeatureActivation
import com.example.ui.memorypalace.MemoryPalaceHostScreen
import com.example.ui.notes.NotesHostScreen
import kotlinx.coroutines.launch

/**
 * Top-level host destinations for Vian Maps.
 * Map, Notes, and Memory Palace are independently activated workspaces:
 * entering Notes or Memory Palace deactivates Map and releases MapView cleanly,
 * while returning to Map reactivates Map cleanly.
 */
enum class AppHostDestination {
    MAP,
    NOTES,
    MEMORY_PALACE
}

const val EXTRA_INITIAL_DESTINATION = "com.example.host.INITIAL_DESTINATION"
const val EXTRA_DESTINATION_MAP = "map"
const val EXTRA_DESTINATION_NOTES = "notes"
const val EXTRA_DESTINATION_MEMORY_PALACE = "memory_palace"

fun resolveInitialHostDestination(intent: Intent?): AppHostDestination {
    val raw = intent?.getStringExtra(EXTRA_INITIAL_DESTINATION)?.trim()?.lowercase()
    return when (raw) {
        EXTRA_DESTINATION_NOTES -> AppHostDestination.NOTES
        EXTRA_DESTINATION_MEMORY_PALACE -> AppHostDestination.MEMORY_PALACE
        else -> AppHostDestination.MAP
    }
}

/**
 * Lightweight host destination shell managing independent activation and ordered asynchronous
 * deactivation between Map, Notes, and Memory Palace without keeping Map UI composed beneath
 * independent workspaces.
 */
@Composable
fun AppHostShell(
    initialDestination: AppHostDestination = AppHostDestination.MAP,
    mapFeature: MapActivationBoundary = MapFeatureActivation,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val activationState by mapFeature.state.collectAsStateWithLifecycle()
    var currentDestination by remember { mutableStateOf(initialDestination) }
    var isTransitioningWorkspace by remember { mutableStateOf(false) }
    var pendingDeactivationTarget by remember { mutableStateOf<AppHostDestination?>(null) }
    var deactivationErrorMessage by remember { mutableStateOf<String?>(null) }

    val openMapFrom: (AppHostDestination) -> Unit = { origin ->
        if (!isTransitioningWorkspace) {
            deactivationErrorMessage = null
            pendingDeactivationTarget = null
            val currentState = mapFeature.state.value
            val activationReason = if (origin == AppHostDestination.MAP) {
                "MAP_RETRY"
            } else {
                "INTENTIONAL_RETURN_FROM_${origin.name}"
            }
            if (currentState !is MapActivationState.Active && currentState !is MapActivationState.Activating) {
                DiagnosticRepository.log(
                    severity = LogSeverity.INFO,
                    source = "AppHostShell",
                    description = "Intentional Map activation requested (origin=${origin.name}, reason=$activationReason)",
                    stage = "MAP_ACTIVATION_REQUESTED"
                )
                mapFeature.activate(context, activationReason)
            }
            currentDestination = AppHostDestination.MAP
        }
    }

    val openIndependentWorkspace: (AppHostDestination) -> Unit = { target ->
        if (!isTransitioningWorkspace && currentDestination != target) {
            deactivationErrorMessage = null
            pendingDeactivationTarget = target
            isTransitioningWorkspace = true
            coroutineScope.launch {
                try {
                    val deactivationReason = "INTENTIONAL_NAVIGATION:${target.name}"
                    DiagnosticRepository.log(
                        severity = LogSeverity.INFO,
                        source = "AppHostShell",
                        description = "Deactivating Map for intentional workspace switch to ${target.name}",
                        stage = "MAP_DEACTIVATION_REQUESTED"
                    )
                    when (val result = mapFeature.deactivate(deactivationReason)) {
                        is MapDeactivationResult.Deactivated,
                        is MapDeactivationResult.AlreadyInactive -> {
                            pendingDeactivationTarget = null
                            currentDestination = target
                        }
                        is MapDeactivationResult.Failed -> {
                            deactivationErrorMessage = result.message
                            DiagnosticRepository.log(
                                severity = LogSeverity.ERROR,
                                source = "AppHostShell",
                                description = "Workspace transition to ${target.name} aborted: ${result.message}",
                                stage = "WORKSPACE_TRANSITION_FAILED",
                                throwable = result.cause
                            )
                        }
                    }
                } finally {
                    isTransitioningWorkspace = false
                }
            }
        }
    }

    val openNotes: () -> Unit = { openIndependentWorkspace(AppHostDestination.NOTES) }
    val openMemoryPalace: () -> Unit = { openIndependentWorkspace(AppHostDestination.MEMORY_PALACE) }

    LaunchedEffect(currentDestination) {
        if (currentDestination == AppHostDestination.MAP &&
            mapFeature.state.value is MapActivationState.Inactive
        ) {
            mapFeature.activate(context, "HOST_INITIAL_MAP")
        }
    }

    when (currentDestination) {
        AppHostDestination.MAP -> {
            when (val actState = activationState) {
                is MapActivationState.Active -> {
                    mapFeature.Content(
                        modifier = modifier.fillMaxSize(),
                        onOpenNotes = openNotes,
                        onOpenMemoryPalace = openMemoryPalace
                    )
                }
                is MapActivationState.Failed -> {
                    MapActivationRecoveryScreen(
                        failureMessage = actState.message,
                        onRetry = { openMapFrom(AppHostDestination.MAP) },
                        onOpenNotes = openNotes,
                        modifier = modifier.fillMaxSize()
                    )
                }
                is MapActivationState.Activating,
                is MapActivationState.Inactive -> {
                    MapActivationLoadingScreen(
                        modifier = modifier.fillMaxSize(),
                        onOpenNotes = openNotes
                    )
                }
            }
        }
        AppHostDestination.NOTES -> {
            NotesHostScreen(
                onReturnToMap = { openMapFrom(AppHostDestination.NOTES) },
                modifier = modifier.fillMaxSize()
            )
        }
        AppHostDestination.MEMORY_PALACE -> {
            MemoryPalaceHostScreen(
                onReturnToMap = { openMapFrom(AppHostDestination.MEMORY_PALACE) },
                modifier = modifier.fillMaxSize()
            )
        }
    }

    val pendingDeactivationError = deactivationErrorMessage
    if (pendingDeactivationError != null) {
        val retryTarget = pendingDeactivationTarget ?: AppHostDestination.NOTES
        AlertDialog(
            onDismissRequest = {
                deactivationErrorMessage = null
                pendingDeactivationTarget = null
            },
            modifier = Modifier.testTag("map_deactivation_error_dialog"),
            title = {
                Text(text = stringResource(id = R.string.map_deactivation_error_title))
            },
            text = {
                Text(
                    text = stringResource(
                        id = R.string.map_deactivation_error_body,
                        pendingDeactivationError
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = { openIndependentWorkspace(retryTarget) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("map_deactivation_retry_button")
                ) {
                    Text(text = stringResource(id = R.string.map_deactivation_retry))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        deactivationErrorMessage = null
                        pendingDeactivationTarget = null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("map_deactivation_dismiss_button")
                ) {
                    Text(text = stringResource(id = R.string.map_deactivation_stay))
                }
            }
        )
    }
}
