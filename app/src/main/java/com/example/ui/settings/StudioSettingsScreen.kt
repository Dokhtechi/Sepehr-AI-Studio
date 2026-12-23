package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.firebase.appCheckConfiguredStatus
import com.example.data.registry.RegistryState
import com.example.data.telemetry.ApiUsageMonitor
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.StudioSettings
import com.example.ui.components.MetricPill
import com.example.ui.hub.HubTransientEvent
import com.example.ui.hub.ModelHubViewModel
import com.example.ui.i18n.LocalStudioStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.google.firebase.auth.FirebaseUser

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioSettingsScreen(
    settings: StudioSettings,
    currentUser: FirebaseUser,
    hubViewModel: ModelHubViewModel,
    usageMonitor: ApiUsageMonitor,
    onUpdateTheme: (AppThemeMode) -> Unit,
    onUpdateLanguage: (AppLanguage) -> Unit,
    onSaveRegistryUrl: (String) -> Unit,
    onSignOut: () -> Unit,
    onOpenPersonalProfile: () -> Unit = {},
    onOpenBackupRestore: () -> Unit = {},
    onOpenAccountsAndTakeout: () -> Unit = {},
    onNavigateBack: () -> Unit
) {
    val strings = LocalStudioStrings.current
    val hubState by hubViewModel.uiState.collectAsStateWithLifecycle()
    val usageSnapshot by usageMonitor.snapshot.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var registryUrlInput by remember(settings.customRegistryUrl) {
        mutableStateOf(settings.customRegistryUrl)
    }

    LaunchedEffect(hubState.transientEvent) {
        val event = hubState.transientEvent ?: return@LaunchedEffect
        val message = when (event) {
            HubTransientEvent.RegistryRefreshed -> strings.registryRefreshSuccess
            HubTransientEvent.RegistryReset -> strings.registryResetSuccess
            is HubTransientEvent.RegistryRefreshFailed -> event.detail
            else -> null
        }
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            hubViewModel.consumeTransientEvent()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.backContentDescription
                        )
                    }
                },
                title = {
                    Text(
                        text = strings.settingsTitle,
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Phase 4 Dedicated Management Hub (Profile, Backup/Restore, Accounts & Gemini History)
                item(key = "phase4_hub") {
                    SettingsSectionCard(
                        title = if (strings.isPersian) "شخصی‌سازی، پشتیبان‌گیری و تاریخچه Gemini" else "Profile, Backup & Gemini History"
                    ) {
                        OutlinedButton(
                            onClick = onOpenPersonalProfile,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("open_personal_profile_button")
                        ) {
                            Icon(Icons.Rounded.Psychology, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = if (strings.isPersian) "پروفایل من و شناخت شخصی من (حافظه انتخابی)" else "My AI Profile & Opt-In Memory",
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onOpenBackupRestore,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("open_backup_restore_button")
                        ) {
                            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = if (strings.isPersian) "پشتیبان‌گیری و بازیابی اطلاعات (رمزنگاری‌شده)" else "Backup & Restore (Encrypted)",
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onOpenAccountsAndTakeout,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("open_accounts_takeout_button")
                        ) {
                            Icon(Icons.Rounded.ManageAccounts, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = if (strings.isPersian) "حساب‌های Google و تاریخچه Gemini (Takeout)" else "Google Accounts & Gemini History (Takeout)",
                                maxLines = 1
                            )
                        }
                    }
                }

                // Theme
                item(key = "theme") {
                    SettingsSectionCard(title = strings.settingsAppearance) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                AppThemeMode.DARK to strings.themeDark,
                                AppThemeMode.LIGHT to strings.themeLight,
                                AppThemeMode.SYSTEM to strings.themeSystem
                            ).forEach { (mode, label) ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { onUpdateTheme(mode) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("theme_${mode.name.lowercase()}"),
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }

                // Language & RTL/LTR
                item(key = "language") {
                    SettingsSectionCard(title = strings.settingsLanguage) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = settings.language == AppLanguage.PERSIAN,
                                onClick = { onUpdateLanguage(AppLanguage.PERSIAN) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("lang_persian"),
                                label = { Text(strings.languagePersian) }
                            )
                            FilterChip(
                                selected = settings.language == AppLanguage.ENGLISH,
                                onClick = { onUpdateLanguage(AppLanguage.ENGLISH) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("lang_english"),
                                label = { Text(strings.languageEnglish) }
                            )
                        }
                    }
                }

                // Updatable Model Registry
                item(key = "registry") {
                    val snapshot = (hubState.registryState as? RegistryState.Ready)?.snapshot
                    SettingsSectionCard(title = strings.settingsRegistrySection) {
                        if (snapshot != null) {
                            Text(
                                text = "${strings.registrySourceLabel}: ${strings.registrySourceLabel(snapshot.source)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${strings.registryVersionLabel}: ${snapshot.catalogVersion}  ·  ${strings.registryUpdatedAtLabel}: ${snapshot.updatedAt}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        OutlinedTextField(
                            value = registryUrlInput,
                            onValueChange = { registryUrlInput = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("registry_url_input"),
                            label = { Text(strings.registryUrlHint) },
                            placeholder = { Text("https://example.com/model_registry.json") },
                            singleLine = true
                        )

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    onSaveRegistryUrl(registryUrlInput)
                                    hubViewModel.refreshRegistryFromUrl(registryUrlInput)
                                },
                                enabled = !hubState.isRefreshingRegistry && registryUrlInput.isNotBlank(),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("refresh_registry_button")
                            ) {
                                if (hubState.isRefreshingRegistry) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(Modifier.size(6.dp))
                                Text(strings.registryRefreshButton, maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = {
                                    hubViewModel.resetRegistryToBundled()
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("reset_registry_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(strings.registryResetButton, maxLines = 1)
                            }
                        }
                    }
                }

                // Real-Time API Usage Monitor
                item(key = "usage_monitor") {
                    SettingsSectionCard(title = strings.settingsUsageMonitorSection) {
                        UsageMetricRow(
                            label = strings.usageStandardRequestsLabel,
                            value = usageSnapshot.standardGeminiRequests.toString()
                        )
                        UsageMetricRow(
                            label = strings.usageSearchGroundingLabel,
                            value = usageSnapshot.searchGroundingRequests.toString()
                        )
                        UsageMetricRow(
                            label = strings.usageHttp429Label,
                            value = usageSnapshot.http429Errors.toString()
                        )
                        if (usageSnapshot.searchQuotaExhaustedEvents > 0L) {
                            UsageMetricRow(
                                label = strings.usageSearchQuotaHitsLabel,
                                value = usageSnapshot.searchQuotaExhaustedEvents.toString()
                            )
                        }
                        UsageMetricRow(
                            label = strings.usageLastModelLabel,
                            value = usageSnapshot.lastModelId.ifBlank { "—" }
                        )

                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = strings.usageApiTokensLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (usageSnapshot.hasApiReportedTokens) {
                                "In: ${usageSnapshot.reportedPromptTokens} · Out: ${usageSnapshot.reportedOutputTokens} · Total: ${usageSnapshot.reportedTotalTokens}"
                            } else {
                                strings.usageTokensNotReported
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = if (usageSnapshot.hasApiReportedTokens) JetBrainsMonoFontFamily else MaterialTheme.typography.bodySmall.fontFamily
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        if (usageSnapshot.requestsByModel.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = usageSnapshot.requestsByModel.entries
                                    .sortedByDescending { it.value }
                                    .joinToString("  ·  ") { "${it.key}: ${it.value}" },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = strings.usageBillingStatusLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = strings.usageBillingConsoleNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { usageMonitor.reset() },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("reset_usage_monitor_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(strings.usageResetButton)
                        }
                    }
                }

                // Infrastructure & Security Status
                item(key = "infrastructure") {
                    SettingsSectionCard(title = strings.settingsInfrastructureSection) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = strings.firebaseAiLogicStatus,
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        MetricPill(
                            label = if (appCheckConfiguredStatus) {
                                "Firebase App Check: ${strings.appCheckActive}"
                            } else {
                                "Firebase App Check: ${strings.appCheckPending}"
                            },
                            accent = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = strings.firestoreSyncActive,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = strings.quotaPolicyLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Account & Sign Out
                item(key = "account") {
                    SettingsSectionCard(title = strings.settingsAccountSection) {
                        Text(
                            text = "${strings.signedInAs}: ${currentUser.displayName ?: currentUser.email ?: currentUser.uid}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (!currentUser.email.isNullOrBlank()) {
                            Text(
                                text = currentUser.email.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onSignOut,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(strings.signOut)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun UsageMetricRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
