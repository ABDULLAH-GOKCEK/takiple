package com.yazili.cocuktakip.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.yazili.cocuktakip.model.DailyRoutineConfig
import com.yazili.cocuktakip.model.ScheduleMode
import com.yazili.cocuktakip.model.SchoolClassEntry
import com.yazili.cocuktakip.model.WeeklyDaySchedule
import com.yazili.cocuktakip.ui.theme.AmberGold
import com.yazili.cocuktakip.ui.theme.BorderSubtle
import com.yazili.cocuktakip.ui.theme.MutedText
import com.yazili.cocuktakip.ui.theme.NavyPrimary
import com.yazili.cocuktakip.ui.theme.SafeGreen
import com.yazili.cocuktakip.ui.theme.TealSecondary
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import android.util.Base64
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatTime(timestamp: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale("tr", "TR"))
    return sdf.format(Date(timestamp))
}

@Composable
fun AutoSizeText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxFontSize: TextUnit = 14.sp,
    minFontSize: TextUnit = 7.sp,
    stepSp: Float = 0.5f,
    fontWeight: FontWeight? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    maxLines: Int = 1
) {
    var fontSize by remember(text, maxFontSize, minFontSize, maxLines) { mutableStateOf(maxFontSize) }
    var readyToDraw by remember(text, maxFontSize, minFontSize, maxLines) { mutableStateOf(false) }

    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        lineHeight = if (maxLines > 1) (fontSize.value + 2f).sp else TextUnit.Unspecified,
        fontWeight = fontWeight,
        letterSpacing = letterSpacing,
        textAlign = textAlign,
        maxLines = maxLines,
        softWrap = maxLines > 1,
        overflow = TextOverflow.Clip,
        modifier = modifier.drawWithContent {
            if (readyToDraw) drawContent()
        },
        onTextLayout = { result ->
            val overflowed = result.didOverflowWidth || result.didOverflowHeight
            if (overflowed && fontSize.value > minFontSize.value) {
                val next = (fontSize.value - stepSp).coerceAtLeast(minFontSize.value)
                fontSize = next.sp
            } else {
                readyToDraw = true
            }
        }
    )
}

@Composable
fun StatusPill(
    text: String,
    bgColor: Color,
    textColor: Color = Color.White,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .wrapContentWidth(unbounded = false)
            .background(bgColor, RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null) {
    Column(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFF64748B))
        }
    }
}

/**
 * Seçilen galeri/kamera görselini küçültüp (max 160px) sıkıştırılmış JPEG Base64 data URI'sine çevirir;
 * ayrıca yerel önizleme kopyasını günceller (v3.8.0 ortak profil paylaşımı için kota dostu).
 */
fun savePickedAvatarToInternalFile(context: Context, sourceUri: Uri, prefix: String = "avatar"): String {
    return runCatching {
        val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input, null, optsBounds)
        }
        val maxSide = maxOf(optsBounds.outWidth, optsBounds.outHeight).coerceAtLeast(1)
        val sampleSize = (maxSide / 160).coerceAtLeast(1)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input, null, opts)
        } ?: return@runCatching sourceUri.toString()

        val scale = (160f / maxOf(decoded.width, decoded.height).coerceAtLeast(1)).coerceAtMost(1f)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(32),
                (decoded.height * scale).toInt().coerceAtLeast(32),
                true
            ).also { if (it !== decoded) decoded.recycle() }
        } else {
            decoded
        }

        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 72, baos)
        val bytes = baos.toByteArray()
        runCatching {
            val dir = File(context.filesDir, "avatars").apply { mkdirs() }
            val outFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { it.write(bytes) }
        }
        scaled.recycle()
        "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }.getOrDefault(sourceUri.toString())
}

/**
 * Emoji veya galeri/selfie fotoğrafını dairesel profil rozeti olarak gösterir.
 */
@Composable
fun ProfileAvatarView(
    emoji: String,
    imageUri: String,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
    backgroundColor: Color = Color(0xFFE0F2FE),
    borderColor: Color = TealSecondary
) {
    val context = LocalContext.current
    var loadedBitmap by remember(imageUri) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(imageUri) {
        loadedBitmap = if (imageUri.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val bmp: Bitmap? = if (imageUri.startsWith("data:image", ignoreCase = true)) {
                        val commaIdx = imageUri.indexOf(',')
                        if (commaIdx > 0) {
                            val b64 = imageUri.substring(commaIdx + 1)
                            val raw = Base64.decode(b64, Base64.DEFAULT)
                            BitmapFactory.decodeByteArray(raw, 0, raw.size)
                        } else null
                    } else {
                        val uri = Uri.parse(imageUri)
                        if (uri.scheme == "file" && uri.path != null) {
                            BitmapFactory.decodeFile(uri.path)
                        } else {
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                BitmapFactory.decodeStream(stream)
                            }
                        }
                    }
                    bmp?.asImageBitmap()
                }.getOrNull()
            }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(1.5.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        val img = loadedBitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = "Profil Görseli",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = emoji.ifBlank { "👤" },
                fontSize = (size.value * 0.52f).sp
            )
        }
    }
}

val PRESET_PROFILE_EMOJIS = listOf(
    "🧒", "👧", "👦", "🧑", "👩", "👨", "🦸", "🤖",
    "🦁", "🐼", "🦊", "🦉", "🚀", "🌟", "🎓", "🛡️"
)

/**
 * Hem veliler hem çocuklar için emoji, galeri fotoğrafı veya kamera selfie seçimi.
 */
@Composable
fun ProfileAvatarPickerDialog(
    title: String,
    currentEmoji: String,
    currentImageUri: String,
    onSave: (emoji: String, imageUri: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedEmoji by remember(currentEmoji) { mutableStateOf(currentEmoji.ifBlank { "🧒" }) }
    var selectedImageUri by remember(currentImageUri) { mutableStateOf(currentImageUri) }
    var pendingCamUri by remember { mutableStateOf<Uri?>(null) }
    var statusMsg by remember { mutableStateOf("") }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            selectedImageUri = savePickedAvatarToInternalFile(context, uri, "gallery")
            statusMsg = "Galeriden fotoğraf seçildi ✓"
        }
    }

    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) {
            pendingCamUri?.let { uri ->
                selectedImageUri = savePickedAvatarToInternalFile(context, uri, "selfie")
                statusMsg = "Kameradan selfie kaydedildi ✓"
            }
        }
    }

    fun startCameraCapture() {
        runCatching {
            val dir = File(context.cacheDir, "avatars").apply { mkdirs() }
            val f = File(dir, "selfie_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
            pendingCamUri = uri
            camLauncher.launch(uri)
        }.onFailure {
            statusMsg = "Kamera açılamadı."
        }
    }

    val camPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCameraCapture() else statusMsg = "Selfie çekmek için kamera izni gereklidir."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ProfileAvatarView(
                    emoji = selectedEmoji,
                    imageUri = selectedImageUri,
                    size = 76.dp,
                    borderColor = NavyPrimary
                )

                Text("Hazır Emojiler", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = NavyPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PRESET_PROFILE_EMOJIS.forEach { e ->
                        FilterChip(
                            selected = selectedImageUri.isBlank() && selectedEmoji == e,
                            onClick = {
                                selectedEmoji = e
                                selectedImageUri = ""
                                statusMsg = "Emoji seçildi"
                            },
                            label = { Text(e, fontSize = 18.sp) }
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { galleryLauncher.launch("image/*") },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Galeriden", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                            if (granted) startCameraCapture() else camPermLauncher.launch(Manifest.permission.CAMERA)
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Selfie Çek", fontSize = 11.sp)
                    }
                }
                if (statusMsg.isNotBlank()) {
                    Text(statusMsg, fontSize = 11.sp, color = SafeGreen, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(selectedEmoji, selectedImageUri)
                onDismiss()
            }) { Text("Kaydet") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        }
    )
}

@Composable
fun PinVerificationDialog(
    title: String = "Veli PIN Doğrulaması",
    expectedPin: String,
    onDismiss: () -> Unit,
    onVerified: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(120)
        runCatching {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Devam etmek için veli PIN kodunu girin.")
                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        pin = it.filter { ch -> ch.isDigit() }.take(6)
                        error = false
                    },
                    label = { Text("Veli PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    isError = error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
                if (error) {
                    Text("PIN hatalı, tekrar deneyin.", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (pin == expectedPin) {
                    keyboardController?.hide()
                    onVerified()
                } else {
                    error = true
                }
            }) {
                Text("Doğrula")
            }
        },
        dismissButton = {
            TextButton(onClick = {
                keyboardController?.hide()
                onDismiss()
            }) {
                Text("İptal")
            }
        }
    )
}

/**
 * Veli ve Çocuk ilk açılış ekranlarında bugünkü günlük rutini + 7 günlük haftalık planı
 * kompakt biçimde özetleyen ortak kart.
 */
@Composable
fun DailyAndWeeklyPlanOverviewCard(
    dailyRoutine: DailyRoutineConfig,
    weeklySchedules: List<WeeklyDaySchedule>,
    schoolTimetable: List<SchoolClassEntry> = emptyList(),
    title: String = "📅 Günlük & Haftalık Plan",
    onEditClick: (() -> Unit)? = null,
    onUpdateDailyRoutine: ((DailyRoutineConfig) -> Unit)? = null,
    onUpdateWeeklySchedule: ((Int, WeeklyDaySchedule) -> Unit)? = null
) {
    val todayCalDay = remember {
        val cal = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        if (cal == Calendar.SUNDAY) 7 else (cal - 1).coerceIn(1, 7)
    }
    val isWeekend = todayCalDay >= 6
    val dayShortNames = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
    val dayFullNames = listOf("Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar")
    var expanded by remember { mutableStateOf(false) }
    val canInlineEdit = onUpdateDailyRoutine != null || onUpdateWeeklySchedule != null

    val bedStart = if (isWeekend) {
        "%02d:%02d".format(dailyRoutine.weekendBedStartHour, dailyRoutine.weekendBedStartMinute)
    } else {
        "%02d:%02d".format(dailyRoutine.weekdayBedStartHour, dailyRoutine.weekdayBedStartMinute)
    }
    val bedEnd = if (isWeekend) {
        "%02d:%02d".format(dailyRoutine.weekendBedEndHour, dailyRoutine.weekendBedEndMinute)
    } else {
        "%02d:%02d".format(dailyRoutine.weekdayBedEndHour, dailyRoutine.weekdayBedEndMinute)
    }
    val schoolText = if (!isWeekend && dailyRoutine.schoolEnabled) {
        "%02d:%02d-%02d:%02d".format(
            dailyRoutine.weekdaySchoolStartHour,
            dailyRoutine.weekdaySchoolStartMinute,
            dailyRoutine.weekdaySchoolEndHour,
            dailyRoutine.weekdaySchoolEndMinute
        )
    } else if (isWeekend) "Hafta sonu tatil" else "Kapalı"

    val todayWeekly = weeklySchedules.find { it.dayOfWeek == todayCalDay && it.enabled }
    val todayLessons = schoolTimetable.filter { it.dayOfWeek == todayCalDay }.sortedBy { it.timeRange }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = canInlineEdit || onEditClick != null) {
                        if (canInlineEdit) expanded = !expanded else onEditClick?.invoke()
                    },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.5.sp,
                    color = NavyPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (canInlineEdit) {
                    Text(
                        text = if (expanded) "Kapat ▲" else "Aç & Düzenle ▾",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TealSecondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(TealSecondary.copy(alpha = 0.1f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                } else if (onEditClick != null) {
                    Text(
                        text = "Düzenle",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TealSecondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onEditClick)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                } else {
                    StatusPill(dayShortNames.getOrElse(todayCalDay - 1) { "Bugün" }, NavyPrimary)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    color = Color(0xFFF0F9FF),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = canInlineEdit || onEditClick != null) {
                            if (canInlineEdit) expanded = true else onEditClick?.invoke()
                        }
                ) {
                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Text("🌙 Uyku Rutini", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                        Text(
                            if (dailyRoutine.bedtimeEnabled) "$bedStart - $bedEnd" else "Pasif",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (dailyRoutine.bedtimeEnabled) TealSecondary else MutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    color = Color(0xFFF0FDFA),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = canInlineEdit || onEditClick != null) {
                            if (canInlineEdit) expanded = true else onEditClick?.invoke()
                        }
                ) {
                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Text("🏫 Okul Rutini", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                        Text(
                            schoolText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (!isWeekend && dailyRoutine.schoolEnabled) TealSecondary else MutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 7 Günlük Haftalık Plan Şeridi
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..7).forEach { day ->
                    val sched = weeklySchedules.find { it.dayOfWeek == day && it.enabled }
                    val isToday = day == todayCalDay
                    val pillBg = when {
                        sched != null && sched.mode == ScheduleMode.STUDY_MODE -> AmberGold.copy(alpha = 0.22f)
                        sched != null -> TealSecondary.copy(alpha = 0.18f)
                        isToday -> NavyPrimary.copy(alpha = 0.12f)
                        else -> Color(0xFFF1F5F9)
                    }
                    val pillBorder = if (isToday) NavyPrimary else Color.Transparent
                    Surface(
                        color = pillBg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(if (isToday) 1.5.dp else 0.dp, pillBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = onUpdateWeeklySchedule != null) {
                                val existing = weeklySchedules.find { it.dayOfWeek == day } ?: WeeklyDaySchedule(dayOfWeek = day, enabled = false)
                                onUpdateWeeklySchedule?.invoke(day, existing.copy(enabled = !existing.enabled))
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                dayShortNames[day - 1],
                                fontSize = 10.sp,
                                fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (isToday) NavyPrimary else MutedText,
                                maxLines = 1
                            )
                            Text(
                                if (sched != null) "${sched.startHour}" else "•",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (sched != null) TealSecondary else MutedText,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (expanded && canInlineEdit) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                onUpdateDailyRoutine?.let { updateRoutine ->
                    var bedDraftEnabled by remember(expanded, dailyRoutine.updatedAt) { mutableStateOf(dailyRoutine.bedtimeEnabled) }
                    var schoolDraftEnabled by remember(expanded, dailyRoutine.updatedAt) { mutableStateOf(dailyRoutine.schoolEnabled) }
                    var wdStart by remember(expanded, dailyRoutine.updatedAt) { mutableStateOf("%02d:%02d".format(dailyRoutine.weekdayBedStartHour, dailyRoutine.weekdayBedStartMinute)) }
                    var wdEnd by remember(expanded, dailyRoutine.updatedAt) { mutableStateOf("%02d:%02d".format(dailyRoutine.weekdayBedEndHour, dailyRoutine.weekdayBedEndMinute)) }
                    var weStart by remember(expanded, dailyRoutine.updatedAt) { mutableStateOf("%02d:%02d".format(dailyRoutine.weekendBedStartHour, dailyRoutine.weekendBedStartMinute)) }
                    var weEnd by remember(expanded, dailyRoutine.updatedAt) { mutableStateOf("%02d:%02d".format(dailyRoutine.weekendBedEndHour, dailyRoutine.weekendBedEndMinute)) }
                    var schStart by remember(expanded, dailyRoutine.updatedAt) { mutableStateOf("%02d:%02d".format(dailyRoutine.weekdaySchoolStartHour, dailyRoutine.weekdaySchoolStartMinute)) }
                    var schEnd by remember(expanded, dailyRoutine.updatedAt) { mutableStateOf("%02d:%02d".format(dailyRoutine.weekdaySchoolEndHour, dailyRoutine.weekdaySchoolEndMinute)) }
                    var timeErr by remember(expanded) { mutableStateOf(false) }

                    fun parseHm(raw: String): Pair<Int, Int>? {
                        val parts = raw.trim().split(":")
                        if (parts.size != 2) return null
                        val h = parts[0].toIntOrNull()?.coerceIn(0, 23) ?: return null
                        val m = parts[1].toIntOrNull()?.coerceIn(0, 59) ?: return null
                        return h to m
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🌙 Uyku Rutini Aktif", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                        Switch(checked = bedDraftEnabled, onCheckedChange = { bedDraftEnabled = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = wdStart, onValueChange = { wdStart = it; timeErr = false }, label = { Text("H.İçi Uyku", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = wdEnd, onValueChange = { wdEnd = it; timeErr = false }, label = { Text("H.İçi Uyanış", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = weStart, onValueChange = { weStart = it; timeErr = false }, label = { Text("H.Sonu Uyku", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = weEnd, onValueChange = { weEnd = it; timeErr = false }, label = { Text("H.Sonu Uyanış", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🏫 Okul Rutini Aktif (H.İçi)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                        Switch(checked = schoolDraftEnabled, onCheckedChange = { schoolDraftEnabled = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = schStart, onValueChange = { schStart = it; timeErr = false }, label = { Text("Okul Başlangıç", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = schEnd, onValueChange = { schEnd = it; timeErr = false }, label = { Text("Okul Bitiş", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    if (timeErr) {
                        Text("Saatleri SS:DD formatında girin (ör. 08:30).", fontSize = 10.5.sp, color = Color(0xFFDC2626))
                    }
                    Button(
                        onClick = {
                            val b1 = parseHm(wdStart)
                            val b2 = parseHm(wdEnd)
                            val e1 = parseHm(weStart)
                            val e2 = parseHm(weEnd)
                            val s1 = parseHm(schStart)
                            val s2 = parseHm(schEnd)
                            if (b1 == null || b2 == null || e1 == null || e2 == null || s1 == null || s2 == null) {
                                timeErr = true
                                return@Button
                            }
                            updateRoutine(
                                dailyRoutine.copy(
                                    bedtimeEnabled = bedDraftEnabled,
                                    schoolEnabled = schoolDraftEnabled,
                                    weekdayBedStartHour = b1.first, weekdayBedStartMinute = b1.second,
                                    weekdayBedEndHour = b2.first, weekdayBedEndMinute = b2.second,
                                    weekendBedStartHour = e1.first, weekendBedStartMinute = e1.second,
                                    weekendBedEndHour = e2.first, weekendBedEndMinute = e2.second,
                                    weekdaySchoolStartHour = s1.first, weekdaySchoolStartMinute = s1.second,
                                    weekdaySchoolEndHour = s2.first, weekdaySchoolEndMinute = s2.second,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            expanded = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                        modifier = Modifier.fillMaxWidth().height(38.dp)
                    ) { Text("Uyku & Okul Rutinini Kaydet", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }

                onUpdateWeeklySchedule?.let { updateDay ->
                    Text("Haftalık Plan Günleri (Aç/Kapat & Mod):", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                    (1..7).forEach { day ->
                        val w = weeklySchedules.find { it.dayOfWeek == day } ?: WeeklyDaySchedule(dayOfWeek = day, enabled = false)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${dayFullNames[day - 1]} · %02d:%02d-%02d:%02d".format(w.startHour, w.startMinute, w.endHour, w.endMinute),
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = {
                                    val nextMode = if (w.mode == ScheduleMode.BEDTIME_LOCK) ScheduleMode.STUDY_MODE else ScheduleMode.BEDTIME_LOCK
                                    updateDay(day, w.copy(mode = nextMode))
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) { Text(if (w.mode == ScheduleMode.BEDTIME_LOCK) "Uyku" else "Ders", fontSize = 11.sp) }
                            Switch(checked = w.enabled, onCheckedChange = { updateDay(day, w.copy(enabled = it)) })
                        }
                    }
                }
                onEditClick?.let { openDetail ->
                    TextButton(onClick = openDetail, modifier = Modifier.fillMaxWidth()) {
                        Text("Detaylı Gelişim & Ders Programına Git ›", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                val footerText = buildString {
                    if (todayWeekly != null) {
                        val modeTxt = if (todayWeekly.mode == ScheduleMode.STUDY_MODE) "Ders Modu" else "Uyku Kilidi"
                        append("Bugün Planlı: %02d:%02d-%02d:%02d (%s)".format(
                            todayWeekly.startHour, todayWeekly.startMinute, todayWeekly.endHour, todayWeekly.endMinute, modeTxt
                        ))
                    } else {
                        append("Planı açıp düzenlemek için yukarıdaki başlığa dokunun")
                    }
                    if (todayLessons.isNotEmpty()) {
                        append(" • ${todayLessons.size} ders: ${todayLessons.take(3).joinToString(", ") { it.subject }}")
                    }
                }
                Text(footerText, fontSize = 10.5.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
