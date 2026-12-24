package com.yazili.cocuktakip.ui.license

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.DeviceRole
import com.yazili.cocuktakip.model.GuardianUiState
import com.yazili.cocuktakip.ui.theme.*
import com.yazili.cocuktakip.util.LicenseGenerator
import com.yazili.cocuktakip.util.LicenseStatus
import com.yazili.cocuktakip.util.OtaUpdateManager

private enum class MessageType { Info, Success, Error }

/**
 * v1.1.6: Tam ekran müşteri dostu Ödeme (IBAN/FAST + Kart) & Hediye/Çekiliş Aktivasyon ekranı.
 * Çocuk cihazında ödeme ve yönetici seçenekleri gizlenir; aile lisansı onaylandığında otomatik açılır.
 */
@Composable
fun LicenseGateScreen(
    state: GuardianUiState,
    repo: GuardianRepository,
    onUnlocked: () -> Unit,
    onOpenCheckoutWeb: () -> Unit,
    initialPrefillCode: String = "",
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val licStatus by repo.licenseStatusState.collectAsState()
    val isChild = state.role == DeviceRole.CHILD

    var key by remember(initialPrefillCode) { mutableStateOf(initialPrefillCode) }
    var selectedPlan by remember { mutableStateOf("PRO_YEARLY") }
    var senderName by remember { mutableStateOf("") }
    var showIbanPanel by remember { mutableStateOf(false) }
    var loadingOrder by remember { mutableStateOf(false) }
    var loadingRedeem by remember { mutableStateOf(false) }

    var serverIban by remember { mutableStateOf("") }
    var serverRecipient by remember { mutableStateOf("EvlatGüvende") }
    var shopierM by remember { mutableStateOf("") }
    var shopierY by remember { mutableStateOf("") }
    var iyzicoUrl by remember { mutableStateOf("") }
    var paytrUrl by remember { mutableStateOf("") }
    var whatsappPhone by remember { mutableStateOf("") }

    var showClaimPanel by remember { mutableStateOf(false) }
    var claimQuery by remember { mutableStateOf("") }
    var loadingClaim by remember { mutableStateOf(false) }
    var claimedCode by remember { mutableStateOf("") }
    var claimedPlanLabel by remember { mutableStateOf("") }

    var orderId by remember { mutableStateOf("") }
    var orderAmount by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var messageType by remember { mutableStateOf(MessageType.Info) }

    LaunchedEffect(Unit) {
        if (!isChild) {
            repo.fetchFullPaymentInfoFromServer { iban, rec, sM, sY, iy, pt, wa ->
                serverIban = iban
                serverRecipient = rec
                shopierM = sM
                shopierY = sY
                iyzicoUrl = iy
                paytrUrl = pt
                whatsappPhone = wa
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftBackground)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(min = 300.dp, max = 560.dp),
            colors = CardDefaults.cardColors(CardSurface),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Lisans",
                    modifier = Modifier.size(38.dp),
                    tint = TealSecondary
                )
                Text(
                    text = if (isChild) "⏳ Veli Lisansı Bekleniyor" else "🛡️ EvlatGüvende Pro Lisans",
                    style = MaterialTheme.typography.titleLarge,
                    color = NavyPrimary,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = when {
                        isChild -> "7 günlük deneme süresi tamamlandı. Anne veya babanız kendi cihazından aboneliği yenilediğinde bu cihaz 2 saniye içinde otomatik açılır."
                        licStatus is LicenseStatus.TrialExpired -> "7 günlük ücretsiz deneme sona erdi. Tek lisansla tüm aile cihazlarınızı (Anne + Baba + Tüm Çocuklar) açabilirsiniz."
                        else -> "Devam etmek için paket seçebilir veya hediye/çekiliş kodunuzu girebilirsiniz."
                    },
                    fontSize = 12.5.sp,
                    color = MutedText,
                    textAlign = TextAlign.Center
                )

                if (isChild) {
                    Button(
                        onClick = {
                            repo.connectRelay()
                            repo.requestServerSync()
                            message = "Sunucudan aile lisansı kontrol edildi (${state.familyCode})."
                            messageType = MessageType.Info
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🔄 Lisans Durumunu Kontrol Et", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text("Paket Seçimi (Aile Boyu Geçerli)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            Triple("PRO_MONTHLY", "Aylık", "₺25"),
                            Triple("PRO_YEARLY", "Yıllık", "₺150"),
                            Triple("SCHOOL", "Okul", "₺500")
                        ).forEach { (id, title, price) ->
                            val sel = selectedPlan == id
                            FilterChip(
                                selected = sel,
                                onClick = { selectedPlan = id },
                                label = {
                                    Text("$title\n$price", fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 14.sp)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // 1. IBAN / FAST Ödeme Akışı (Hemen Aktif)
                    Button(
                        onClick = { showIbanPanel = !showIbanPanel },
                        colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🏦 IBAN / FAST ile Öde", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }

                    if (showIbanPanel) {
                        Surface(
                            color = Color(0xFFF8FAFC),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (serverIban.isNotBlank()) {
                                    Text("Alıcı: $serverRecipient", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                        Text(serverIban, fontSize = 12.sp, color = TealSecondary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                        TextButton(onClick = {
                                            clipboard.setText(AnnotatedString(serverIban))
                                            message = "IBAN panoya kopyalandı."
                                            messageType = MessageType.Success
                                        }) { Text("Kopyala", fontSize = 11.sp) }
                                    }
                                }
                                OutlinedTextField(
                                    value = senderName,
                                    onValueChange = { senderName = it },
                                    label = { Text("Gönderen Ad Soyad", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    enabled = !loadingOrder,
                                    onClick = {
                                        loadingOrder = true
                                        repo.createIbanOrderOnServer(selectedPlan, senderName) { ok, ord, amt, ibanRes, recRes, err ->
                                            loadingOrder = false
                                            if (ok) {
                                                orderId = ord
                                                orderAmount = amt
                                                if (ibanRes.isNotBlank()) serverIban = ibanRes
                                                if (recRes.isNotBlank()) serverRecipient = recRes
                                                message = "Sipariş referansı oluşturuldu: $ord (₺$amt). FAST açıklamasına $ord yazın."
                                                messageType = MessageType.Success
                                            } else {
                                                message = err.ifBlank { "Sipariş oluşturulamadı." }
                                                messageType = MessageType.Error
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (loadingOrder) "Oluşturuluyor..." else "Ödeme Referansı Oluştur")
                                }
                                if (orderId.isNotBlank()) {
                                    Text(
                                        "Açıklama Kodu: $orderId • Tutar: ₺$orderAmount\nOnaylandığında tüm aile cihazlarınız otomatik açılır.",
                                        fontSize = 11.5.sp,
                                        color = SafeGreen,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // 2. Türkiye Kart Ödeme Platformları (Shopier / iyzico / PayTR / Web Checkout)
                    val cardUrl = when {
                        selectedPlan == "PRO_MONTHLY" && shopierM.isNotBlank() -> shopierM
                        selectedPlan == "PRO_YEARLY" && shopierY.isNotBlank() -> shopierY
                        iyzicoUrl.isNotBlank() -> iyzicoUrl
                        paytrUrl.isNotBlank() -> paytrUrl
                        else -> ""
                    }
                    OutlinedButton(
                        onClick = {
                            if (cardUrl.isNotBlank()) {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cardUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } else {
                                onOpenCheckoutWeb()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (cardUrl.isNotBlank()) "💳 Kredi / Banka Kartı ile Öde" else "💳 Kredi Kartı / Web Ödeme Sayfasını Aç",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = NavyPrimary
                        )
                    }

                    if (LicenseGenerator.PlayBillingConfig.PLAY_BILLING_ENABLED) {
                        TextButton(onClick = { /* Mağaza yayını sonrası Google Play Billing */ }) {
                            Text("Google Play ile Abone Ol", fontSize = 12.sp)
                        }
                    }

                    // 2b. Shopier Siparişimden Kodumu Getir
                    TextButton(onClick = { showClaimPanel = !showClaimPanel }) {
                        Text(
                            if (showClaimPanel) "🛒 Sipariş Sorguyu Gizle ▲" else "🛒 Shopier Siparişimden Kodumu Getir ▾",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = TealSecondary
                        )
                    }
                    if (showClaimPanel) {
                        Surface(
                            color = Color(0xFFF8FAFC),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Shopier ödemesinde kullandığınız E-posta veya Sipariş Numarasını girerek EG-GIFT kodunuzu getirin.",
                                    fontSize = 11.sp,
                                    color = MutedText
                                )
                                OutlinedTextField(
                                    value = claimQuery,
                                    onValueChange = { claimQuery = it },
                                    label = { Text("E-posta veya Shopier Sipariş No", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    enabled = !loadingClaim,
                                    onClick = {
                                        loadingClaim = true
                                        repo.claimShopierOrderOnServer(claimQuery) { ok, ordNo, pLbl, cCode, err ->
                                            loadingClaim = false
                                            if (ok && cCode.isNotBlank()) {
                                                claimedCode = cCode
                                                claimedPlanLabel = pLbl
                                                key = cCode
                                                message = "Sipariş #$ordNo bulundu ($pLbl): $cCode"
                                                messageType = MessageType.Success
                                            } else {
                                                message = err.ifBlank { "Sipariş bulunamadı." }
                                                messageType = MessageType.Error
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (loadingClaim) "Sorgulanıyor..." else "🔍 Kodumu Getir")
                                }
                                if (claimedCode.isNotBlank()) {
                                    Button(
                                        onClick = {
                                            loadingRedeem = true
                                            repo.redeemCodeOnServer(claimedCode) { ok, infoMsg ->
                                                loadingRedeem = false
                                                message = infoMsg
                                                messageType = if (ok) MessageType.Success else MessageType.Error
                                                if (ok) onUnlocked()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = SafeGreen),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("✅ Bu Cihaza Uygula ($claimedPlanLabel)")
                                    }
                                }
                            }
                        }
                    }

                    // 2c. Evrensel WhatsApp Destek & Danışma Hattı
                    val waDigits = whatsappPhone.filter { it.isDigit() }.let { d ->
                        when {
                            d.length == 11 && d.startsWith("05") -> "9$d"
                            d.length == 10 && d.startsWith("5") -> "90$d"
                            else -> d
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            if (waDigits.isNotBlank()) {
                                val waMsg = Uri.encode("Merhaba, EvlatGüvende aile lisansı hakkında bilgi almak istiyorum.")
                                val waUrl = "https://api.whatsapp.com/send?phone=$waDigits&text=$waMsg"
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } else {
                                onOpenCheckoutWeb()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("💬 WhatsApp Destek & Danışma Hattı", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = SafeGreen)
                    }
                }

                HorizontalDivider()

                // 3. Hediye / Çekiliş / VIP / Çevrimdışı Lisans Kodu
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("Hediye, Çekiliş veya Lisans Kodu (EG-...)", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TealSecondary,
                        unfocusedBorderColor = Color(0xFFCBD5E1)
                    )
                )
                if (message.isNotBlank()) {
                    val col = when (messageType) {
                        MessageType.Success -> SafeGreen
                        MessageType.Error -> AlertRed
                        MessageType.Info -> TealSecondary
                    }
                    Text(text = message, fontSize = 12.sp, color = col, textAlign = TextAlign.Center)
                }
                Button(
                    enabled = !loadingRedeem,
                    onClick = {
                        loadingRedeem = true
                        repo.redeemCodeOnServer(key) { ok, infoMsg ->
                            loadingRedeem = false
                            message = infoMsg
                            messageType = if (ok) MessageType.Success else MessageType.Error
                            if (ok) onUnlocked()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (loadingRedeem) "Doğrulanıyor..." else "🎁 Kodu Kullan & Etkinleştir", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Text(
                    text = "Aile Kodu: ${state.familyCode} • Yakınlarınıza verilen VIP & Çekiliş kodları tüm aile cihazlarını açar.",
                    fontSize = 10.sp,
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/**
 * v1.1.1: Dar lisans durumu başlığı; çocuk ve veli panellerinin üst satırına eklenir.
 */
@Composable
fun LicenseStatusBanner(
    repo: GuardianRepository,
    onClick: () -> Unit = {},
) {
    val licStatus by repo.licenseStatusState.collectAsState()
    val (label, color, icon) = when (val currentStatus = licStatus) {
        is LicenseStatus.TrialActive -> {
            val days = ((currentStatus.expiresMs - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) + 1
            Triple("Deneme: $days gün", TealSecondary, Icons.Default.HourglassEmpty)
        }
        LicenseStatus.TrialExpired -> Triple("Deneme doldu", Color(0xFFF59E0B), Icons.Default.Error)
        LicenseStatus.NoLicense -> Triple("Lisans yok", AlertRed, Icons.Default.Error)
        is LicenseStatus.Licensed -> Triple(currentStatus.planLabel, SafeGreen, Icons.Default.Verified)
    }
    Row(
        modifier = Modifier.clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = "Lisans durumu", modifier = Modifier.size(14.dp), tint = color)
        Text(text = label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = color)
    }
}
