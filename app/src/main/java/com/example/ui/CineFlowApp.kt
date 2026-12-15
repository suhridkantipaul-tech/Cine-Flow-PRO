package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.core.model.StudioSection
import com.example.ui.screens.CameraWorkspaceScreen
import com.example.ui.screens.GalleryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideoEditorScreen
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineWhite
import com.example.ui.viewmodel.CineFlowViewModel

object CineRoutes {
    const val CAMERA = "camera"
    const val GALLERY = "gallery"
    const val SETTINGS = "settings"
    const val EDITOR = "editor/{clipId}"
    fun editor(clipId: Long) = "editor/$clipId"
}

@Composable
fun CineFlowApp(
    viewModel: CineFlowViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val requiredPermissions = remember {
        arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    }

    var hasPermissions by remember {
        mutableStateOf(
            requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        hasPermissions = allGranted
        viewModel.onPermissionsResult(allGranted)
    }

    LaunchedEffect(hasPermissions) {
        viewModel.onPermissionsResult(hasPermissions)
        if (!hasPermissions) {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val granted = requiredPermissions.all {
                        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                    }
                    hasPermissions = granted
                    viewModel.onPermissionsResult(granted)
                    viewModel.onResumeLifecycle()
                }
                Lifecycle.Event.ON_PAUSE -> viewModel.onPauseLifecycle()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val navController = rememberNavController()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CineObsidian)
    ) {
        if (!hasPermissions) {
            PermissionRequiredScreen(
                onRequestPermissions = { permissionLauncher.launch(requiredPermissions) },
                onOpenAppSettings = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                    context.startActivity(intent)
                }
            )
        } else {
            NavHost(
                navController = navController,
                startDestination = CineRoutes.CAMERA
            ) {
                composable(CineRoutes.CAMERA) {
                    CameraWorkspaceScreen(
                        uiState = uiState,
                        viewModel = viewModel,
                        onOpenGallery = { navController.navigate(CineRoutes.GALLERY) },
                        onOpenSettings = { navController.navigate(CineRoutes.SETTINGS) }
                    )
                }
                composable(CineRoutes.GALLERY) {
                    GalleryScreen(
                        clips = uiState.clips,
                        onBack = {
                            viewModel.switchSection(StudioSection.CAMERA)
                            navController.popBackStack()
                        },
                        onOpenClip = { id -> navController.navigate(CineRoutes.editor(id)) },
                        onImportExternalVideo = { uri ->
                            viewModel.registerExternalVideo(uri) { id ->
                                navController.navigate(CineRoutes.editor(id))
                            }
                        },
                        onDeleteClip = { id -> viewModel.deleteClip(id) }
                    )
                }
                composable(CineRoutes.SETTINGS) {
                    SettingsScreen(
                        uiState = uiState,
                        viewModel = viewModel,
                        onBack = {
                            viewModel.switchSection(StudioSection.CAMERA)
                            navController.popBackStack()
                        }
                    )
                }
                composable(
                    route = CineRoutes.EDITOR,
                    arguments = listOf(navArgument("clipId") { type = NavType.LongType })
                ) { entry ->
                    val clipId = entry.arguments?.getLong("clipId") ?: return@composable
                    VideoEditorScreen(
                        clipId = clipId,
                        supportsHevcExport = uiState.capabilities.supportsHevcEncoder,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp, start = 16.dp, end = 16.dp)
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = CineSurface,
                contentColor = CineWhite
            )
        }
    }
}

@Composable
private fun PermissionRequiredScreen(
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CineObsidian)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(CineSurface)
                .border(1.dp, CineBorder, RoundedCornerShape(22.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Videocam,
                contentDescription = null,
                tint = CineAmber,
                modifier = Modifier.size(52.dp)
            )
            Text(
                text = stringResource(R.string.permission_title),
                style = MaterialTheme.typography.titleLarge,
                color = CineWhite,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.permission_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = CineSilver,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onRequestPermissions,
                modifier = Modifier.fillMaxWidth().testTag("grant_permissions_button"),
                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineObsidian)
            ) {
                Text(stringResource(R.string.permission_grant))
            }
            OutlinedButton(
                onClick = onOpenAppSettings,
                modifier = Modifier.fillMaxWidth().testTag("open_settings_button")
            ) {
                Text(stringResource(R.string.permission_open_settings), color = CineWhite)
            }
        }
    }
}
