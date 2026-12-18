package com.yazili.cocuktakip.ui.child

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.GuardianUiState
import com.yazili.cocuktakip.ui.components.PinVerificationDialog
import com.yazili.cocuktakip.ui.components.StatusPill
import com.yazili.cocuktakip.ui.components.formatTime
import com.yazili.cocuktakip.ui.theme.*

@Composable
fun HomeworkAndBehaviorTab(state: GuardianUiState, repo: GuardianRepository) {
    val context = LocalContext.current
    var section by remember { mutableIntStateOf(0) } // 0: Google Lens Ödev, 1: Ses Koçu, 2: Alışkanlık
    var lensStatusMessage by remember { mutableStateOf<String?>(null) }
    var showStopSpeechPinDialog by remember { mutableStateOf(false) }
    var manualSpokenInput by remember { mutableStateOf("") }

    fun openGoogleLensStoreFallback() {
        val marketOk = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.ar.lens")))
            true
        }.getOrDefault(false)
        if (!marketOk) {
            runCatching {
                context.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=com.google.ar.lens")
                    )
                )
            }.onFailure {
                lensStatusMessage = "Google Lens yükleme sayfası açılamadı."
            }
        }
    }

    fun openGoogleLensDirect() {
        val pm = context.packageManager
        val lensIntent = pm.getLaunchIntentForPackage("com.google.ar.lens")
        if (lensIntent != null && runCatching { context.startActivity(lensIntent); true }.getOrDefault(false)) {
            lensStatusMessage = "📷 Google Lens açıldı!"
            return
        }
        val deepLinks = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("google://lens")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://lens.google.com/"))
        )
        for (intent in deepLinks) {
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                lensStatusMessage = "🔍 Google Görsel Arama açıldı!"
                return
            }
        }
        val googleAppIntent = pm.getLaunchIntentForPackage("com.google.android.googlequicksearchbox")
        if (googleAppIntent != null && runCatching { context.startActivity(googleAppIntent); true }.getOrDefault(false)) {
            lensStatusMessage = "🔍 Google Görsel Arama için Google uygulaması açıldı!"
            return
        }
        lensStatusMessage = "Google Lens yüklü değil; Play Store açılıyor..."
        openGoogleLensStoreFallback()
    }

    fun sendGalleryImageToGoogleLens(uri: Uri) {
        val lensPackages = listOf("com.google.ar.lens", "com.google.android.googlequicksearchbox")
        for (pkg in lensPackages) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                setPackage(pkg)
            }
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                lensStatusMessage = "🔍 Ödev görseli Google Lens'e gönderildi!"
                return
            }
        }
        val chooserOk = runCatching {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Google Lens ile Aç"))
            true
        }.getOrDefault(false)
        if (!chooserOk) {
            openGoogleLensStoreFallback()
        }
    }

    val lensGalleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) sendGalleryImageToGoogleLens(uri) }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) repo.startSpeechBehaviorCoach()
        else lensStatusMessage = "Sesli davranış koçu için mikrofon izni gereklidir."
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = NavyPrimary), shape = RoundedCornerShape(14.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("🤖 Gelişim Koçun", color = AmberGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(state.latestCoachMessage, color = Color.White, fontSize = 12.sp, maxLines = 2)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(
                selected = section == 0,
                onClick = { section = 0 },
                label = { Text("📷 Google Lens", fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = section == 1,
                onClick = { section = 1 },
                label = { Text("🎙️ Ses Koçu", fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = section == 2,
                onClick = { section = 2 },
                label = { Text("🌱 Alışkanlık", fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.weight(1f)
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                0 -> {
                    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, BorderSubtle),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "Ödev ve Soru Çözümü",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                    color = NavyPrimary
                                )
                                Text(
                                    "Sorunun fotoğrafını veya defterini doğrudan Google Lens ile taratıp adım adım çözümü gör.",
                                    fontSize = 12.sp,
                                    color = MutedText
                                )
                                Button(
                                    onClick = { openGoogleLensDirect() },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary)
                                ) {
                                    Text(
                                        "📷 Google Lens ile Ödev Tara",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { lensGalleryLauncher.launch("image/*") },
                                    modifier = Modifier.fillMaxWidth().height(42.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Galeriden Fotoğraf Gönder", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                                if (!lensStatusMessage.isNullOrBlank()) {
                                    Text(lensStatusMessage!!, fontSize = 11.sp, color = TealSecondary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                1 -> {
                    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, BorderSubtle),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Sesli Nezaket & Söz Koçu", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    StatusPill(if (state.speechCoachListening) "DİNLİYOR" else "KAPALI", if (state.speechCoachListening) SafeGreen else MutedText)
                                }
                                Text("Güzel sözlere +5 dk eklenir; kırıcı sözlerde -5 dk kesilir ve veli uyarılır.", fontSize = 11.sp, color = MutedText)
                                Button(
                                    onClick = {
                                        if (state.speechCoachListening) {
                                            showStopSpeechPinDialog = true
                                        } else {
                                            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                            if (hasMic) repo.startSpeechBehaviorCoach() else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = if (state.speechCoachListening) AlertRed else TealSecondary)
                                ) {
                                    Icon(if (state.speechCoachListening) Icons.Default.MicOff else Icons.Default.Mic, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (state.speechCoachListening) "Dinlemeyi Durdur (Veli PIN)" else "Sesli Koçu Başlat")
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = manualSpokenInput,
                                        onValueChange = { manualSpokenInput = it },
                                        label = { Text("İfade test et") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(onClick = {
                                        if (manualSpokenInput.isNotBlank()) {
                                            repo.processSpokenBehavior(manualSpokenInput)
                                            manualSpokenInput = ""
                                        }
                                    }) { Text("Analiz") }
                                }
                            }
                        }

                        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(state.speechEvents, key = { it.id }) { ev ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (ev.isPositive) Color(0xFFF0FDF4) else Color(0xFFFEF2F2), RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("“${ev.spokenText}”", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                        Text(ev.feedbackMessage, fontSize = 11.sp, color = MutedText)
                                    }
                                    StatusPill(if (ev.minutesDelta >= 0) "+${ev.minutesDelta} dk" else "${ev.minutesDelta} dk", if (ev.isPositive) SafeGreen else AlertRed)
                                }
                            }
                        }
                    }
                }
                else -> {
                    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = { repo.logHealthyHabit("WATER") }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))) {
                                Text("💧 Su (${state.waterGlassesToday}/6)", fontSize = 11.sp)
                            }
                            Button(onClick = { repo.logHealthyHabit("READING") }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = TealSecondary)) {
                                Text("📖 15 Dk Kitap", fontSize = 11.sp)
                            }
                            OutlinedButton(onClick = { repo.logHealthyHabit("SLEEP") }, modifier = Modifier.weight(1f)) {
                                Text("🌙 Uyku", fontSize = 11.sp)
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.habitBadges, key = { it.id }) { badge ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = if (badge.unlocked) Color(0xFFFEF9C3) else Color.White),
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.width(145.dp)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(badge.iconEmoji, fontSize = 20.sp)
                                        Text(badge.title, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text("${badge.progressText} ${if (badge.unlocked) "✓" else ""}", fontSize = 11.sp, color = if (badge.unlocked) SafeGreen else MutedText)
                                    }
                                }
                            }
                        }

                        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(state.habitEvents, key = { it.id }) { ev ->
                                Card(colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(10.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(ev.title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                            Text("${formatTime(ev.timestamp)} • ${ev.coachFeedback}", fontSize = 11.sp, color = MutedText)
                                        }
                                        if (ev.minutesDelta != 0) {
                                            StatusPill(if (ev.minutesDelta > 0) "+${ev.minutesDelta} dk" else "${ev.minutesDelta} dk", if (ev.isPositive) SafeGreen else AlertRed)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showStopSpeechPinDialog) {
        PinVerificationDialog(
            title = "Sesli Koçu Durdur (Veli PIN)",
            expectedPin = state.parentPin,
            onDismiss = { showStopSpeechPinDialog = false },
            onVerified = {
                showStopSpeechPinDialog = false
                repo.stopSpeechBehaviorCoach(state.parentPin)
            }
        )
    }
}
