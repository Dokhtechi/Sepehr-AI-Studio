package com.example.ui.phase4

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.media.ExplicitMediaCreationMode
import com.example.data.media.GeneratedImageRecord
import com.example.data.media.ImageAspectRatioOption
import com.example.data.media.ImageResolutionOption
import com.example.data.media.MediaBackendJobStatus
import com.example.data.media.MusicVocalMode
import com.example.data.media.VideoAspectRatioOption
import com.example.data.media.VideoDurationOption
import com.example.domain.model.ChatAttachmentMeta
import com.example.domain.model.ModelSpec
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MediaCreationModeBar(
    isPersian: Boolean,
    explicitMode: ExplicitMediaCreationMode,
    availableImageModels: List<ModelSpec>,
    selectedImageModelId: String,
    aspectRatio: ImageAspectRatioOption,
    resolution: ImageResolutionOption,
    videoDuration: VideoDurationOption,
    videoAspectRatio: VideoAspectRatioOption,
    musicVocalMode: MusicVocalMode,
    galleryCount: Int,
    lastRoutingBadge: String?,
    isPersonalProfileActive: Boolean,
    onSelectMode: (ExplicitMediaCreationMode) -> Unit,
    onSelectImageModel: (String) -> Unit,
    onSelectAspectRatio: (ImageAspectRatioOption) -> Unit,
    onSelectResolution: (ImageResolutionOption) -> Unit,
    onSelectVideoDuration: (VideoDurationOption) -> Unit,
    onSelectVideoAspectRatio: (VideoAspectRatioOption) -> Unit,
    onSelectMusicVocalMode: (MusicVocalMode) -> Unit,
    onOpenGallery: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = explicitMode == ExplicitMediaCreationMode.AUTO,
                onClick = { onSelectMode(ExplicitMediaCreationMode.AUTO) },
                label = { Text(if (isPersian) "خودکار (هوشمند)" else "Auto") },
                leadingIcon = {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("media_mode_auto")
            )
            FilterChip(
                selected = explicitMode == ExplicitMediaCreationMode.IMAGE,
                onClick = { onSelectMode(ExplicitMediaCreationMode.IMAGE) },
                label = { Text(if (isPersian) "تولید تصویر" else "Image") },
                leadingIcon = {
                    Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("media_mode_image")
            )
            FilterChip(
                selected = explicitMode == ExplicitMediaCreationMode.VIDEO,
                onClick = { onSelectMode(ExplicitMediaCreationMode.VIDEO) },
                label = { Text(if (isPersian) "ویدیو (Veo)" else "Video") },
                leadingIcon = {
                    Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("media_mode_video")
            )
            FilterChip(
                selected = explicitMode == ExplicitMediaCreationMode.MUSIC,
                onClick = { onSelectMode(ExplicitMediaCreationMode.MUSIC) },
                label = { Text(if (isPersian) "موسیقی (Lyria)" else "Music") },
                leadingIcon = {
                    Icon(Icons.Outlined.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("media_mode_music")
            )
            FilterChip(
                selected = explicitMode == ExplicitMediaCreationMode.SPEECH,
                onClick = { onSelectMode(ExplicitMediaCreationMode.SPEECH) },
                label = { Text(if (isPersian) "گفتار و صوت" else "Speech") },
                leadingIcon = {
                    Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("media_mode_speech")
            )
            if (galleryCount > 0) {
                AssistChip(
                    onClick = onOpenGallery,
                    label = {
                        Text(if (isPersian) "گالری ($galleryCount)" else "Gallery ($galleryCount)")
                    },
                    leadingIcon = {
                        Icon(Icons.Outlined.Collections, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("open_generated_gallery_button")
                )
            }
        }

        // Compact status badges (routing badge + personal profile active indicator)
        if (!lastRoutingBadge.isNullOrBlank() || isPersonalProfileActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!lastRoutingBadge.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = if (isPersian) "مسیر: $lastRoutingBadge" else "Route: $lastRoutingBadge",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                if (isPersonalProfileActive) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = if (isPersian) "پروفایل شخصی فعال" else "Personal Profile ON",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        // Contextual controls when an explicit Media Creation mode is selected
        when (explicitMode) {
            ExplicitMediaCreationMode.IMAGE -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            availableImageModels.forEach { model ->
                                FilterChip(
                                    selected = model.apiModelId == selectedImageModelId,
                                    onClick = { onSelectImageModel(model.apiModelId) },
                                    label = { Text(model.localizedName(isPersian), maxLines = 1) }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ImageAspectRatioOption.entries.forEach { ratio ->
                                FilterChip(
                                    selected = aspectRatio == ratio,
                                    onClick = { onSelectAspectRatio(ratio) },
                                    label = { Text(ratio.wireLabel) }
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            ImageResolutionOption.entries.forEach { res ->
                                FilterChip(
                                    selected = resolution == res,
                                    onClick = { onSelectResolution(res) },
                                    label = { Text(res.wireLabel) }
                                )
                            }
                        }
                        Text(
                            text = if (isPersian) {
                                "هشدار هزینه: تولید و ویرایش تصویر با مدل‌های Nano Banana در Firebase AI Logic نیازمند پلن Blaze است."
                            } else {
                                "Billing notice: Native image generation/editing with Nano Banana requires Firebase Blaze billing."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }

            ExplicitMediaCreationMode.VIDEO -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VideoDurationOption.entries.forEach { dur ->
                                FilterChip(
                                    selected = videoDuration == dur,
                                    onClick = { onSelectVideoDuration(dur) },
                                    label = { Text("${dur.seconds}s") }
                                )
                            }
                            VideoAspectRatioOption.entries.forEach { ratio ->
                                FilterChip(
                                    selected = videoAspectRatio == ratio,
                                    onClick = { onSelectVideoAspectRatio(ratio) },
                                    label = { Text(ratio.wireLabel) }
                                )
                            }
                        }
                        Text(
                            text = if (isPersian) {
                                "وضعیت Veo 3.1: هنوز فعال نشده — نیازمند Backend اختصاصی Vertex AI و تأیید Billing (خروجی ساختگی تولید نمی‌شود)."
                            } else {
                                "Veo 3.1 status: Not enabled yet — requires Vertex AI backend proxy & billing approval (no fake output)."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            ExplicitMediaCreationMode.MUSIC -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = musicVocalMode == MusicVocalMode.INSTRUMENTAL,
                                onClick = { onSelectMusicVocalMode(MusicVocalMode.INSTRUMENTAL) },
                                label = { Text(if (isPersian) "بی‌کلام" else "Instrumental") }
                            )
                            FilterChip(
                                selected = musicVocalMode == MusicVocalMode.WITH_LYRICS,
                                onClick = { onSelectMusicVocalMode(MusicVocalMode.WITH_LYRICS) },
                                label = { Text(if (isPersian) "باکلام" else "With Vocals") }
                            )
                        }
                        Text(
                            text = if (isPersian) {
                                "وضعیت Lyria 3: هنوز فعال نشده — نیازمند Backend اختصاصی Vertex AI و تأیید Billing (پرامپت نمایشی تولید نمی‌شود)."
                            } else {
                                "Lyria 3 status: Not enabled yet — requires Vertex AI backend proxy & billing approval (no fake prompt)."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            ExplicitMediaCreationMode.SPEECH -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = if (isPersian) {
                            "متن موردنظر را ارسال کنید تا مستقیماً با مدل رسمی TTS در استودیو صوت تولید شود."
                        } else {
                            "Send your text to synthesize speech directly in TTS Studio."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            ExplicitMediaCreationMode.AUTO -> Unit
        }
    }
}

@Composable
fun GeneratedImageAttachmentCard(
    attachment: ChatAttachmentMeta,
    isPersian: Boolean,
    onSaveToDevice: (String) -> Unit,
    onShare: (String) -> Unit,
    onEditThisImage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val filePath = attachment.localFilePath ?: return
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = filePath) {
        value = withContext(Dispatchers.IO) {
            val f = File(filePath)
            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("generated_image_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!attachment.routingBadge.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                ) {
                    Text(
                        text = attachment.routingBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = attachment.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 360.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isPersian) "فایل تصویر روی این دستگاه یافت نشد" else "Local image file unavailable on this device",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onSaveToDevice(filePath) },
                    modifier = Modifier.weight(1f).testTag("save_generated_image_btn"),
                    contentPadding = ButtonDefaults.ContentPadding
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPersian) "ذخیره" else "Save", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onShare(filePath) },
                    modifier = Modifier.weight(1f).testTag("share_generated_image_btn"),
                    contentPadding = ButtonDefaults.ContentPadding
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPersian) "اشتراک" else "Share", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onEditThisImage(filePath) },
                    modifier = Modifier.weight(1f).testTag("edit_generated_image_btn"),
                    contentPadding = ButtonDefaults.ContentPadding
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPersian) "ویرایش" else "Edit", maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun UnactivatedMediaBackendCard(
    notice: MediaBackendJobStatus,
    isPersian: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("unactivated_media_backend_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Text(
                        text = if (isPersian) notice.titleFa else notice.titleEn,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss")
                }
            }
            Text(
                text = if (isPersian) notice.explanationFa else notice.explanationEn,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            val reqs = if (isPersian) notice.requirementsFa else notice.requirementsEn
            reqs.forEach { req ->
                Text(
                    text = "• $req",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeneratedGalleryBottomSheet(
    records: List<GeneratedImageRecord>,
    isPersian: Boolean,
    onDismiss: () -> Unit,
    onSaveToDevice: (String) -> Unit,
    onShare: (String) -> Unit,
    onEditImage: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (isPersian) "گالری تصاویر تولیدشده (${records.size})" else "Generated Images Gallery (${records.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (records.isEmpty()) {
                Text(
                    text = if (isPersian) "هنوز تصویری تولید نشده است." else "No images generated yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(records, key = { it.id }) { rec ->
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = rec.prompt,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${rec.modelId} · ${rec.aspectRatio} · ${rec.resolution}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { onSaveToDevice(rec.localFilePath) }) {
                                        Text(if (isPersian) "ذخیره" else "Save")
                                    }
                                    TextButton(onClick = { onShare(rec.localFilePath) }) {
                                        Text(if (isPersian) "اشتراک" else "Share")
                                    }
                                    TextButton(onClick = {
                                        onEditImage(rec.localFilePath)
                                        onDismiss()
                                    }) {
                                        Text(if (isPersian) "ویرایش" else "Edit")
                                    }
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = { onDelete(rec.id) }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Delete")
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
