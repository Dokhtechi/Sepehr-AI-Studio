package com.example.ui.phase4

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.takeout.ConnectedGoogleAccountRecord
import com.example.data.takeout.GoogleAccountsRepository
import com.example.data.takeout.ImportedGeminiConversation
import com.example.data.takeout.ImportedHistoryRepository
import com.example.data.takeout.TakeoutDuplicatePolicy
import com.example.data.takeout.TakeoutImportReport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsAndTakeoutScreen(
    activeUid: String,
    activeDisplayName: String,
    activeEmail: String,
    isPersian: Boolean,
    initialTab: Int = 0,
    accountsRepository: GoogleAccountsRepository,
    importedHistoryRepository: ImportedHistoryRepository,
    onSwitchGoogleAccount: () -> Unit,
    onContinueInPlayground: (seedPrompt: String) -> Unit,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val connectedAccounts by accountsRepository.accounts.collectAsStateWithLifecycle()
    val importedConversations by importedHistoryRepository.conversations.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var duplicatePolicy by remember { mutableStateOf(TakeoutDuplicatePolicy.SKIP_DUPLICATES) }
    var sourceAccountOverride by remember { mutableStateOf(activeEmail) }
    var isImporting by remember { mutableStateOf(false) }
    var lastReport by remember { mutableStateOf<TakeoutImportReport?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedAccountFilter by remember { mutableStateOf<String?>(null) }
    var viewingConversation by remember { mutableStateOf<ImportedGeminiConversation?>(null) }

    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    LaunchedEffect(activeUid) {
        accountsRepository.loadAll()
        importedHistoryRepository.loadForUser(activeUid)
    }

    val takeoutPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isImporting = true
            val fileName = resolveDisplayName(context, uri) ?: "takeout_gemini.zip"
            val result = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    importedHistoryRepository.importFromStream(
                        userId = activeUid,
                        inputStream = stream,
                        sourceFileName = fileName,
                        fallbackAccountEmail = sourceAccountOverride.ifBlank { activeEmail },
                        duplicatePolicy = duplicatePolicy
                    ).getOrThrow()
                } ?: throw IllegalStateException("Unable to open selected file.")
            }
            result.onSuccess { report ->
                lastReport = report
                selectedTab = 1
                snackbarHostState.showSnackbar(
                    if (isPersian) {
                        "واردسازی انجام شد: ${report.importedConversations} مکالمه جدید · ${report.skippedDuplicateConversations} تکراری رد شد"
                    } else {
                        "Imported ${report.importedConversations} chats · ${report.skippedDuplicateConversations} duplicates skipped"
                    }
                )
            }.onFailure { err ->
                snackbarHostState.showSnackbar(err.localizedMessage ?: "Takeout import failed")
            }
            isImporting = false
        }
    }

    val accountEmailsInHistory = remember(importedConversations) {
        importedConversations.map { it.sourceAccountEmail }.filter { it.isNotBlank() }.distinct()
    }
    val filteredHistory = remember(importedConversations, searchQuery, selectedAccountFilter) {
        val q = searchQuery.trim().lowercase()
        importedConversations.filter { conv ->
            val matchesAcc = selectedAccountFilter == null || conv.sourceAccountEmail == selectedAccountFilter
            val matchesQ = q.isEmpty() ||
                conv.title.lowercase().contains(q) ||
                conv.sourceAccountEmail.lowercase().contains(q) ||
                conv.turns.any { it.text.lowercase().contains(q) }
            matchesAcc && matchesQ
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isPersian) "حساب‌های Google و تاریخچه Gemini" else "Google Accounts & Gemini History",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("accounts_takeout_back_btn")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(if (isPersian) "حساب‌ها و Takeout" else "Accounts & Import") },
                    modifier = Modifier.testTag("tab_google_accounts")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        Text(
                            if (isPersian) "تاریخچه واردشده (${importedConversations.size})"
                            else "Imported (${importedConversations.size})"
                        )
                    },
                    modifier = Modifier.testTag("tab_imported_history")
                )
            }

            if (selectedTab == 0) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Spacer(Modifier.height(8.dp))
                        // Active Google Account Card
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Outlined.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activeDisplayName.ifBlank { activeEmail },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(activeEmail, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primary
                                    ) {
                                        Text(
                                            text = if (isPersian) "فعال" else "Active",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = if (isPersian) {
                                        "ایزوله‌سازی کامل داده: تمام چت‌ها، پروفایل، حافظه و تاریخچه واردشده فقط به UID همین حساب متصل است و هرگز با حساب دیگر ادغام نمی‌شود."
                                    } else {
                                        "Strict UID isolation: chats, profile, memory, and imported history stay isolated per Google account."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = onSwitchGoogleAccount,
                                    modifier = Modifier.fillMaxWidth().testTag("switch_google_account_btn")
                                ) {
                                    Icon(Icons.Outlined.SwapHoriz, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isPersian) "افزودن یا جابه‌جایی حساب Google (رسمی)" else "Add or Switch Google Account")
                                }
                            }
                        }
                    }

                    if (connectedAccounts.isNotEmpty()) {
                        item {
                            Text(
                                text = if (isPersian) "حساب‌های متصل‌شده روی این دستگاه" else "Connected Accounts on This Device",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        items(connectedAccounts, key = { it.uid }) { acc: ConnectedGoogleAccountRecord ->
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(acc.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(acc.email, style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            text = if (isPersian) {
                                                "آخرین همگام‌سازی: ${dateFormatter.format(Date(acc.lastSyncMillis))}"
                                            } else {
                                                "Last sync: ${dateFormatter.format(Date(acc.lastSyncMillis))}"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (acc.uid != activeUid) {
                                        IconButton(onClick = {
                                            scope.launch { accountsRepository.removeAccountMetadata(acc.uid) }
                                        }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Remove account metadata")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Official Google Takeout Import Card
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Outlined.FolderZip, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = if (isPersian) "واردسازی رسمی تاریخچه Gemini از Google Takeout" else "Official Google Takeout Gemini Import",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = if (isPersian) {
                                        "گوگل API عمومی برای خواندن مستقیم چت‌های gemini.google.com ارائه نکرده است و این برنامه به هیچ وجه از کوکی یا روش‌های غیررسمی استفاده نمی‌کند. تنها روش رسمی، خروجی گرفتن از Google Takeout (بخش My Activity → Gemini Apps) و وارد کردن فایل ZIP، JSON یا HTML در این بخش است."
                                    } else {
                                        "Google does not expose a public API to read consumer gemini.google.com chats (no cookies or scraping are ever used). Export My Activity → Gemini Apps from Google Takeout and import the official ZIP, JSON, or HTML archive here."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://takeout.google.com")))
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Takeout")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://support.google.com/gemini/answer/16920332"))
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (isPersian) "راهنمای رسمی" else "Official Guide")
                                    }
                                }

                                OutlinedTextField(
                                    value = sourceAccountOverride,
                                    onValueChange = { sourceAccountOverride = it },
                                    label = { Text(if (isPersian) "برچسب ایمیل حساب مبدأ (در صورت نبود در فایل)" else "Source Account Email Tag") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = duplicatePolicy == TakeoutDuplicatePolicy.SKIP_DUPLICATES,
                                        onClick = { duplicatePolicy = TakeoutDuplicatePolicy.SKIP_DUPLICATES },
                                        label = { Text(if (isPersian) "رد کردن تکراری‌ها" else "Skip Duplicates") }
                                    )
                                    FilterChip(
                                        selected = duplicatePolicy == TakeoutDuplicatePolicy.MERGE_NEW_TURNS,
                                        onClick = { duplicatePolicy = TakeoutDuplicatePolicy.MERGE_NEW_TURNS },
                                        label = { Text(if (isPersian) "ادغام پیام‌های جدید" else "Merge New Turns") }
                                    )
                                }

                                Button(
                                    onClick = { takeoutPickerLauncher.launch(arrayOf("*/*")) },
                                    enabled = !isImporting,
                                    modifier = Modifier.fillMaxWidth().testTag("import_takeout_file_btn")
                                ) {
                                    if (isImporting) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                    } else {
                                        Icon(Icons.Outlined.FolderZip, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(if (isPersian) "انتخاب فایل Google Takeout (ZIP / JSON / HTML)" else "Select Google Takeout (ZIP / JSON / HTML)")
                                }

                                lastReport?.let { rep ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                                    ) {
                                        Text(
                                            text = if (isPersian) {
                                                "قالب: ${rep.sourceFormat}\nواردشده: ${rep.importedConversations} مکالمه · ردشده (تکراری): ${rep.skippedDuplicateConversations} · پیوست‌ها: ${rep.extractedAttachments} · موارد ناسالم ردشده: ${rep.malformedEntriesCount}"
                                            } else {
                                                "Format: ${rep.sourceFormat}\nImported: ${rep.importedConversations} · Duplicates skipped: ${rep.skippedDuplicateConversations} · Attachments: ${rep.extractedAttachments} · Malformed skipped: ${rep.malformedEntriesCount}"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(Modifier.height(24.dp)) }
                }
            } else {
                // TAB 2: Imported Gemini History Browser
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(if (isPersian) "جستجو در تاریخچه واردشده از Gemini..." else "Search imported Gemini history...") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("imported_history_search_input")
                    )

                    if (accountEmailsInHistory.size > 1) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedAccountFilter == null,
                                onClick = { selectedAccountFilter = null },
                                label = { Text(if (isPersian) "همه حساب‌ها" else "All Accounts") }
                            )
                            accountEmailsInHistory.forEach { email ->
                                FilterChip(
                                    selected = selectedAccountFilter == email,
                                    onClick = { selectedAccountFilter = email },
                                    label = { Text(email) }
                                )
                            }
                        }
                    }

                    if (filteredHistory.isEmpty()) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(36.dp))
                                Text(
                                    text = if (isPersian) {
                                        "هنوز مکالمه‌ای از Google Takeout وارد نشده است."
                                    } else {
                                        "No Gemini conversations imported from Google Takeout yet."
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filteredHistory, key = { it.id }) { conv ->
                                Card(
                                    onClick = { viewingConversation = conv },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth().testTag("imported_conv_card")
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    text = if (isPersian) "تاریخچه واردشده" else "Imported History",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                            Text(
                                                text = dateFormatter.format(Date(conv.lastMessageAtMillis)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = conv.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${conv.sourceAccountEmail.ifBlank { "Google Takeout" }} · ${conv.turns.size} ${if (isPersian) "پیام" else "turns"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    val seed = importedHistoryRepository.buildContinuationSeedPrompt(conv, isPersian)
                                                    onContinueInPlayground(seed)
                                                },
                                                modifier = Modifier.testTag("continue_imported_chat_btn")
                                            ) {
                                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(if (isPersian) "ادامه در مدل فعلی اپ" else "Continue in Current Model")
                                            }
                                            IconButton(onClick = {
                                                scope.launch { importedHistoryRepository.deleteImportedConversation(activeUid, conv.id) }
                                            }) {
                                                Icon(Icons.Outlined.Delete, contentDescription = "Delete imported conversation")
                                            }
                                        }
                                    }
                                }
                            }
                            item { Spacer(Modifier.height(24.dp)) }
                        }
                    }
                }
            }
        }
    }

    // Read-Only Imported Conversation Viewer Sheet
    val viewing = viewingConversation
    if (viewing != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { viewingConversation = null }, sheetState = sheetState) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = if (isPersian) "تاریخچه واردشده (فقط‌خواندنی)" else "Imported History (Read-Only)",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Button(onClick = {
                        val seed = importedHistoryRepository.buildContinuationSeedPrompt(viewing, isPersian)
                        viewingConversation = null
                        onContinueInPlayground(seed)
                    }) {
                        Text(if (isPersian) "ادامه در چت جدید" else "Continue in New Chat")
                    }
                }
                Text(viewing.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(viewing.turns, key = { it.id }) { turn ->
                        val isUser = turn.role == "user"
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isUser) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            )
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = (if (isUser) (if (isPersian) "شما" else "You") else "Gemini") +
                                        if (turn.timestampIso.isNotBlank()) " · ${turn.timestampIso.take(19)}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(turn.text, style = MaterialTheme.typography.bodySmall)
                                if (turn.attachments.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        turn.attachments.forEach { att ->
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.size(12.dp))
                                                    Spacer(Modifier.width(3.dp))
                                                    Text(att.fileName, style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun resolveDisplayName(context: android.content.Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
