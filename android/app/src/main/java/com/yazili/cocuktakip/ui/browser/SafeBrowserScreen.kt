package com.yazili.cocuktakip.ui.browser

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.yazili.cocuktakip.data.RiskAnalyzer
import com.yazili.cocuktakip.model.EduPortalSite
import com.yazili.cocuktakip.model.WebFilterConfig
import com.yazili.cocuktakip.ui.theme.AmberGold
import com.yazili.cocuktakip.ui.theme.NavyPrimary
import com.yazili.cocuktakip.ui.theme.TealSecondary
import kotlinx.coroutines.delay

/**
 * Çocuğun gelişim portallarına güvenli şekilde eriştiği uygulama içi tarayıcı.
 * Ödüllü bir sitede aktif geçirilen her 30 dakika için otomatik +10 dk ekran süresi kazandırır.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafeBrowserScreen(
    site: EduPortalSite,
    webFilter: WebFilterConfig,
    isRewardedSite: Boolean,
    eduStudySecondsToday: Int,
    autoRewardsEarnedToday: Int,
    onBlockedAttempt: (domain: String, reason: String) -> Unit,
    onStudySecondTick: (sourceTitle: String) -> Unit,
    onClose: () -> Unit
) {
    var currentUrl by remember { mutableStateOf(site.url) }
    var blockedBanner by remember { mutableStateOf<String?>(null) }

    // Ödüllü eğitim sitesi aktifken her saniye gerçek çalışma süresini sayar
    LaunchedEffect(site.id, isRewardedSite) {
        if (!isRewardedSite) return@LaunchedEffect
        while (true) {
            delay(1000L)
            onStudySecondTick(site.title)
        }
    }

    val cycleSeconds = eduStudySecondsToday % 1800
    val cycleMinutes = cycleSeconds / 60
    val cycleSecs = cycleSeconds % 60
    val remainingToRewardMin = (1800 - cycleSeconds) / 60

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(site.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color(0xFF4ADE80))
                            Text(currentUrl, fontSize = 11.sp, maxLines = 1, color = Color(0xFFCBD5E1))
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = Color.White)
                    }
                },
                actions = {
                    if (isRewardedSite) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = 10.dp)
                        ) {
                            Icon(Icons.Default.Timer, contentDescription = null, tint = AmberGold, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                "%02d:%02d/30m".format(cycleMinutes, cycleSecs),
                                color = AmberGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = NavyPrimary,
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (isRewardedSite) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFECFEFF))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        "🎓 Ödüllü Eğitim Sayacı: Her 30 dk = +10 dk Ekstra Süre • Sonraki ödüle $remainingToRewardMin dk kaldı (Bugün: $autoRewardsEarnedToday ödül)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = NavyPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { (cycleSeconds / 1800f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = TealSecondary
                    )
                }
            }

            if (blockedBanner != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFFEE2E2))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🛡️ Engellendi: $blockedBanner",
                        color = Color(0xFF991B1B),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val targetUrl = request?.url?.toString().orEmpty()
                                val domain = RiskAnalyzer.normalizeDomain(targetUrl)
                                val (blocked, reason) = RiskAnalyzer.isDomainBlocked(domain, webFilter)
                                if (blocked) {
                                    blockedBanner = "$domain ($reason)"
                                    onBlockedAttempt(domain, reason ?: "Güvenli Tarayıcı Engeli")
                                    return true
                                }
                                blockedBanner = null
                                currentUrl = targetUrl
                                return false
                            }
                        }
                        loadUrl(site.url)
                    }
                }
            )
        }
    }
}
