package pro.edgevision.lab

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pro.edgevision.lab.ui.components.LabBottomNavBar
import pro.edgevision.lab.ui.components.LabTopBar
import pro.edgevision.lab.ui.i18n.AppLanguageStore
import pro.edgevision.lab.ui.i18n.ProvideAppLanguage
import pro.edgevision.lab.ui.screens.BenchmarkScreen
import pro.edgevision.lab.ui.screens.LiveScreen
import pro.edgevision.lab.ui.screens.PeopleScreen
import pro.edgevision.lab.ui.screens.SystemScreen
import pro.edgevision.lab.ui.theme.EdgeVisionTheme
import pro.edgevision.lab.ui.theme.EdgeVisionThemeTokens
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        setContent {
            EdgeVisionTheme {
                EdgeVisionLabApp()
            }
        }
    }
}

@Composable
private fun EdgeVisionLabApp(model: AppViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val hostContext = LocalContext.current
    var language by remember(hostContext) {
        mutableStateOf(AppLanguageStore.load(hostContext))
    }
    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(hostContext, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraRetryAttempt by remember { mutableIntStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionGranted = granted
        if (!granted) model.updateCamera(CameraStatus.PermissionRequired)
    }

    ProvideAppLanguage(language = language) {
        val localizedContext = LocalContext.current
        Scaffold(
            containerColor = EdgeVisionThemeTokens.colors.canvas,
            contentWindowInsets = WindowInsets(0),
            topBar = {
                LabTopBar(
                    page = state.page,
                    backendMode = state.system.mode,
                    ipcConnected = state.system.ipc.connected,
                    language = language,
                    onToggleLanguage = {
                        val next = language.toggled()
                        language = next
                        AppLanguageStore.save(hostContext, next)
                    },
                )
            },
            bottomBar = {
                LabBottomNavBar(
                    currentPage = state.page,
                    onSelectPage = { model.dispatch(LabEvent.SelectPage(it)) },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                when (state.page) {
                    LabPage.Live -> LiveScreen(
                        state = state.live,
                        backendMode = state.system.mode,
                        ipcConnected = state.system.ipc.connected,
                        hasCameraPermission = cameraPermissionGranted,
                        onRequestCameraPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onRetryPreview = { cameraRetryAttempt++ },
                        benchmarkRecording = state.benchmark.recording,
                        benchmarkRemainingSec = state.benchmark.remainingSec,
                        benchmarkScenarioLabel = state.benchmark.scenario.id,
                        onStopBenchmarkRun = { model.dispatch(LabEvent.StopBenchmarkRun) },
                        cameraPreview = { previewModifier ->
                            CompositionLocalProvider(LocalContext provides hostContext) {
                                CameraFeed(
                                    model = model,
                                    modifier = previewModifier,
                                    attempt = cameraRetryAttempt,
                                )
                            }
                        },
                    )

                    LabPage.People -> PeopleScreen(
                        state = state.people,
                        onEnroll = { name -> model.dispatch(LabEvent.Enroll(name)) },
                        onBeginPoses = { name, update, look -> model.dispatch(LabEvent.BeginPoses(name, update, look)) },
                        onDelete = { name -> model.dispatch(LabEvent.Delete(name)) },
                    )

                    LabPage.System -> SystemScreen(
                        state = state.system,
                        onAdaptive = { model.dispatch(LabEvent.Adaptive(it)) },
                        onSelectBackend = { mode -> model.dispatch(LabEvent.SelectBackend(mode)) },
                        onConnectInference = { model.dispatch(LabEvent.ConnectInference) },
                    )

                    LabPage.Benchmark -> BenchmarkScreen(
                        state = state.benchmark,
                        backendMode = state.system.mode,
                        onSelectBackend = { mode -> model.dispatch(LabEvent.SelectBackend(mode)) },
                        onSelectScenario = { scenario -> model.dispatch(LabEvent.SelectBenchmarkScenario(scenario)) },
                        onSelectDuration = { sec -> model.dispatch(LabEvent.SelectBenchmarkDuration(sec)) },
                        onStartRun = { model.dispatch(LabEvent.StartBenchmarkRun) },
                        onStopRun = { model.dispatch(LabEvent.StopBenchmarkRun) },
                        onExportRun = { record -> shareBenchmarkCsv(hostContext, localizedContext, record) },
                    )
                }
            }
        }
    }
}

private fun shareBenchmarkCsv(
    hostContext: Context,
    localizedContext: Context,
    record: BenchmarkRunRecord,
) {
    runCatching {
        val file = File(record.absolutePath)
        val base = file.name.removeSuffix(".csv")
        val files = listOf(file, File(file.parentFile, "$base.totals.csv"), File(file.parentFile, "$base.resources.csv"))
            .filter { it.isFile }
        check(files.firstOrNull() == file)
        val uris = ArrayList(files.map {
            FileProvider.getUriForFile(hostContext, "${hostContext.packageName}.fileprovider", it)
        })
        val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/csv"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.single())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, record.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        hostContext.startActivity(
            Intent.createChooser(intent, localizedContext.getString(R.string.bench_export_chooser)),
        )
    }.onFailure {
        Toast.makeText(
            hostContext,
            localizedContext.getString(R.string.bench_export_failed),
            Toast.LENGTH_SHORT,
        ).show()
    }
}
