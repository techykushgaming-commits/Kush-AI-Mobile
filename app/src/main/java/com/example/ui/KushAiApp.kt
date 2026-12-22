package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.SessionsDrawerSheet
import com.example.ui.navigation.ChatRoute
import com.example.ui.navigation.ModelfileRoute
import com.example.ui.navigation.ModelsRoute
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.ModelfileScreen
import com.example.ui.screens.ModelsScreen
import com.example.ui.viewmodel.KushViewModel
import kotlinx.coroutines.launch

private data class TopLevelDestination<T : Any>(
    val route: T,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topDestinations = listOf(
    TopLevelDestination(
        route = ChatRoute,
        label = "Chat",
        selectedIcon = Icons.Filled.ChatBubble,
        unselectedIcon = Icons.Outlined.ChatBubbleOutline,
        testTag = "nav_chat"
    ),
    TopLevelDestination(
        route = ModelsRoute,
        label = "Models",
        selectedIcon = Icons.Filled.Memory,
        unselectedIcon = Icons.Outlined.Memory,
        testTag = "nav_models"
    ),
    TopLevelDestination(
        route = ModelfileRoute,
        label = "Modelfile",
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_modelfile"
    )
)

@Composable
fun KushAiApp(viewModel: KushViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val models by viewModel.models.collectAsStateWithLifecycle()
    val activeModel by viewModel.activeLocalModel.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activeSession by viewModel.activeSession.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val branchInfoMap by viewModel.branchInfoMap.collectAsStateWithLifecycle()
    val contextUsage by viewModel.contextUsage.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val benchmarkState by viewModel.benchmarkState.collectAsStateWithLifecycle()
    val engineLoadState by viewModel.engineLoadState.collectAsStateWithLifecycle()
    val downloadQueue by viewModel.downloadQueue.collectAsStateWithLifecycle()
    val downloadSpeeds by viewModel.downloadSpeeds.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val streamingContent by viewModel.streamingContent.collectAsStateWithLifecycle()
    val liveTokensPerSec by viewModel.liveTokensPerSec.collectAsStateWithLifecycle()
    val liveTokenCount by viewModel.liveTokenCount.collectAsStateWithLifecycle()
    val ollamaState by viewModel.ollamaState.collectAsStateWithLifecycle()
    val hardwareInfo by viewModel.hardwareInfo.collectAsStateWithLifecycle()
    val selectedImageUri by viewModel.selectedImageUri.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val navigateToTab: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = currentDestination?.hasRoute<ChatRoute>() == true,
        drawerContent = {
            SessionsDrawerSheet(
                sessions = sessions,
                activeSession = activeSession,
                searchQuery = searchQuery,
                searchResults = searchResults,
                onSearchQueryChange = viewModel::updateSearchQuery,
                onNewChat = {
                    viewModel.createNewChat()
                    scope.launch { drawerState.close() }
                    navigateToTab(ChatRoute)
                },
                onSelectSession = { sessionId ->
                    viewModel.selectSession(sessionId)
                    scope.launch { drawerState.close() }
                    navigateToTab(ChatRoute)
                },
                onRenameSession = viewModel::renameSession,
                onTogglePin = viewModel::togglePinSession,
                onToggleArchive = viewModel::toggleArchiveSession,
                onDeleteSession = viewModel::deleteSession,
                onExportMarkdownUri = viewModel::exportActiveSessionMarkdown,
                onExportBackupUri = viewModel::exportAllBackupJson,
                onImportBackupUri = viewModel::importBackupJson
            )
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp
            val density = LocalDensity.current
            val imeInsets = WindowInsets.ime
            val navBarInsets = WindowInsets.navigationBars
            val isImeVisible by remember {
                derivedStateOf { imeInsets.getBottom(density) > navBarInsets.getBottom(density) }
            }

            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (!useRail && !isImeVisible) {
                        NavigationBar(
                            windowInsets = WindowInsets.navigationBars,
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            topDestinations.forEach { dest ->
                                val selected = currentDestination?.hasRoute(dest.route::class) == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    modifier = Modifier.testTag(dest.testTag)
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
                        .consumeWindowInsets(innerPadding)
                        .imePadding()
                ) {
                    if (useRail) {
                        NavigationRail(
                            modifier = Modifier
                                .fillMaxHeight()
                                .statusBarsPadding()
                        ) {
                            Spacer(modifier = Modifier.height(12.dp))
                            topDestinations.forEach { dest ->
                                val selected = currentDestination?.hasRoute(dest.route::class) == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = ChatRoute,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable<ChatRoute> {
                                ChatScreen(
                                    models = models,
                                    activeModel = activeModel,
                                    preferences = preferences,
                                    engineLoadState = engineLoadState,
                                    messages = messages,
                                    branchInfoMap = branchInfoMap,
                                    contextUsage = contextUsage,
                                    hardwareInfo = hardwareInfo,
                                    isGenerating = isGenerating,
                                    streamingContent = streamingContent,
                                    liveTokensPerSec = liveTokensPerSec,
                                    liveTokenCount = liveTokenCount,
                                    selectedImageUri = selectedImageUri,
                                    onSelectImageUri = viewModel::selectImageUri,
                                    onOpenDrawer = {
                                        viewModel.refreshHardwareInfo()
                                        scope.launch { drawerState.open() }
                                    },
                                    onNewChat = viewModel::createNewChat,
                                    onClearChat = viewModel::clearCurrentChat,
                                    onSelectLocalModel = viewModel::loadLocalModel,
                                    onSwitchToLocal = viewModel::switchToLocalMode,
                                    onNavigateToModels = { navigateToTab(ModelsRoute) },
                                    onSendMessage = viewModel::sendMessage,
                                    onStopGeneration = viewModel::stopGeneration,
                                    onRegenerate = viewModel::regenerateLastResponse,
                                    onContinue = viewModel::continueLastResponse,
                                    onSwitchBranch = viewModel::switchBranch,
                                    onEditMessage = viewModel::editUserMessage,
                                    onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                )
                            }

                            composable<ModelsRoute> {
                                ModelsScreen(
                                    models = models,
                                    activeLocalModel = activeModel,
                                    engineLoadState = engineLoadState,
                                    downloadQueue = downloadQueue,
                                    downloadSpeeds = downloadSpeeds,
                                    benchmarkState = benchmarkState,
                                    hardwareInfo = hardwareInfo,
                                    preferences = preferences,
                                    ollamaState = ollamaState,
                                    onImportGgufUri = viewModel::importGgufUri,
                                    onAttachMmproj = viewModel::attachMmproj,
                                    onDetachMmproj = viewModel::detachMmproj,
                                    onPullCurated = viewModel::pullCuratedModel,
                                    onPullProjection = viewModel::pullProjectionModel,
                                    onPullCustomUrl = viewModel::pullCustomGgufUrl,
                                    onPauseDownload = viewModel::pauseDownload,
                                    onResumeDownload = viewModel::resumeDownload,
                                    onPauseAllDownloads = viewModel::pauseAllDownloads,
                                    onResumeAllDownloads = viewModel::resumeAllDownloads,
                                    onCancelDownload = viewModel::cancelDownloadItem,
                                    onMoveDownloadUp = viewModel::moveDownloadUp,
                                    onMoveDownloadDown = viewModel::moveDownloadDown,
                                    onClearCompletedDownloads = viewModel::clearCompletedDownloads,
                                    onHideCuratedModel = viewModel::hideCuratedModel,
                                    onRestoreHiddenCuratedModels = viewModel::restoreHiddenCuratedModels,
                                    onSaveModelAdvancedSettings = viewModel::saveModelAdvancedSettings,
                                    onLoadModel = viewModel::loadLocalModel,
                                    onUnloadModel = viewModel::unloadLocalModel,
                                    onBenchmarkModel = viewModel::runBenchmark,
                                    onDeleteModel = viewModel::deleteLocalModel,
                                    onEditModelfile = { model ->
                                        viewModel.loadLocalModel(model)
                                        navigateToTab(ModelfileRoute)
                                    },
                                    onOpenChat = { navigateToTab(ChatRoute) },
                                    onRefreshOllama = viewModel::refreshOllamaModels,
                                    onSelectOllamaModel = viewModel::selectOllamaModel,
                                    onSwitchToLocal = viewModel::switchToLocalMode
                                )
                            }

                            composable<ModelfileRoute> {
                                ModelfileScreen(
                                    activeModel = activeModel,
                                    preferences = preferences,
                                    hardwareInfo = hardwareInfo,
                                    onSaveModelConfig = viewModel::updateModelConfig,
                                    onNavigateToModels = { navigateToTab(ModelsRoute) },
                                    onSetThemeMode = viewModel::setThemeMode,
                                    onSetDefaultThreads = viewModel::setDefaultThreads,
                                    onSetMemoryTurnLimit = viewModel::setMemoryTurnLimit,
                                    onSetKvCachePersistence = viewModel::setKvCachePersistence,
                                    onSetLowPowerMode = viewModel::setLowPowerMode,
                                    onSetAutoThrottleThermal = viewModel::setAutoThrottleThermal
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
