package com.uoai.captions.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.uoai.captions.core.model.JobStage
import com.uoai.captions.feature.diagnostics.DiagnosticsScreen
import com.uoai.captions.feature.editor.EditorScreen
import com.uoai.captions.feature.export.ExportOrchestrator
import com.uoai.captions.feature.export.ExportScreen
import com.uoai.captions.feature.home.ActiveBackgroundJobBanner
import com.uoai.captions.feature.home.HomeScreen
import com.uoai.captions.feature.preflight.PreflightScreen
import com.uoai.captions.feature.processing.CaptionPipelineOrchestrator
import com.uoai.captions.feature.processing.ProcessingScreen
import com.uoai.captions.service.CaptionJobForegroundService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

@HiltViewModel
class AppJobBannerViewModel @Inject constructor(
    pipelineOrchestrator: CaptionPipelineOrchestrator,
    exportOrchestrator: ExportOrchestrator,
) : ViewModel() {
    val activeJobBanner = combine(
        pipelineOrchestrator.progress,
        exportOrchestrator.state,
    ) { proc, exp ->
        when {
            exp.progress.isRunning && exp.projectId.isNotBlank() -> ActiveBackgroundJobBanner(
                projectId = exp.projectId,
                title = "Exporting Captioned MP4",
                detail = exp.progress.outputFileName,
                isExport = true,
            )
            proc != null && proc.stage.isActiveProcessing -> ActiveBackgroundJobBanner(
                projectId = proc.projectId,
                title = proc.stageTitle,
                detail = proc.detail,
                isExport = false,
            )
            else -> null
        }
    }
}

object Routes {
    const val HOME = "home"
    const val PREFLIGHT = "preflight/{encodedUri}"
    const val PROCESSING = "processing/{projectId}"
    const val EDITOR = "editor/{projectId}"
    const val EXPORT = "export/{projectId}"
    const val DIAGNOSTICS = "diagnostics"

    fun preflight(uri: String): String = "preflight/${Uri.encode(uri)}"
    fun processing(projectId: String): String = "processing/$projectId"
    fun editor(projectId: String): String = "editor/$projectId"
    fun export(projectId: String): String = "export/$projectId"
}

@Composable
fun UoaiCaptionsNavHost(
    jobBannerViewModel: AppJobBannerViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val activeBanner by jobBannerViewModel.activeJobBanner.collectAsState(initial = null)

    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                onVideoPicked = { uri ->
                    navController.navigate(Routes.preflight(uri))
                },
                onOpenProject = { project ->
                    when (project.jobStage) {
                        JobStage.READY_FOR_EDITING,
                        JobStage.EXPORT_COMPLETED,
                        JobStage.EXPORT_FAILED_4K_OFFER_1080P -> navController.navigate(Routes.editor(project.projectId))
                        else -> navController.navigate(Routes.processing(project.projectId))
                    }
                },
                onOpenDiagnostics = {
                    navController.navigate(Routes.DIAGNOSTICS)
                },
                activeBackgroundJob = activeBanner,
                onResumeBackgroundJob = { banner ->
                    if (banner.isExport) {
                        navController.navigate(Routes.export(banner.projectId))
                    } else {
                        navController.navigate(Routes.processing(banner.projectId))
                    }
                },
            )
        }

        composable(
            route = Routes.PREFLIGHT,
            arguments = listOf(navArgument("encodedUri") { type = NavType.StringType }),
        ) {
            PreflightScreen(
                onBack = { navController.popBackStack() },
                onStartProcessing = { projectId ->
                    navController.navigate(Routes.processing(projectId)) {
                        popUpTo(Routes.HOME) { inclusive = false }
                    }
                },
            )
        }

        composable(
            route = Routes.PROCESSING,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType }),
        ) {
            ProcessingScreen(
                onProcessingComplete = { projectId ->
                    navController.navigate(Routes.editor(projectId)) {
                        popUpTo(Routes.HOME) { inclusive = false }
                    }
                },
                onCancelledBack = {
                    navController.popBackStack()
                },
                onKeepRunningInBackground = {
                    navController.popBackStack(Routes.HOME, inclusive = false)
                },
                onServiceStateChanged = { running, title, detail ->
                    CaptionJobForegroundService.updateState(
                        context = context,
                        running = running,
                        title = title,
                        detail = detail,
                        isExport = false,
                    )
                },
            )
        }

        composable(
            route = Routes.EDITOR,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType }),
        ) {
            EditorScreen(
                onBack = {
                    navController.popBackStack(Routes.HOME, inclusive = false)
                },
                onExportClick = { projectId ->
                    navController.navigate(Routes.export(projectId))
                },
            )
        }

        composable(
            route = Routes.EXPORT,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType }),
        ) {
            ExportScreen(
                onBack = { navController.popBackStack() },
                onDoneHome = {
                    navController.popBackStack(Routes.HOME, inclusive = false)
                },
                onKeepRunningInBackground = {
                    navController.popBackStack(Routes.HOME, inclusive = false)
                },
                onServiceStateChanged = { running, title, detail ->
                    CaptionJobForegroundService.updateState(
                        context = context,
                        running = running,
                        title = title,
                        detail = detail,
                        isExport = true,
                    )
                },
            )
        }

        composable(Routes.DIAGNOSTICS) {
            DiagnosticsScreen(
                onBack = { navController.popBackStack() },
            )
        }
    }
}
