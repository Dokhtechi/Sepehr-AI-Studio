package com.example.ui.phase4

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.backup.AppBackupManager
import com.example.data.backup.BackupCrypto
import com.example.data.backup.BackupHistoryEntry
import com.example.data.backup.BackupInspectionSummary
import com.example.data.backup.RestoreMode
import com.example.data.backup.RestoreResultReport
import com.example.data.preferences.StudioPreferencesStore
import com.example.domain.model.AutoBackupSchedule
import com.example.domain.model.StudioSettings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BackupRestoreScreen(
    userId: String,
    isPersian: Boolean,
    backupManager: AppBackupManager,
    preferencesStore: StudioPreferencesStore,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by preferencesStore.settingsFlow.collectAsStateWithLifecycle(initialValue = StudioSettings())
    val history by backupManager.history.collectAsStateWithLifecycle()

    var localDataSizeBytes by remember { mutableLongStateOf(0L) }
    var encryptBackup by remember { mutableStateOf(true) }
    var backupPassphrase by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }

    // Restore inspection state
    var pendingRestoreBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingNeedsPassphrase by remember { mutableStateOf(false) }
    var restorePassphrase by remember { mutableStateOf("") }
    var inspectedSummary by remember { mutableStateOf<BackupInspectionSummary?>(null) }
    var selectedRestoreMode by remember { mutableStateOf(RestoreMode.MERGE_DEDUP) }
    var lastRestoreReport by remember { mutableStateOf<RestoreResultReport?>(null) }

    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    LaunchedEffect(userId) {
        backupManager.loadHistory(userId)
        localDataSizeBytes = backupManager.computeLocalDataSizeBytes(userId)
    }

    val createBackupDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            val pass = if (encryptBackup) backupPassphrase else null
            val ext = if (encryptBackup) "aistudiobak" else "zip"
            val name = "ai_studio_backup_${System.currentTimeMillis()}.$ext"
            backupManager.exportBackupToSafUri(context, userId, uri, name, pass)
                .onSuccess { entry ->
                    preferencesStore.setLastBackupMillis(entry.createdAtMillis)
                    localDataSizeBytes = backupManager.computeLocalDataSizeBytes(userId)
                    snackbarHostState.showSnackbar(
                        if (isPersian) "بکاپ با موفقیت ذخیره شد (${formatBytes(entry.sizeBytes)})"
                        else "Backup saved successfully (${formatBytes(entry.sizeBytes)})"
                    )
                }
                .onFailure { err ->
                    snackbarHostState.showSnackbar(err.localizedMessage ?: "Backup failed")
                }
            isBusy = false
        }
    }

    val openRestoreDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                snackbarHostState.showSnackbar(
                    if (isPersian) "خواندن فایل بکاپ ممکن نشد." else "Unable to read selected backup file."
                )
                isBusy = false
                return@launch
            }
            pendingRestoreBytes = bytes
            restorePassphrase = ""
            if (BackupCrypto.isEncryptedContainer(bytes)) {
                pendingNeedsPassphrase = true
                inspectedSummary = null
            } else {
                pendingNeedsPassphrase = false
                backupManager.inspectBackupBytes(bytes, null)
                    .onSuccess { inspectedSummary = it }
                    .onFailure { err ->
                        pendingRestoreBytes = null
                        snackbarHostState.showSnackbar(err.localizedMessage ?: "Invalid or corrupted backup file")
                    }
            }
            isBusy = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isPersian) "پشتیبان‌گیری و بازیابی اطلاعات" else "Backup & Restore",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("backup_back_btn")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Summary status card
            item {
                Spacer(Modifier.height(4.dp))
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = if (isPersian) "بکاپ نسخه استاندارد بدون ذخیره کلید API و توکن" else "Versioned Backup · Zero Secrets Stored",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = if (isPersian) {
                                "حجم داده‌های محلی فعلی: ${formatBytes(localDataSizeBytes)}"
                            } else {
                                "Current local data size: ${formatBytes(localDataSizeBytes)}"
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = if (settings.lastBackupMillis > 0L) {
                                val dt = dateFormatter.format(Date(settings.lastBackupMillis))
                                if (isPersian) "آخرین بکاپ موفق: $dt" else "Last successful backup: $dt"
                            } else {
                                if (isPersian) "هنوز بکاپی ثبت نشده است." else "No backup created yet."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Section 1: Local Backup (Device / SD Card via SAF + Optional AES-256-GCM Encryption)
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = if (isPersian) "۱. پشتیبان‌گیری محلی (حافظه گوشی / SD Card)" else "1. Local Backup (Phone / SD Card)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = if (isPersian) {
                                "شامل تمام چت‌ها، پیام‌ها، جلسات و فایل‌های صوتی، تصاویر تولیدشده، تنظیمات، مدل‌های برگزیده، پروفایل شخصی، حافظه و تاریخچه واردشده از Gemini (با چک‌سام SHA-256)."
                            } else {
                                "Includes chats, messages, audio sessions & files, generated images, settings, favorites, personal profile, memory, and imported Gemini history (SHA-256 verified)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(
                                    text = if (isPersian) "رمزنگاری AES-256-GCM با رمز عبور" else "AES-256-GCM Passphrase Encryption",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Switch(
                                checked = encryptBackup,
                                onCheckedChange = { encryptBackup = it },
                                modifier = Modifier.testTag("backup_encrypt_switch")
                            )
                        }

                        Text(
                            text = if (encryptBackup) {
                                if (isPersian) {
                                    "فرمت فایل خروجی: .aistudiobak (کانتینر رمزنگاری‌شده AES-256-GCM شامل آرشیو ZIP استاندارد)"
                                } else {
                                    "Output format: .aistudiobak (AES-256-GCM encrypted container wrapping a standard ZIP)"
                                }
                            } else {
                                if (isPersian) {
                                    "فرمت فایل خروجی: .zip (آرشیو ZIP استاندارد بدون رمزنگاری)"
                                } else {
                                    "Output format: .zip (Standard unencrypted ZIP archive)"
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("backup_format_hint")
                        )

                        if (encryptBackup) {
                            OutlinedTextField(
                                value = backupPassphrase,
                                onValueChange = { backupPassphrase = it },
                                label = { Text(if (isPersian) "رمز عبور فایل بکاپ (حداقل ۶ کاراکتر)" else "Backup Passphrase (min 6 chars)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("backup_passphrase_input")
                            )
                        }

                        val canCreate = !isBusy && (!encryptBackup || backupPassphrase.length >= 6)

                        Button(
                            onClick = {
                                val ext = if (encryptBackup) "aistudiobak" else "zip"
                                createBackupDocLauncher.launch("ai_studio_backup_${System.currentTimeMillis()}.$ext")
                            },
                            enabled = canCreate,
                            modifier = Modifier.fillMaxWidth().testTag("export_backup_saf_btn")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            } else {
                                Icon(Icons.Outlined.SaveAlt, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (isPersian) "انتخاب مسیر و ذخیره فایل بکاپ (گوشی / SD)" else "Choose Folder & Save Backup File")
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    val pass = if (encryptBackup) backupPassphrase else null
                                    backupManager.saveLocalBackupFile(userId, pass)
                                        .onSuccess { entry ->
                                            preferencesStore.setLastBackupMillis(entry.createdAtMillis)
                                            snackbarHostState.showSnackbar(
                                                if (isPersian) "بکاپ سریع داخلی ذخیره شد (${formatBytes(entry.sizeBytes)})"
                                                else "Quick local backup saved (${formatBytes(entry.sizeBytes)})"
                                            )
                                        }
                                        .onFailure { err ->
                                            snackbarHostState.showSnackbar(err.localizedMessage ?: "Backup failed")
                                        }
                                    isBusy = false
                                }
                            },
                            enabled = canCreate,
                            modifier = Modifier.fillMaxWidth().testTag("quick_local_backup_btn")
                        ) {
                            Text(if (isPersian) "ایجاد بکاپ سریع در حافظه داخلی برنامه" else "Create Quick Internal Backup")
                        }

                        Text(
                            text = if (isPersian) "زمان‌بندی بکاپ خودکار محلی:" else "Auto-Backup Schedule:",
                            style = MaterialTheme.typography.labelMedium
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AutoBackupSchedule.entries.forEach { sched ->
                                val label = when (sched) {
                                    AutoBackupSchedule.OFF -> if (isPersian) "خاموش" else "Off"
                                    AutoBackupSchedule.DAILY -> if (isPersian) "روزانه" else "Daily"
                                    AutoBackupSchedule.WEEKLY -> if (isPersian) "هفتگی" else "Weekly"
                                    AutoBackupSchedule.MONTHLY -> if (isPersian) "ماهانه" else "Monthly"
                                }
                                FilterChip(
                                    selected = settings.autoBackupSchedule == sched,
                                    onClick = { scope.launch { preferencesStore.setAutoBackupSchedule(sched) } },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }

            // Section 2: Cloud Backup (Honest Firebase Storage disabled status)
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Text(
                                text = if (isPersian) "۲. پشتیبان‌گیری ابری (Firebase Storage)" else "2. Cloud Backup (Firebase Storage)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = if (isPersian) {
                                "وضعیت: هنوز فعال نشده است. برای جلوگیری از هزینه‌های ناخواسته، فضای Firebase Storage تا تأیید رسمی شما فعال نمی‌شود. پس از تأیید، بکاپ‌های ابری به‌صورت جداگانه برای UID حساب شما ذخیره و بازیابی می‌شوند."
                            } else {
                                "Status: Not yet enabled. Firebase Storage is kept disabled until your explicit billing approval. Once approved, backups are isolated per user UID."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Section 3: Restore from Local File (or transferred file from another phone)
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = if (isPersian) "۳. بازیابی از فایل بکاپ (گوشی فعلی یا گوشی قبلی)" else "3. Restore from Backup File",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = if (isPersian) {
                                "فایل‌های رمزنگاری‌شده (.aistudiobak) و فایل‌های استاندارد (.zip) بدون نیاز به تغییر نام پشتیبانی می‌شوند. پیش از هر تغییری، ساختار فایل و چک‌سام SHA-256 بررسی شده و نسخه ایمنی Rollback ذخیره می‌گردد."
                            } else {
                                "Both encrypted (.aistudiobak) and standard (.zip) backups are natively supported with SHA-256 verification and automatic pre-restore rollback."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text(
                            text = if (isPersian) "حالت بازیابی (پیش‌فرض امن: ادغام بدون تکرار — MERGE_DEDUP):" else "Restore Mode (Safe Default: MERGE_DEDUP):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RestoreMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = selectedRestoreMode == mode,
                                    onClick = { selectedRestoreMode = mode },
                                    modifier = Modifier.testTag("restore_mode_${mode.name.lowercase()}"),
                                    label = { Text(restoreModeLabel(mode, isPersian)) }
                                )
                            }
                        }
                        Text(
                            text = restoreModeDescription(selectedRestoreMode, isPersian),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = { openRestoreDocLauncher.launch(arrayOf("*/*")) },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth().testTag("pick_restore_file_btn")
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (isPersian) "انتخاب فایل بکاپ (.aistudiobak یا .zip)" else "Select Backup File (.aistudiobak or .zip)")
                        }

                        lastRestoreReport?.let { rep ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = if (isPersian) {
                                        "نتیجه آخرین بازیابی (${rep.mode.name}): ${rep.restoredChats} گفتگو · ${rep.restoredMessages} پیام · ${rep.restoredAudioSessions} جلسه صوتی · ${rep.restoredMediaFiles} فایل رسانه · ${rep.restoredImportedChats} تاریخچه واردشده"
                                    } else {
                                        "Last restore (${rep.mode.name}): ${rep.restoredChats} chats · ${rep.restoredMessages} messages · ${rep.restoredAudioSessions} audio sessions · ${rep.restoredMediaFiles} media · ${rep.restoredImportedChats} imported"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Section 4: Backup History
            if (history.isNotEmpty()) {
                item {
                    Text(
                        text = if (isPersian) "تاریخچه بکاپ‌ها (${history.size})" else "Backup History (${history.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(history, key = { it.id }) { entry: BackupHistoryEntry ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(entry.fileName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "${dateFormatter.format(Date(entry.createdAtMillis))} · ${formatBytes(entry.sizeBytes)} · ${if (entry.encrypted) "AES-256" else "ZIP"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (isPersian) {
                                        "${entry.chatsCount} گفتگو · ${entry.mediaCount} رسانه · ${entry.locationLabel}"
                                    } else {
                                        "${entry.chatsCount} chats · ${entry.mediaCount} media · ${entry.locationLabel}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (entry.localFilePath != null && File(entry.localFilePath).exists()) {
                                IconButton(onClick = {
                                    scope.launch {
                                        val bytes = withContext(Dispatchers.IO) { File(entry.localFilePath).readBytes() }
                                        pendingRestoreBytes = bytes
                                        restorePassphrase = ""
                                        if (BackupCrypto.isEncryptedContainer(bytes)) {
                                            pendingNeedsPassphrase = true
                                            inspectedSummary = null
                                        } else {
                                            pendingNeedsPassphrase = false
                                            backupManager.inspectBackupBytes(bytes, null)
                                                .onSuccess { inspectedSummary = it }
                                                .onFailure { snackbarHostState.showSnackbar(it.localizedMessage ?: "Corrupted backup") }
                                        }
                                    }
                                }) {
                                    Icon(Icons.Outlined.Restore, contentDescription = "Restore")
                                }
                            }
                            IconButton(onClick = {
                                scope.launch { backupManager.deleteLocalBackupEntry(userId, entry.id) }
                            }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Delete backup")
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // Passphrase prompt dialog for encrypted backups
    if (pendingRestoreBytes != null && pendingNeedsPassphrase && inspectedSummary == null) {
        AlertDialog(
            onDismissRequest = {
                pendingRestoreBytes = null
                pendingNeedsPassphrase = false
            },
            title = { Text(if (isPersian) "رمز فایل بکاپ رمزنگاری‌شده" else "Encrypted Backup Passphrase") },
            text = {
                OutlinedTextField(
                    value = restorePassphrase,
                    onValueChange = { restorePassphrase = it },
                    label = { Text(if (isPersian) "رمز عبور را وارد کنید" else "Enter passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val bytes = pendingRestoreBytes ?: return@TextButton
                    scope.launch {
                        backupManager.inspectBackupBytes(bytes, restorePassphrase)
                            .onSuccess { summary ->
                                inspectedSummary = summary
                                pendingNeedsPassphrase = false
                            }
                            .onFailure { err ->
                                snackbarHostState.showSnackbar(
                                    err.localizedMessage
                                        ?: if (isPersian) "رمز عبور نادرست است یا فایل آسیب دیده." else "Wrong passphrase or tampered archive."
                                )
                            }
                    }
                }) {
                    Text(if (isPersian) "بررسی و رمزگشایی" else "Decrypt & Inspect")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingRestoreBytes = null
                    pendingNeedsPassphrase = false
                }) {
                    Text(if (isPersian) "انصراف" else "Cancel")
                }
            }
        )
    }

    // Validated Backup Inspection & Restore Scope Dialog
    val summary = inspectedSummary
    if (summary != null && pendingRestoreBytes != null) {
        AlertDialog(
            onDismissRequest = {
                inspectedSummary = null
                pendingRestoreBytes = null
            },
            title = {
                Text(if (isPersian) "تأیید و انتخاب حالت بازیابی" else "Confirm Restore Mode")
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isPersian) {
                            "امضای SHA-256 تأیید شد ✓\nفرمت: ${if (summary.encrypted) ".aistudiobak (رمزنگاری AES-256)" else ".zip (استاندارد)"}\nتاریخ بکاپ: ${dateFormatter.format(Date(summary.manifest.createdAtMillis))}\n" +
                                "محتوا: ${summary.manifest.chatsCount} گفتگو (${summary.manifest.messagesCount} پیام) · ${summary.manifest.audioSessionsCount} جلسه صوتی · ${summary.manifest.mediaFilesCount} فایل رسانه · ${summary.manifest.memoriesCount} حافظه · ${summary.manifest.importedChatsCount} تاریخچه Gemini"
                        } else {
                            "SHA-256 Integrity Verified ✓\nFormat: ${if (summary.encrypted) ".aistudiobak (AES-256)" else ".zip (Standard)"}\nDate: ${dateFormatter.format(Date(summary.manifest.createdAtMillis))}\n" +
                                "Contents: ${summary.manifest.chatsCount} chats (${summary.manifest.messagesCount} msgs) · ${summary.manifest.audioSessionsCount} audio sessions · ${summary.manifest.mediaFilesCount} media · ${summary.manifest.memoriesCount} memories · ${summary.manifest.importedChatsCount} imported"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RestoreMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedRestoreMode == mode,
                                onClick = { selectedRestoreMode = mode },
                                modifier = Modifier.testTag("dialog_restore_mode_${mode.name.lowercase()}"),
                                label = { Text(restoreModeLabel(mode, isPersian)) }
                            )
                        }
                    }
                    Text(
                        text = restoreModeDescription(selectedRestoreMode, isPersian),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val bytes = pendingRestoreBytes ?: return@Button
                    val pass = if (summary.encrypted) restorePassphrase else null
                    scope.launch {
                        isBusy = true
                        inspectedSummary = null
                        pendingRestoreBytes = null
                        backupManager.restoreFromBackupBytes(userId, bytes, selectedRestoreMode, pass)
                            .onSuccess { report ->
                                lastRestoreReport = report
                                localDataSizeBytes = backupManager.computeLocalDataSizeBytes(userId)
                                snackbarHostState.showSnackbar(
                                    if (isPersian) "بازیابی با موفقیت انجام شد (بکاپ ایمنی پیش از بازیابی نیز ذخیره شد)"
                                    else "Restore completed (pre-restore safety rollback saved)"
                                )
                            }
                            .onFailure { err ->
                                snackbarHostState.showSnackbar(err.localizedMessage ?: "Restore failed")
                            }
                        isBusy = false
                    }
                }) {
                    Text(if (isPersian) "اجرای بازیابی" else "Restore Now")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    inspectedSummary = null
                    pendingRestoreBytes = null
                }) {
                    Text(if (isPersian) "انصراف" else "Cancel")
                }
            }
        )
    }
}

private fun restoreModeLabel(mode: RestoreMode, isPersian: Boolean): String = when (mode) {
    RestoreMode.MERGE_DEDUP -> if (isPersian) "ادغام بدون تکرار (MERGE_DEDUP)" else "Merge (MERGE_DEDUP)"
    RestoreMode.REPLACE_ALL -> if (isPersian) "جایگزینی کامل (REPLACE_ALL)" else "Replace All"
    RestoreMode.CHATS_ONLY -> if (isPersian) "فقط چت‌ها" else "Chats Only"
    RestoreMode.MEDIA_ONLY -> if (isPersian) "فقط فایل‌ها و صوت" else "Media & Audio"
    RestoreMode.SETTINGS_PROFILE_ONLY -> if (isPersian) "تنظیمات و پروفایل" else "Settings & Profile"
}

private fun restoreModeDescription(mode: RestoreMode, isPersian: Boolean): String = when (mode) {
    RestoreMode.MERGE_DEDUP -> if (isPersian) {
        "حالت امن پیش‌فرض: داده‌های فعلی حفظ می‌شوند و موارد بکاپ بدون ایجاد تکراری یا خطای بازنویسی اضافه می‌گردند."
    } else {
        "Safe default: keeps existing items intact and merges missing chats, favorites, audio sessions, and files without duplicates."
    }
    RestoreMode.REPLACE_ALL -> if (isPersian) {
        "داده‌های فعلی حساب با محتوای بکاپ جایگزین می‌شوند (نسخه ایمنی Rollback پیش از اجرا ذخیره می‌شود)."
    } else {
        "Replaces current account data with the backup contents (pre-restore rollback snapshot saved first)."
    }
    RestoreMode.CHATS_ONLY -> if (isPersian) {
        "فقط گفتگوهای چت و تاریخچه واردشده Gemini بدون تکرار ادغام می‌شوند."
    } else {
        "Merges chat conversations and imported Gemini history only."
    }
    RestoreMode.MEDIA_ONLY -> if (isPersian) {
        "فقط فایل‌های تصویری، فایل‌های صوتی ذخیره شده و جلسات صوتی بازیابی می‌شوند."
    } else {
        "Restores generated images, saved audio files, and audio session history."
    }
    RestoreMode.SETTINGS_PROFILE_ONLY -> if (isPersian) {
        "فقط تنظیمات برنامه، مدل‌های برگزیده، ترجیحات صدا و پروفایل شخصی بازیابی می‌شوند."
    } else {
        "Restores app settings, favorite models, voice preferences, and Personal AI Profile."
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    return String.format(Locale.US, "%.2f MB", kb / 1024.0)
}
