package com.example.ui.phase4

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.profile.DirectnessLevel
import com.example.data.profile.MemoryCategory
import com.example.data.profile.MemoryConflictWarning
import com.example.data.profile.OptInMemoryItem
import com.example.data.profile.PersonalProfile
import com.example.data.profile.PersonalProfileRepository
import com.example.data.profile.PreferredResponseLanguage
import com.example.data.profile.ResponseDetailLevel
import com.example.data.profile.ResponseToneStyle
import com.example.data.profile.TechnicalDepthLevel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PersonalProfileScreen(
    userId: String,
    isPersian: Boolean,
    repository: PersonalProfileRepository,
    onNavigateBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var profile by remember { mutableStateOf(PersonalProfile()) }
    var memories by remember { mutableStateOf<List<OptInMemoryItem>>(emptyList()) }

    var newMemoryText by remember { mutableStateOf("") }
    var newMemoryCategory by remember { mutableStateOf(MemoryCategory.GENERAL) }
    var conflictWarnings by remember { mutableStateOf<List<MemoryConflictWarning>>(emptyList()) }
    var editingMemory by remember { mutableStateOf<OptInMemoryItem?>(null) }
    var editMemoryText by remember { mutableStateOf("") }
    var editMemoryCategory by remember { mutableStateOf(MemoryCategory.GENERAL) }

    LaunchedEffect(userId) {
        val loaded = repository.loadForUser(userId)
        profile = loaded.profile
        memories = loaded.memories
    }

    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isPersian) "پروفایل من و شناخت شخصی من" else "My AI Profile & Memory",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("profile_back_btn")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                val saved = repository.saveProfile(userId, profile)
                                profile = saved.profile
                                snackbarHostState.showSnackbar(
                                    if (isPersian) "پروفایل شخصی با موفقیت ذخیره شد (روی مکالمات جدید اعمال می‌شود)"
                                    else "Personal profile saved (applies to new conversations)"
                                )
                            }
                        },
                        modifier = Modifier.testTag("save_personal_profile_action")
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = "Save Profile")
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
            item {
                Spacer(Modifier.height(4.dp))
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (isPersian) "اعمال پروفایل روی مکالمات جدید و Gemini Live" else "Apply Profile to New Chats & Live",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isPersian) {
                                    "با غیرفعال کردن، اطلاعات شما پاک نمی‌شود؛ فقط به مدل ارسال نخواهد شد. پیام‌های قبلی تغییر نمی‌کنند."
                                } else {
                                    "Turning this off preserves all data while pausing injection. Past chat messages are never altered."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = profile.enabled,
                            onCheckedChange = { checked ->
                                profile = profile.copy(enabled = checked)
                                scope.launch { repository.setMasterEnabled(userId, checked) }
                            },
                            modifier = Modifier.testTag("profile_master_switch")
                        )
                    }
                }
            }

            // Section 1: General Info
            item {
                ProfileSectionCard(title = if (isPersian) "۱. اطلاعات عمومی" else "1. General Info") {
                    OutlinedTextField(
                        value = profile.preferredName,
                        onValueChange = { profile = profile.copy(preferredName = it) },
                        label = { Text(if (isPersian) "نام یا نام دلخواه" else "Preferred Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("profile_name_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = profile.ageRange,
                            onValueChange = { profile = profile.copy(ageRange = it) },
                            label = { Text(if (isPersian) "سن یا بازه سنی" else "Age / Range") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = profile.primaryLanguage,
                            onValueChange = { profile = profile.copy(primaryLanguage = it) },
                            label = { Text(if (isPersian) "زبان اصلی" else "Primary Language") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = profile.country,
                            onValueChange = { profile = profile.copy(country = it) },
                            label = { Text(if (isPersian) "کشور" else "Country") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = profile.city,
                            onValueChange = { profile = profile.copy(city = it) },
                            label = { Text(if (isPersian) "شهر" else "City") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = profile.otherLanguages,
                        onValueChange = { profile = profile.copy(otherLanguages = it) },
                        label = { Text(if (isPersian) "سایر زبان‌ها" else "Other Languages") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Section 2: Professional Info
            item {
                ProfileSectionCard(title = if (isPersian) "۲. اطلاعات حرفه‌ای و تخصصی" else "2. Professional Info") {
                    OutlinedTextField(
                        value = profile.occupation,
                        onValueChange = { profile = profile.copy(occupation = it) },
                        label = { Text(if (isPersian) "شغل یا نقش اصلی" else "Occupation / Role") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("profile_occupation_input")
                    )
                    OutlinedTextField(
                        value = profile.specialties,
                        onValueChange = { profile = profile.copy(specialties = it) },
                        label = { Text(if (isPersian) "تخصص‌ها" else "Specialties") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = profile.experienceSummary,
                        onValueChange = { profile = profile.copy(experienceSummary = it) },
                        label = { Text(if (isPersian) "سابقه کاری (خلاصه)" else "Work Experience") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = profile.skills,
                        onValueChange = { profile = profile.copy(skills = it) },
                        label = { Text(if (isPersian) "مهارت‌ها" else "Skills") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = profile.currentProjects,
                        onValueChange = { profile = profile.copy(currentProjects = it) },
                        label = { Text(if (isPersian) "پروژه‌های فعلی" else "Current Projects") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = profile.focusDomains,
                        onValueChange = { profile = profile.copy(focusDomains = it) },
                        label = { Text(if (isPersian) "حوزه‌های مورد علاقه کاری" else "Focus Domains") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = profile.careerGoals,
                        onValueChange = { profile = profile.copy(careerGoals = it) },
                        label = { Text(if (isPersian) "اهداف کاری و یادگیری" else "Career & Learning Goals") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Section 3: Personal Interests
            item {
                ProfileSectionCard(title = if (isPersian) "۳. علایق شخصی" else "3. Personal Interests") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PersonalProfile.DEFAULT_INTEREST_OPTIONS.forEach { (en, fa) ->
                            val selected = en in profile.selectedInterests
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val updated = if (selected) {
                                        profile.selectedInterests - en
                                    } else {
                                        profile.selectedInterests + en
                                    }
                                    profile = profile.copy(selectedInterests = updated)
                                },
                                label = { Text(if (isPersian) fa else en) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = profile.customInterests,
                        onValueChange = { profile = profile.copy(customInterests = it) },
                        label = { Text(if (isPersian) "علایق دلخواه (با ویرگول جدا کنید)" else "Custom Interests (comma-separated)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Section 4: Response Style
            item {
                ProfileSectionCard(title = if (isPersian) "۴. سبک پاسخ‌دهی دلخواه" else "4. Preferred Response Style") {
                    Text(if (isPersian) "میزان جزئیات:" else "Detail Level:", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ResponseDetailLevel.entries.forEach { level ->
                            val lbl = when (level) {
                                ResponseDetailLevel.CONCISE -> if (isPersian) "مختصر" else "Concise"
                                ResponseDetailLevel.BALANCED -> if (isPersian) "متعادل" else "Balanced"
                                ResponseDetailLevel.DETAILED -> if (isPersian) "جامع و دقیق" else "Detailed"
                            }
                            FilterChip(
                                selected = profile.detailLevel == level,
                                onClick = { profile = profile.copy(detailLevel = level) },
                                label = { Text(lbl) }
                            )
                        }
                    }

                    Text(if (isPersian) "لحن:" else "Tone:", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ResponseToneStyle.entries.forEach { t ->
                            val lbl = when (t) {
                                ResponseToneStyle.FORMAL -> if (isPersian) "رسمی" else "Formal"
                                ResponseToneStyle.FRIENDLY -> if (isPersian) "دوستانه" else "Friendly"
                                ResponseToneStyle.NEUTRAL -> if (isPersian) "خنثی" else "Neutral"
                            }
                            FilterChip(
                                selected = profile.tone == t,
                                onClick = { profile = profile.copy(tone = t) },
                                label = { Text(lbl) }
                            )
                        }
                    }

                    Text(if (isPersian) "سطح فنی و صراحت:" else "Technical Depth & Directness:", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TechnicalDepthLevel.entries.forEach { depth ->
                            val lbl = when (depth) {
                                TechnicalDepthLevel.GENERAL -> if (isPersian) "عمومی" else "General"
                                TechnicalDepthLevel.INTERMEDIATE -> if (isPersian) "میانی" else "Intermediate"
                                TechnicalDepthLevel.EXPERT -> if (isPersian) "تخصصی" else "Expert"
                            }
                            FilterChip(
                                selected = profile.technicalDepth == depth,
                                onClick = { profile = profile.copy(technicalDepth = depth) },
                                label = { Text(lbl) }
                            )
                        }
                        DirectnessLevel.entries.forEach { dir ->
                            val lbl = when (dir) {
                                DirectnessLevel.GENTLE -> if (isPersian) "ملایم" else "Gentle"
                                DirectnessLevel.DIRECT -> if (isPersian) "صریح" else "Direct"
                                DirectnessLevel.CRITICAL -> if (isPersian) "انتقادی و دقیق" else "Critical"
                            }
                            FilterChip(
                                selected = profile.directnessLevel == dir,
                                onClick = { profile = profile.copy(directnessLevel = dir) },
                                label = { Text(lbl) }
                            )
                        }
                    }

                    Text(if (isPersian) "زبان پاسخ:" else "Response Language:", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PreferredResponseLanguage.entries.forEach { lang ->
                            val lbl = when (lang) {
                                PreferredResponseLanguage.AUTO -> if (isPersian) "خودکار" else "Auto"
                                PreferredResponseLanguage.PERSIAN -> if (isPersian) "فارسی" else "Persian"
                                PreferredResponseLanguage.ENGLISH -> if (isPersian) "انگلیسی" else "English"
                            }
                            FilterChip(
                                selected = profile.responseLanguage == lang,
                                onClick = { profile = profile.copy(responseLanguage = lang) },
                                label = { Text(lbl) }
                            )
                        }
                    }

                    ProfileToggleRow(
                        label = if (isPersian) "استفاده از مثال‌های کاربردی" else "Include practical examples",
                        checked = profile.useExamples,
                        onCheckedChange = { profile = profile.copy(useExamples = it) }
                    )
                    ProfileToggleRow(
                        label = if (isPersian) "استفاده از جدول برای مقایسه‌ها" else "Use comparison tables",
                        checked = profile.useTables,
                        onCheckedChange = { profile = profile.copy(useTables = it) }
                    )
                    ProfileToggleRow(
                        label = if (isPersian) "حفظ اصطلاحات فنی انگلیسی در متن فارسی" else "Keep English technical terms in Persian",
                        checked = profile.keepEnglishTechnicalTerms,
                        onCheckedChange = { profile = profile.copy(keepEnglishTechnicalTerms = it) }
                    )
                }
            }

            // Section 5: Free-form Personal Instruction
            item {
                ProfileSectionCard(title = if (isPersian) "۵. دستورالعمل شخصی آزاد" else "5. Personal Custom Instruction") {
                    OutlinedTextField(
                        value = profile.customInstruction,
                        onValueChange = { profile = profile.copy(customInstruction = it.take(800)) },
                        label = {
                            Text(
                                if (isPersian) "دوست دارم دستیار چگونه با من رفتار کند؟"
                                else "How would you like the assistant to behave with you?"
                            )
                        },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth().testTag("profile_custom_instruction_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val saved = repository.saveProfile(userId, profile)
                                    profile = saved.profile
                                    snackbarHostState.showSnackbar(
                                        if (isPersian) "پروفایل شخصی ذخیره شد" else "Personal profile saved"
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("save_profile_bottom_btn")
                        ) {
                            Icon(Icons.Outlined.Save, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (isPersian) "ذخیره پروفایل" else "Save Profile")
                        }
                        OutlinedButton(
                            onClick = {
                                val reset = PersonalProfile(enabled = profile.enabled)
                                profile = reset
                                scope.launch {
                                    repository.saveProfile(userId, reset)
                                    snackbarHostState.showSnackbar(
                                        if (isPersian) "فیلدهای پروفایل پاک شدند" else "Profile fields cleared"
                                    )
                                }
                            },
                            modifier = Modifier.testTag("clear_profile_btn")
                        ) {
                            Text(if (isPersian) "پاک‌سازی" else "Clear")
                        }
                    }
                }
            }

            // Section 6: Opt-In Explicit Memory
            item {
                ProfileSectionCard(title = if (isPersian) "۶. حافظه انتخابی (Opt-In Memory)" else "6. Opt-In Memory") {
                    Text(
                        text = if (isPersian) {
                            "هیچ اطلاعاتی بدون تأیید صریح شما ذخیره نمی‌شود. موارد دارای رمز یا کلید API نیز به‌صورت خودکار مسدود می‌شوند."
                        } else {
                            "Nothing is stored without your explicit confirmation. Secrets, passwords, and API keys are automatically blocked."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MemoryCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = newMemoryCategory == cat,
                                onClick = { newMemoryCategory = cat },
                                label = { Text(if (isPersian) cat.labelFa else cat.labelEn) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = newMemoryText,
                        onValueChange = { text ->
                            newMemoryText = text
                            conflictWarnings = repository.detectConflicts(text, memories)
                        },
                        label = { Text(if (isPersian) "افزودن نکته حافظه (با تأیید شما)" else "Add approved memory item") },
                        modifier = Modifier.fillMaxWidth().testTag("new_memory_input")
                    )

                    if (conflictWarnings.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (isPersian) conflictWarnings.first().reasonFa else conflictWarnings.first().reasonEn,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "«${conflictWarnings.first().existingItem.content}»",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                repository.addApprovedMemory(userId, newMemoryText, newMemoryCategory)
                                    .onSuccess {
                                        newMemoryText = ""
                                        conflictWarnings = emptyList()
                                        memories = repository.loadForUser(userId).memories
                                        snackbarHostState.showSnackbar(
                                            if (isPersian) "مورد جدید با تأیید شما به حافظه اضافه شد" else "Approved memory added"
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.localizedMessage ?: "Cannot add memory")
                                    }
                            }
                        },
                        enabled = newMemoryText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("add_memory_btn")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (isPersian) "تأیید و افزودن به حافظه" else "Confirm & Add Memory")
                    }
                }
            }

            items(memories, key = { it.id }) { item ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = if (isPersian) item.category.labelFa else item.category.labelEn,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = dateFormatter.format(Date(item.createdAtMillis)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(item.content, style = MaterialTheme.typography.bodyMedium)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            IconButton(onClick = {
                                editingMemory = item
                                editMemoryText = item.content
                                editMemoryCategory = item.category
                            }) {
                                Icon(Icons.Outlined.Edit, contentDescription = "Edit memory")
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    repository.deleteMemory(userId, item.id)
                                    memories = repository.loadForUser(userId).memories
                                }
                            }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Delete memory")
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    val editing = editingMemory
    if (editing != null) {
        AlertDialog(
            onDismissRequest = { editingMemory = null },
            title = { Text(if (isPersian) "ویرایش حافظه" else "Edit Memory") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editMemoryText,
                        onValueChange = { editMemoryText = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        repository.updateMemory(userId, editing.id, editMemoryText, editMemoryCategory)
                            .onSuccess {
                                memories = repository.loadForUser(userId).memories
                                editingMemory = null
                            }
                            .onFailure { err ->
                                snackbarHostState.showSnackbar(err.localizedMessage ?: "Update failed")
                            }
                    }
                }) {
                    Text(if (isPersian) "ذخیره" else "Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingMemory = null }) {
                    Text(if (isPersian) "انصراف" else "Cancel")
                }
            }
        )
    }
}

@Composable
private fun ProfileSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            content()
        }
    }
}

@Composable
private fun ProfileToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
