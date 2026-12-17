package com.example

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.DecryptorScreen
import com.example.ui.ExportScreen
import com.example.ui.InspectorScreen
import com.example.ui.MethodDetailSheet
import com.example.ui.SmaliWorkbenchViewModel
import com.example.ui.WorkbenchTab
import com.example.ui.theme.SmaliForgeTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SmaliForgeApp()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmaliForgeApp(
    viewModel: SmaliWorkbenchViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val showMessage: (String) -> Unit = { msg ->
        scope.launch {
            snackbarHostState.showSnackbar(msg)
        }
    }

    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { content ->
                if (!content.isNullOrBlank()) {
                    viewModel.analyzeSmali(content)
                    showMessage("Imported Smali file (${content.length} chars)")
                } else {
                    showMessage("Selected file is empty")
                }
            }.onFailure {
                showMessage("Could not read selected file")
            }
        }
    }

    SmaliForgeTheme(darkTheme = state.isDarkTheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge
                            )
                        },
                        actions = {
                            IconButton(
                                onClick = { viewModel.toggleTheme() },
                                modifier = Modifier.testTag("toggle_theme_button")
                            ) {
                                Icon(
                                    imageVector = if (state.isDarkTheme) {
                                        Icons.Outlined.LightMode
                                    } else {
                                        Icons.Outlined.DarkMode
                                    },
                                    contentDescription = "Toggle theme"
                                )
                            }
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                },
                bottomBar = {
                    if (!isWide) {
                        NavigationBar(
                            windowInsets = WindowInsets.navigationBars,
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            WorkbenchTab.entries.forEach { tab ->
                                val selected = state.activeTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    icon = {
                                        Icon(
                                            imageVector = tabIcon(tab, selected),
                                            contentDescription = tabLabel(tab)
                                        )
                                    },
                                    label = { Text(tabLabel(tab)) },
                                    modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isWide) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            WorkbenchTab.entries.forEach { tab ->
                                val selected = state.activeTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    icon = {
                                        Icon(
                                            imageVector = tabIcon(tab, selected),
                                            contentDescription = tabLabel(tab)
                                        )
                                    },
                                    label = { Text(tabLabel(tab)) },
                                    modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (state.activeTab) {
                            WorkbenchTab.INSPECTOR -> InspectorScreen(
                                state = state,
                                isWideLayout = isWide,
                                onSearchChange = viewModel::updateSearchQuery,
                                onSelectKeyFilter = viewModel::selectKeyFilter,
                                onOpenMethod = viewModel::openMethodDetail,
                                onToggleDiagnostics = viewModel::toggleDiagnostics,
                                onToggleSourceEditor = viewModel::toggleSourceEditor,
                                onImportFile = {
                                    openFileLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                                },
                                onLoadSample = {
                                    viewModel.loadUserSample()
                                    showMessage("Loaded MethodPool.java sample")
                                },
                                onAnalyzeSmali = { raw ->
                                    viewModel.analyzeSmali(raw)
                                    showMessage("Analyzed Smali input")
                                },
                                onSendKeyToDecryptor = viewModel::sendKeyToDecryptor
                            )

                            WorkbenchTab.DECRYPTOR -> DecryptorScreen(
                                state = state,
                                onCipherInputChange = viewModel::updateCipherInput,
                                onKeyChange = viewModel::updateCipherKey,
                                onModeChange = viewModel::updateCipherMode,
                                onEncodingChange = viewModel::updateInputEncoding,
                                onRunDecrypt = viewModel::runSingleDecrypt,
                                onScanAll = viewModel::runScanAllModes,
                                onLoadDemoCiphertext = viewModel::loadDemoCiphertext,
                                onCopied = showMessage
                            )

                            WorkbenchTab.EXPORT -> ExportScreen(
                                state = state,
                                onSelectFormat = viewModel::selectExportFormat,
                                onCopied = showMessage
                            )
                        }
                    }
                }
            }

            state.selectedMethod?.let { method ->
                MethodDetailSheet(
                    method = method,
                    onDismiss = { viewModel.openMethodDetail(null) },
                    onSendKeyToDecryptor = viewModel::sendKeyToDecryptor,
                    onCopied = showMessage
                )
            }
        }
    }
}

@Composable
private fun tabLabel(tab: WorkbenchTab): String = when (tab) {
    WorkbenchTab.INSPECTOR -> stringResource(R.string.tab_inspector)
    WorkbenchTab.DECRYPTOR -> stringResource(R.string.tab_decryptor)
    WorkbenchTab.EXPORT -> stringResource(R.string.tab_export)
}

private fun tabIcon(tab: WorkbenchTab, selected: Boolean) = when (tab) {
    WorkbenchTab.INSPECTOR -> if (selected) Icons.Filled.DataObject else Icons.Outlined.DataObject
    WorkbenchTab.DECRYPTOR -> if (selected) Icons.Filled.LockOpen else Icons.Outlined.LockOpen
    WorkbenchTab.EXPORT -> if (selected) Icons.Filled.Code else Icons.Outlined.Code
}
