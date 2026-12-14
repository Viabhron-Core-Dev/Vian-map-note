package com.example.ui.memorypalace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.ui.components.MemoryPalaceContent
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkPrimary

/**
 * Standalone top-level Memory Palace workspace hosted inside [com.example.host.AppHostShell].
 *
 * Completely independent from MapFeatureActivation and MapView: when active, the Map feature
 * has been deactivated and its MapView has been cleanly released. Returning to Map via Back
 * or the top bar triggers intentional Map reactivation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryPalaceHostScreen(
    onReturnToMap: () -> Unit,
    modifier: Modifier = Modifier,
    repositoryOverride: MemoryPalaceBlueprintRepository? = null
) {
    var showRoomBlueprints by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MemoryPalace",
            description = "Memory Palace workspace opened independently of MapView",
            stage = "MEMORY_PALACE_OPENED"
        )
        onDispose {
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "MemoryPalace",
                description = "Memory Palace workspace closed",
                stage = "MEMORY_PALACE_CLOSED"
            )
        }
    }

    if (showRoomBlueprints) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .testTag("memory_palace_workspace_screen")
        ) {
            MemoryPalaceBlueprintPickerHost(
                onClose = { showRoomBlueprints = false },
                repositoryOverride = repositoryOverride
            )
        }
        return
    }

    BackHandler(onBack = onReturnToMap)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("memory_palace_workspace_screen"),
        containerColor = SurfaceOffWhite,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceWhite,
                    titleContentColor = TextDarkPrimary,
                    navigationIconContentColor = TextDarkPrimary
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onReturnToMap,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("memory_palace_return_to_map_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.memory_palace_return_to_map_cd)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(id = R.string.memory_palace_workspace_title),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextDarkPrimary
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            MemoryPalaceContent(
                onOpenRoomBlueprints = { showRoomBlueprints = true }
            )
        }
    }
}
