package com.example.ui.playground

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CircleShape
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.audio.VoiceRecordingState
import com.example.data.media.AttachmentMediaProcessor
import com.example.domain.model.AttachmentUploadState
import com.example.domain.model.ChatAttachmentMeta
import com.example.domain.model.ChatMessageDoc
import com.example.domain.model.ChatMessageStatus
import com.example.domain.model.ClassifiedGeminiError
import com.example.domain.model.Modality
import com.example.domain.model.SearchGroundingMode
import com.example.domain.model.StagedAttachment
import com.example.ui.components.MetricPill
import com.example.ui.i18n.LocalStudioStrings
import com.example.ui.i18n.PlaygroundStrings
import com.example.ui.phase4.GeneratedGalleryBottomSheet
import com.example.ui.phase4.GeneratedImageAttachmentCard
import com.example.ui.phase4.MediaCreationModeBar
import com.example.ui.phase4.UnactivatedMediaBackendCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeminiPlaygroundScreen(
    viewModel: GeminiPlaygroundViewModel,
    onOpenTtsWithText: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val studioStrings = LocalStudioStrings.current
    val strings = remember(studioStrings.isPersian) {
        PlaygroundStrings.forLanguage(studioStrings.isPersian)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    var showModelMenu by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showGallerySheet by remember { mutableStateOf(false) }
    var pendingSaveImagePath by remember { mutableStateOf<String?>(null) }

    val saveGeneratedImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        val src = pendingSaveImagePath
        pendingSaveImagePath = null
        if (uri != null && src != null) {
            viewModel.exportGeneratedImageToUri(
                localFilePath = src,
                targetUri = uri,
                successMessage = if (strings.isPersian) "تصویر با موفقیت ذخیره شد" else "Image saved successfully"
            )
        }
    }

    LaunchedEffect(uiState.transientToast) {
        val msg = uiState.transientToast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeToast()
    }

    LaunchedEffect(uiState.pendingTtsRedirectPrompt) {
        val ttsPrompt = uiState.pendingTtsRedirectPrompt ?: return@LaunchedEffect
        viewModel.consumePendingTtsRedirect()
        onOpenTtsWithText(ttsPrompt)
    }

    val visualMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addAttachmentsFromUris(uris)
        }
    }

    val documentMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addAttachmentsFromUris(uris)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startVoiceRecording()
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(strings.micPermissionDeniedNotice)
            }
        }
    }

    val requestVoiceRecordAction: () -> Unit = {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            viewModel.startVoiceRecording()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val copyTextAction: (String) -> Unit = { text ->
        clipboard.setText(AnnotatedString(text))
        scope.launch { snackbarHostState.showSnackbar(strings.copiedNotice) }
    }

    val shareTextAction: (String) -> Unit = { text ->
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, strings.shareResponse)
        runCatching { context.startActivity(chooser) }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 840.dp

        val mainChatContent: @Composable () -> Unit = {
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        navigationIcon = {
                            if (!isExpanded) {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_history_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = strings.historyTitle
                                    )
                                }
                            }
                        },
                        title = {
                            Box {
                                Surface(
                                    onClick = { showModelMenu = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("playground_model_selector")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Column(modifier = Modifier.widthIn(max = 175.dp)) {
                                            Text(
                                                text = uiState.activeModel?.localizedName(strings.isPersian)
                                                    ?: strings.selectGeminiModel,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val searchMode = uiState.config.effectiveSearchMode()
                                            val webSuffix = when (searchMode) {
                                                SearchGroundingMode.ON -> " · ${strings.googleSearchActiveTag}:${strings.searchModeOnLabel}"
                                                SearchGroundingMode.AUTO -> " · ${strings.googleSearchActiveTag}:${strings.searchModeAutoLabel}"
                                                SearchGroundingMode.OFF -> ""
                                            }
                                            Text(
                                                text = "${uiState.config.thinkingLevel} · T=${"%.1f".format(uiState.config.temperature)}$webSuffix",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = JetBrainsMonoFontFamily
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = strings.selectGeminiModel,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                DropdownMenu(
                                    expanded = showModelMenu,
                                    onDismissRequest = { showModelMenu = false }
                                ) {
                                    uiState.availableGeminiModels.forEach { model ->
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(
                                                        text = model.localizedName(strings.isPersian),
                                                        style = MaterialTheme.typography.titleSmall
                                                    )
                                                    Text(
                                                        text = model.apiModelId,
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontFamily = JetBrainsMonoFontFamily
                                                        ),
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            },
                                            onClick = {
                                                viewModel.selectModelById(model.id)
                                                showModelMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        },
                        actions = {
                            val activeSearchMode = uiState.config.effectiveSearchMode()
                            IconButton(
                                onClick = { viewModel.cycleSearchGroundingMode() },
                                modifier = Modifier.testTag("playground_search_toggle_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = strings.searchToggleContentDescription,
                                    tint = when (activeSearchMode) {
                                        SearchGroundingMode.ON -> MaterialTheme.colorScheme.primary
                                        SearchGroundingMode.AUTO -> MaterialTheme.colorScheme.secondary
                                        SearchGroundingMode.OFF -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    }
                                )
                            }
                            IconButton(
                                onClick = { viewModel.startNewConversation() },
                                modifier = Modifier.testTag("top_new_chat_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = strings.newChat
                                )
                            }
                            IconButton(
                                onClick = { showSettingsSheet = true },
                                modifier = Modifier.testTag("playground_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = strings.settingsSheetTitle
                                )
                            }
                        }
                    )
                },
                bottomBar = {
                    ComposerSection(
                        inputText = uiState.inputText,
                        stagedAttachments = uiState.stagedAttachments,
                        voiceRecording = uiState.voiceRecording,
                        streaming = uiState.streaming,
                        showAttachMenu = showAttachMenu,
                        strings = strings,
                        onInputChange = viewModel::updateInputText,
                        onOpenAttachMenu = { showAttachMenu = true },
                        onDismissAttachMenu = { showAttachMenu = false },
                        onPickVisualMedia = {
                            showAttachMenu = false
                            visualMediaPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        onPickDocuments = {
                            showAttachMenu = false
                            documentMediaPicker.launch(
                                arrayOf(
                                    "application/pdf",
                                    "text/*",
                                    "application/json",
                                    "audio/*",
                                    "video/*",
                                    "image/*"
                                )
                            )
                        },
                        onRemoveAttachment = viewModel::removeStagedAttachment,
                        onStartVoiceRecording = requestVoiceRecordAction,
                        onCancelVoiceRecording = viewModel::cancelVoiceRecording,
                        onSendVoiceRecording = viewModel::stopAndSendVoiceMessage,
                        onSend = viewModel::sendMessage,
                        onStop = viewModel::stopGeneration
                    )
                }
            ) { innerPadding ->
                Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    MediaCreationModeBar(
                        isPersian = strings.isPersian,
                        explicitMode = uiState.explicitMediaMode,
                        availableImageModels = uiState.availableImageModels,
                        selectedImageModelId = uiState.selectedImageModelId,
                        aspectRatio = uiState.imageAspectRatio,
                        resolution = uiState.imageResolution,
                        videoDuration = uiState.videoDuration,
                        videoAspectRatio = uiState.videoAspectRatio,
                        musicVocalMode = uiState.musicVocalMode,
                        galleryCount = uiState.generatedGallery.size,
                        lastRoutingBadge = uiState.lastRoutingBadge,
                        isPersonalProfileActive = uiState.isPersonalProfileActive,
                        onSelectMode = viewModel::setExplicitMediaMode,
                        onSelectImageModel = viewModel::selectImageModelId,
                        onSelectAspectRatio = viewModel::setImageAspectRatio,
                        onSelectResolution = viewModel::setImageResolution,
                        onSelectVideoDuration = viewModel::setVideoDuration,
                        onSelectVideoAspectRatio = viewModel::setVideoAspectRatio,
                        onSelectMusicVocalMode = viewModel::setMusicVocalMode,
                        onOpenGallery = { showGallerySheet = true }
                    )
                    uiState.unactivatedMediaNotice?.let { notice ->
                        UnactivatedMediaBackendCard(
                            notice = notice,
                            isPersian = strings.isPersian,
                            onDismiss = viewModel::dismissUnactivatedMediaNotice
                        )
                    }
                    ChatTimelineBody(
                        uiState = uiState,
                        strings = strings,
                        onPickStarterPrompt = viewModel::updateInputText,
                        onCopyText = copyTextAction,
                        onShareText = shareTextAction,
                        onSaveGeneratedImage = { path ->
                            pendingSaveImagePath = path
                            saveGeneratedImageLauncher.launch("gemini_image_${System.currentTimeMillis()}.png")
                        },
                        onShareGeneratedImage = { path ->
                            viewModel.buildShareGeneratedImageIntent(
                                localFilePath = path,
                                chooserTitle = strings.shareResponse
                            )?.let { intent -> runCatching { context.startActivity(intent) } }
                        },
                        onEditGeneratedImage = viewModel::stageGeneratedImageForEditing,
                        onRetry = { viewModel.retryLastTurn() },
                        onSwitchAndRetry = { fallbackId -> viewModel.retryLastTurn(overrideModelId = fallbackId) },
                        onDismissError = viewModel::dismissError,
                        onDismissNotice = viewModel::dismissFirestoreNotice,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (isExpanded) {
            Row(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .width(310.dp)
                        .fillMaxHeight()
                ) {
                    PlaygroundHistoryPane(
                        conversations = uiState.filteredConversations,
                        activeConversationId = uiState.activeConversationId,
                        searchQuery = uiState.historySearchQuery,
                        strings = strings,
                        onSearchChange = viewModel::updateHistorySearchQuery,
                        onNewChat = { viewModel.startNewConversation() },
                        onSelectConversation = viewModel::selectConversation,
                        onRenameConversation = viewModel::renameConversation,
                        onDeleteConversation = viewModel::deleteConversation
                    )
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    mainChatContent()
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.safeDrawing
                    ) {
                        PlaygroundHistoryPane(
                            conversations = uiState.filteredConversations,
                            activeConversationId = uiState.activeConversationId,
                            searchQuery = uiState.historySearchQuery,
                            strings = strings,
                            onSearchChange = viewModel::updateHistorySearchQuery,
                            onNewChat = {
                                viewModel.startNewConversation()
                                scope.launch { drawerState.close() }
                            },
                            onSelectConversation = { conv ->
                                viewModel.selectConversation(conv)
                                scope.launch { drawerState.close() }
                            },
                            onRenameConversation = viewModel::renameConversation,
                            onDeleteConversation = viewModel::deleteConversation
                        )
                    }
                }
            ) {
                mainChatContent()
            }
        }
    }

    val activeModel = uiState.activeModel
    if (showSettingsSheet && activeModel != null) {
        PlaygroundSettingsSheet(
            availableModels = uiState.availableGeminiModels,
            activeModel = activeModel,
            config = uiState.config,
            strings = strings,
            onSelectModel = viewModel::selectModelById,
            onUpdateConfig = viewModel::updateConfig,
            onResetDefaults = viewModel::resetConfigToModelDefaults,
            onDismiss = { showSettingsSheet = false }
        )
    }

    if (showGallerySheet) {
        GeneratedGalleryBottomSheet(
            records = uiState.generatedGallery,
            isPersian = strings.isPersian,
            onDismiss = { showGallerySheet = false },
            onSaveToDevice = { path ->
                pendingSaveImagePath = path
                saveGeneratedImageLauncher.launch("gemini_image_${System.currentTimeMillis()}.png")
            },
            onShare = { path ->
                viewModel.buildShareGeneratedImageIntent(path, strings.shareResponse)
                    ?.let { intent -> runCatching { context.startActivity(intent) } }
            },
            onEditImage = viewModel::stageGeneratedImageForEditing,
            onDelete = viewModel::deleteGalleryImage
        )
    }
}

@Composable
private fun ChatTimelineBody(
    uiState: GeminiPlaygroundUiState,
    strings: PlaygroundStrings,
    onPickStarterPrompt: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onShareText: (String) -> Unit,
    onSaveGeneratedImage: (String) -> Unit,
    onShareGeneratedImage: (String) -> Unit,
    onEditGeneratedImage: (String) -> Unit,
    onRetry: () -> Unit,
    onSwitchAndRetry: (String) -> Unit,
    onDismissError: () -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.messages.size, uiState.streaming.partialText.length) {
        val total = uiState.messages.size + (if (uiState.streaming.isBusy) 1 else 0)
        if (total > 0) {
            listState.scrollToItem(total - 1)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (!uiState.firestoreNotice.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = uiState.firestoreNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismissNotice) {
                        Text(strings.cancelAction)
                    }
                }
            }
        }

        if (uiState.messages.isEmpty() && !uiState.streaming.isBusy && uiState.activeError == null) {
            EmptyPlaygroundWelcome(
                uiState = uiState,
                strings = strings,
                onPickStarterPrompt = onPickStarterPrompt,
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(uiState.messages, key = { it.id.ifBlank { "${it.role}_${it.hashCode()}" } }) { msg ->
                    ChatMessageCard(
                        message = msg,
                        strings = strings,
                        onCopy = onCopyText,
                        onShare = onShareText,
                        onSaveGeneratedImage = onSaveGeneratedImage,
                        onShareGeneratedImage = onShareGeneratedImage,
                        onEditGeneratedImage = onEditGeneratedImage
                    )
                }

                if (uiState.streaming.isBusy) {
                    item(key = "streaming_live_bubble") {
                        StreamingResponseCard(
                            streaming = uiState.streaming,
                            strings = strings,
                            onCopyCode = onCopyText
                        )
                    }
                }

                val err = uiState.activeError
                if (err != null) {
                    item(key = "active_error_card") {
                        GeminiErrorCard(
                            error = err,
                            strings = strings,
                            canRetry = uiState.lastFailedPrompt != null,
                            onRetry = onRetry,
                            onSwitchAndRetry = onSwitchAndRetry,
                            onDismiss = onDismissError
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyPlaygroundWelcome(
    uiState: GeminiPlaygroundUiState,
    strings: PlaygroundStrings,
    onPickStarterPrompt: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = strings.emptyWelcomeTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = strings.emptyWelcomeSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            uiState.activeModel?.let { model ->
                MetricPill(
                    label = "${model.apiModelId} · ${uiState.config.thinkingLevel}",
                    accent = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(6.dp))
            strings.starterPrompts.forEach { prompt ->
                Card(
                    onClick = { onPickStarterPrompt(prompt) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatMessageCard(
    message: ChatMessageDoc,
    strings: PlaygroundStrings,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onSaveGeneratedImage: (String) -> Unit,
    onShareGeneratedImage: (String) -> Unit,
    onEditGeneratedImage: (String) -> Unit
) {
    val isUser = message.role == "user"
    val attachments = remember(message.attachmentsJson) { message.parsedAttachments() }
    val status = remember(message.status) { message.parsedStatus() }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Card(
            modifier = Modifier.widthIn(max = 680.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            ),
            border = BorderStroke(
                1.dp,
                if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MetricPill(
                                label = message.modelId,
                                accent = MaterialTheme.colorScheme.primary
                            )
                            if (message.usedFailover) {
                                MetricPill(
                                    label = strings.failoverBadge,
                                    accent = MaterialTheme.colorScheme.secondary
                                )
                            }
                            if (status == ChatMessageStatus.STOPPED_PARTIAL) {
                                MetricPill(
                                    label = strings.stoppedPartialBadge,
                                    accent = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }

                        Row {
                            IconButton(
                                onClick = { onCopy(message.text) },
                                modifier = Modifier.testTag("copy_msg_${message.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = strings.copyResponse,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { onShare(message.text) },
                                modifier = Modifier.testTag("share_msg_${message.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = strings.shareResponse,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                if (attachments.isNotEmpty()) {
                    val generatedImages = attachments.filter { it.isGeneratedMedia && !it.localFilePath.isNullOrBlank() }
                    val standardAttachments = attachments.filterNot { it.isGeneratedMedia && !it.localFilePath.isNullOrBlank() }
                    if (standardAttachments.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(standardAttachments, key = { it.id }) { att ->
                                PersistedAttachmentBadge(att = att)
                            }
                        }
                    }
                    generatedImages.forEach { genAtt ->
                        GeneratedImageAttachmentCard(
                            attachment = genAtt,
                            isPersian = strings.isPersian,
                            onSaveToDevice = onSaveGeneratedImage,
                            onShare = onShareGeneratedImage,
                            onEditThisImage = onEditGeneratedImage
                        )
                    }
                }

                if (message.text.isNotBlank()) {
                    if (isUser) {
                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        MarkdownContent(
                            markdown = message.text,
                            strings = strings,
                            onCopyCode = onCopy
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingResponseCard(
    streaming: StreamingTurnState,
    strings: PlaygroundStrings,
    onCopyCode: (String) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 680.dp)
            .testTag("streaming_response_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Text(
                    text = strings.phaseLabel(streaming.phase),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                if (streaming.activeModelId.isNotBlank()) {
                    MetricPill(
                        label = streaming.activeModelId,
                        accent = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            if (streaming.partialText.isNotBlank()) {
                MarkdownContent(
                    markdown = streaming.partialText,
                    strings = strings,
                    onCopyCode = onCopyCode
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun GeminiErrorCard(
    error: ClassifiedGeminiError,
    strings: PlaygroundStrings,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onSwitchAndRetry: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gemini_error_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = strings.errorTitle(error.category),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = strings.cancelAction,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            Text(
                text = strings.errorDescription(error.category),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )

            if (error.technicalDetail.isNotBlank()) {
                Text(
                    text = error.technicalDetail,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canRetry && error.retryable) {
                    Button(
                        onClick = onRetry,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("retry_gemini_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(strings.retryButton)
                    }
                }
                if (canRetry && !error.suggestedFallbackModelId.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = { onSwitchAndRetry(error.suggestedFallbackModelId) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("fallback_retry_button")
                    ) {
                        Text(
                            text = strings.switchAndRetryFormat(error.suggestedFallbackModelId),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ComposerSection(
    inputText: String,
    stagedAttachments: List<StagedAttachment>,
    voiceRecording: VoiceRecordingState,
    streaming: StreamingTurnState,
    showAttachMenu: Boolean,
    strings: PlaygroundStrings,
    onInputChange: (String) -> Unit,
    onOpenAttachMenu: () -> Unit,
    onDismissAttachMenu: () -> Unit,
    onPickVisualMedia: () -> Unit,
    onPickDocuments: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onStartVoiceRecording: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onSendVoiceRecording: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (stagedAttachments.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(stagedAttachments, key = { it.meta.id }) { staged ->
                        StagedAttachmentChip(
                            staged = staged,
                            strings = strings,
                            onRemove = { onRemoveAttachment(staged.meta.id) }
                        )
                    }
                }
            }

            if (voiceRecording.isRecording) {
                val mins = voiceRecording.elapsedSeconds / 60
                val secs = voiceRecording.elapsedSeconds % 60
                val timerText = "%02d:%02d".format(mins, secs)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onCancelVoiceRecording,
                        modifier = Modifier.testTag("playground_voice_cancel_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = strings.cancelVoiceRecording,
                            tint = MaterialTheme.colorScheme.error
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(MaterialTheme.colorScheme.error, CircleShape)
                            )
                            Text(
                                text = timerText,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = strings.recordingVoiceLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                LinearProgressIndicator(
                                    progress = { voiceRecording.amplitude.coerceIn(0.08f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp),
                                    color = MaterialTheme.colorScheme.error,
                                    trackColor = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.2f)
                                )
                            }
                        }
                    }

                    FilledIconButton(
                        onClick = onSendVoiceRecording,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("playground_voice_send_button"),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = strings.sendVoiceMessage
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box {
                        IconButton(
                            onClick = onOpenAttachMenu,
                            enabled = !streaming.isBusy,
                            modifier = Modifier.testTag("attach_file_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AttachFile,
                                contentDescription = strings.attachContentDescription
                            )
                        }
                        DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = onDismissAttachMenu
                        ) {
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                                text = { Text(strings.attachPhotosVideos) },
                                onClick = onPickVisualMedia
                            )
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Rounded.Description, contentDescription = null) },
                                text = { Text(strings.attachDocumentsMedia) },
                                onClick = onPickDocuments
                            )
                        }
                    }

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = onInputChange,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("playground_prompt_input"),
                        placeholder = {
                            Text(
                                text = strings.promptPlaceholder,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        maxLines = 5,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background
                        )
                    )

                    if (!streaming.isBusy) {
                        IconButton(
                            onClick = onStartVoiceRecording,
                            modifier = Modifier.testTag("playground_voice_record_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = strings.recordVoiceContentDescription,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (streaming.isBusy) {
                        FilledIconButton(
                            onClick = onStop,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("playground_stop_button"),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = strings.stopContentDescription
                            )
                        }
                    } else {
                        val canSend = inputText.isNotBlank() || stagedAttachments.isNotEmpty()
                        FilledIconButton(
                            onClick = onSend,
                            enabled = canSend,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("playground_send_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = strings.sendContentDescription
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StagedAttachmentChip(
    staged: StagedAttachment,
    strings: PlaygroundStrings,
    onRemove: () -> Unit
) {
    val isInvalid = !staged.canSendInline && staged.uploadState != AttachmentUploadState.UPLOADING
    val statusText = when (staged.uploadState) {
        AttachmentUploadState.READY_INLINE -> strings.statusReadyInline
        AttachmentUploadState.UPLOADING -> "${strings.statusUploading} ${(staged.uploadProgress * 100).toInt()}%"
        AttachmentUploadState.UPLOADED_CLOUD -> strings.statusUploadedCloud
        AttachmentUploadState.TOO_LARGE_FOR_INLINE -> strings.statusTooLarge
        AttachmentUploadState.UNSUPPORTED_MEDIA -> strings.statusUnsupported
        AttachmentUploadState.ERROR -> staged.errorReason ?: strings.statusUnsupported
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isInvalid) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            1.dp,
            if (isInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = modalityAttachmentIcon(staged.meta.modality),
                contentDescription = null,
                tint = if (isInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.widthIn(max = 180.dp)) {
                Text(
                    text = staged.meta.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${staged.meta.mimeType} · ${AttachmentMediaProcessor.formatFileSize(staged.meta.sizeBytes)} · $statusText",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isInvalid) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("remove_attachment_${staged.meta.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = strings.removeAttachment,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun PersistedAttachmentBadge(att: ChatAttachmentMeta) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = modalityAttachmentIcon(att.modality),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Column(modifier = Modifier.widthIn(max = 160.dp)) {
                Text(
                    text = att.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${att.mimeType} · ${AttachmentMediaProcessor.formatFileSize(att.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!att.storagePath.isNullOrBlank()) {
                Icon(
                    imageVector = Icons.Rounded.CloudDone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

private fun modalityAttachmentIcon(modality: Modality) = when (modality) {
    Modality.IMAGE -> Icons.Rounded.Image
    Modality.VIDEO -> Icons.Rounded.VideoFile
    Modality.AUDIO -> Icons.Rounded.AudioFile
    Modality.DOCUMENT, Modality.TEXT, Modality.TOOL_CALL -> Icons.Rounded.Description
}
