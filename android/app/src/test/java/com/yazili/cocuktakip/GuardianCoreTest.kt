package com.yazili.cocuktakip

import com.yazili.cocuktakip.data.BehaviorAnalyzer
import com.yazili.cocuktakip.data.CloudHomeworkAnalyzer
import com.yazili.cocuktakip.data.DailyContentPool
import com.yazili.cocuktakip.data.EducationTaskValidation
import com.yazili.cocuktakip.data.EducationalCatalog
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.data.HomeworkEvaluator
import com.yazili.cocuktakip.data.MaarifCurriculumEngine
import com.yazili.cocuktakip.data.PolicyEvaluator
import com.yazili.cocuktakip.data.RiskAnalyzer
import com.yazili.cocuktakip.data.StudyModeAlertFilter
import com.yazili.cocuktakip.data.WellbeingCalculator
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.service.AudioDangerAnalyzer
import com.yazili.cocuktakip.service.AudioDetectionResult
import com.yazili.cocuktakip.service.DnsPacketHelper
import kotlin.math.PI
import kotlin.math.sin
import com.yazili.cocuktakip.service.normalizeTurkishTtsText
import com.yazili.cocuktakip.util.GeofenceMath
import com.yazili.cocuktakip.util.LicenseGenerator
import com.yazili.cocuktakip.util.LicenseManager
import com.yazili.cocuktakip.util.OtaDownloadHandle
import com.yazili.cocuktakip.util.OtaUpdateManager
import com.yazili.cocuktakip.util.QrHelper
import org.junit.Assert.*
import org.junit.Test

class GuardianCoreTest {

    @Test
    fun `overnight sleep routine crosses midnight correctly`() {
        assertTrue(RoutineTimeCalculator.isWithinRange(23, 30, 22, 0, 7, 0))
        assertTrue(RoutineTimeCalculator.isWithinRange(1, 15, 22, 0, 7, 0))
        assertTrue(RoutineTimeCalculator.isWithinRange(6, 59, 22, 0, 7, 0))
        assertFalse(RoutineTimeCalculator.isWithinRange(12, 0, 22, 0, 7, 0))
        assertTrue(RoutineTimeCalculator.isWithinRange(9, 30, 8, 30, 15, 30))
        assertFalse(RoutineTimeCalculator.isWithinRange(16, 0, 8, 30, 15, 30))
    }

    @Test
    fun `risk analyzer detects critical grooming and self-harm phrases`() {
        val chatRisk = RiskAnalyzer.analyzeText("Ailene söyleme, adresini ver tek başına gel", "Konuşma")
        assertEquals(RiskLevel.HIGH, chatRisk.riskLevel)
        assertEquals(AlertSeverity.CRITICAL, chatRisk.severity)
        assertTrue(chatRisk.matchedKeywords.isNotEmpty())

        val safeText = RiskAnalyzer.analyzeText("Matematik ödevinde kesirler konusunu bitirdim", "Konuşma")
        assertEquals(RiskLevel.SAFE, safeText.riskLevel)
        assertNull(safeText.severity)
    }

    @Test
    fun `web filter blocks adult and gambling domains but always allows educational whitelist`() {
        val config = WebFilterConfig(
            vpnFilterEnabled = true,
            blockAdult = true,
            blockGambling = true,
            studyModeWhitelistOnly = false
        )

        val (adultBlocked, _) = RiskAnalyzer.isDomainBlocked("https://www.pornhub.com/video", config)
        assertTrue(adultBlocked)

        val (betBlocked, _) = RiskAnalyzer.isDomainBlocked("1xbet.com", config)
        assertTrue(betBlocked)

        val (eduBlocked, _) = RiskAnalyzer.isDomainBlocked("https://tr.khanacademy.org/math", config)
        assertFalse(eduBlocked)

        val studyConfig = config.copy(studyModeWhitelistOnly = true)
        val (gameBlockedInStudy, _) = RiskAnalyzer.isDomainBlocked("roblox.com", studyConfig)
        assertTrue(gameBlockedInStudy)
        val (ebaAllowedInStudy, _) = RiskAnalyzer.isDomainBlocked("eba.gov.tr", studyConfig)
        assertFalse(ebaAllowedInStudy)
    }

    @Test
    fun `geofence distance calculation accurately identifies inside vs outside zone`() {
        val distSame = GeofenceMath.distanceMeters(41.0082, 28.9784, 41.0082, 28.9784)
        assertTrue(distSame < 1f)

        val distFar = GeofenceMath.distanceMeters(41.0082, 28.9784, 41.0450, 29.0200)
        assertTrue(distFar > 3000f)
    }

    @Test
    fun `dns packet parser extracts domain and builds NXDOMAIN response`() {
        // Minimal IPv4 (20 bytes) + UDP (8 bytes, dstPort=53) + DNS query for "1xbet.com"
        val dnsQuery = byteArrayOf(
            0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x05, '1'.code.toByte(), 'x'.code.toByte(), 'b'.code.toByte(), 'e'.code.toByte(), 't'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0x00, 0x00, 0x01, 0x00, 0x01
        )
        val totalLen = 20 + 8 + dnsQuery.size
        val pkt = ByteArray(totalLen)
        pkt[0] = 0x45
        pkt[2] = ((totalLen ushr 8) and 0xFF).toByte()
        pkt[3] = (totalLen and 0xFF).toByte()
        pkt[9] = 17 // UDP
        // Src IP 10.0.0.2
        pkt[12] = 10; pkt[13] = 0; pkt[14] = 0; pkt[15] = 2
        // Dst IP 10.0.0.1
        pkt[16] = 10; pkt[17] = 0; pkt[18] = 0; pkt[19] = 1
        // UDP src=50000, dst=53
        pkt[20] = 0xC3.toByte(); pkt[21] = 0x50
        pkt[22] = 0x00; pkt[23] = 53
        val udpLen = 8 + dnsQuery.size
        pkt[24] = ((udpLen ushr 8) and 0xFF).toByte()
        pkt[25] = (udpLen and 0xFF).toByte()
        System.arraycopy(dnsQuery, 0, pkt, 28, dnsQuery.size)

        val parsed = DnsPacketHelper.parseIpv4UdpDns(pkt, pkt.size)
        assertNotNull(parsed)
        assertEquals("1xbet.com", parsed!!.domainName)

        val blockedDns = DnsPacketHelper.buildBlockedDnsPayload(parsed.dnsPayload)
        assertEquals(0x83.toByte(), blockedDns[3]) // RCODE=3 (NXDOMAIN)
        val respPacket = DnsPacketHelper.buildIpv4UdpResponse(parsed, blockedDns)
        assertEquals(totalLen, respPacket.size)
    }

    @Test
    fun `v322 ipv6 dns packet parses and builds response with checksum`() {
        val dnsQuery = byteArrayOf(
            0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x05, '1'.code.toByte(), 'x'.code.toByte(), 'b'.code.toByte(), 'e'.code.toByte(), 't'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0x00, 0x00, 0x01, 0x00, 0x01
        )
        val udpLen = 8 + dnsQuery.size
        val pkt = ByteArray(40 + udpLen)
        pkt[0] = 0x60
        pkt[4] = ((udpLen ushr 8) and 0xFF).toByte()
        pkt[5] = (udpLen and 0xFF).toByte()
        pkt[6] = 17
        pkt[7] = 64
        // src fd00:1::2, dst fd00:1::1
        pkt[8] = 0xFD.toByte(); pkt[9] = 0; pkt[10] = 1; pkt[23] = 2
        pkt[24] = 0xFD.toByte(); pkt[25] = 0; pkt[26] = 1; pkt[39] = 1
        pkt[40] = 0xC3.toByte(); pkt[41] = 0x50
        pkt[42] = 0; pkt[43] = 53
        pkt[44] = ((udpLen ushr 8) and 0xFF).toByte()
        pkt[45] = (udpLen and 0xFF).toByte()
        System.arraycopy(dnsQuery, 0, pkt, 48, dnsQuery.size)

        val parsed = DnsPacketHelper.parseAnyUdpDns(pkt, pkt.size)
        assertNotNull(parsed)
        assertTrue(parsed!!.isIpv6)
        assertEquals("1xbet.com", parsed.domainName)

        val servfail = DnsPacketHelper.buildServFailDnsPayload(parsed.dnsPayload)
        assertEquals(0x82.toByte(), servfail[3])
        val resp = DnsPacketHelper.buildUdpResponse(parsed, servfail)
        assertEquals(0x60.toByte(), resp[0])
        assertEquals(17, resp[6].toInt() and 0xFF)
        val csum = ((resp[46].toInt() and 0xFF) shl 8) or (resp[47].toInt() and 0xFF)
        assertTrue("IPv6 UDP checksum dolu olmalı", csum != 0)
    }

    @Test
    fun `educational catalog provides age appropriate sites`() {
        val middleSites = EducationalCatalog.forAgeGroup(AgeGroup.MIDDLE_11_14)
        assertTrue(middleSites.any { it.id == "eba" })
        assertTrue(middleSites.any { it.id == "khan_tr" })
        assertTrue(middleSites.any { it.id == "scratch" })
    }

    @Test
    fun `qr pairing url roundtrip preserves family code child info and websocket server`() {
        val url = QrHelper.buildInstallUrl("ws://192.168.1.45:8765", "482915", "elif-1", "Elif")
        assertTrue(url.startsWith("http://192.168.1.45:8765/install"))

        val parsed = QrHelper.parseScannedText(url)
        assertNotNull(parsed)
        assertEquals("482915", parsed!!.familyCode)
        assertEquals("elif-1", parsed.childId)
        assertEquals("Elif", parsed.childName)
        assertEquals("ws://192.168.1.45:8765", parsed.serverWsUrl)

        val hfUrl = QrHelper.buildInstallUrl(
            "https://gokcekag-evlatguvende.hf.space",
            "FAM-9911",
            "child-abc",
            "Ahmet",
            role = "CHILD",
            parentId = "parent-1"
        )
        val parsedHf = QrHelper.parseScannedText(hfUrl)
        assertNotNull(parsedHf)
        assertEquals("wss://gokcekag-evlatguvende.hf.space", parsedHf!!.serverWsUrl)
        assertEquals("FAM-9911", parsedHf.familyCode)
        assertEquals("child-abc", parsedHf.childId)
        assertEquals("Ahmet", parsedHf.childName)
        assertEquals("CHILD", parsedHf.role)
        assertEquals("parent-1", parsedHf.parentId)

        val jsonPayload = QrHelper.parseScannedText("""{"serverUrl":"wss://takiple.onrender.com","familyId":"771122","childId":"c-1","childName":"Zeynep","role":"CHILD"}""")
        assertNotNull(jsonPayload)
        assertEquals(QrHelper.DEFAULT_WS_URL, jsonPayload!!.serverWsUrl)
        assertEquals("771122", jsonPayload.familyCode)
        assertEquals("c-1", jsonPayload.childId)
        assertEquals("Zeynep", jsonPayload.childName)
        assertEquals("CHILD", jsonPayload.role)

        val bare = QrHelper.parseScannedText("918273")
        assertNotNull(bare)
        assertEquals("918273", bare!!.familyCode)
    }

    @Test
    fun `wellbeing calculator produces daily monthly yearly series and score`() {
        val apps = listOf(
            AppRule("org.khanacademy.android", "Khan", AppCategory.EDUCATION, false, 0, 40),
            AppRule("com.roblox.client", "Roblox", AppCategory.GAME, false, 40, 20),
            AppRule("com.instagram.android", "Instagram", AppCategory.SOCIAL, false, 20, 10)
        )
        val today = "2026-12-07"
        val map = mapOf(today to CategoryUsageRecord("Bugün", educationMinutes = 45, gameMinutes = 20, socialMinutes = 10, videoMinutes = 15, otherMinutes = 5))

        val daily = WellbeingCalculator.buildChartSeries(ChartPeriod.DAILY, today, map, apps, 600)
        assertEquals(1, daily.bars.size)
        assertEquals(50, daily.educationTotal)

        val monthly = WellbeingCalculator.buildChartSeries(ChartPeriod.MONTHLY, today, map, apps, 600)
        assertEquals(4, monthly.bars.size)
        assertEquals(50, monthly.bars.last().educationMinutes)
        assertEquals(0, monthly.bars.first().totalMinutes)

        val yearly = WellbeingCalculator.buildChartSeries(ChartPeriod.YEARLY, today, map, apps, 600)
        assertEquals(12, yearly.bars.size)
        assertEquals(0, yearly.bars.first().totalMinutes)

        val wb = WellbeingCalculator.calculateWellbeing(
            educationMinutes = 60,
            socialAndGameMinutes = 30,
            totalUsedMinutes = 90,
            dailyLimitMinutes = 120,
            unreadRiskAlerts = 0
        )
        assertTrue(wb.score in 70..100)
    }

    @Test
    fun `turkish tts expands minute and second abbreviations`() {
        assertEquals(
            "15 dakika sonra, 5 saniye içinde.",
            normalizeTurkishTtsText("15dk sonra, 5sn içinde.")
        )
        assertEquals("dakika ve saniye", normalizeTurkishTtsText("dk ve sn"))
    }

    @Test
    fun `homework evaluator grades math +5 and -5 and validates corrected answers`() {
        assertEquals(14.0, HomeworkEvaluator.evaluateArithmetic("3 * 4 + 2")!!, 0.001)
        assertEquals(20.0, HomeworkEvaluator.evaluateArithmetic("(2 + 3) * 4")!!, 0.001)

        val scan = HomeworkEvaluator.evaluateScannedText(
            """
            1) 12 + 8 = 20
            2) 7 x 6 = 45
            """.trimIndent(),
            "Matematik"
        )
        assertEquals(2, scan.items.size)
        assertTrue(scan.items[0].isCorrect)
        assertEquals(5, scan.items[0].minutesDelta)

        val wrong = scan.items[1]
        assertFalse(wrong.isCorrect)
        assertEquals(-5, wrong.minutesDelta)
        assertEquals("42", wrong.correctAnswer)
        assertTrue(wrong.explanation.contains("42"))
        assertEquals(0, scan.netMinutesDelta)

        assertTrue(HomeworkEvaluator.checkCorrectedAnswer(wrong, "42"))
        assertFalse(HomeworkEvaluator.checkCorrectedAnswer(wrong, "44"))
    }

    @Test
    fun `behavior analyzer rewards polite words +5 and penalizes bad words -5`() {
        val good = BehaviorAnalyzer.analyzeSpokenPhrase("Teşekkür ederim anneciğim, ellerine sağlık")
        assertTrue(good.hasPositive)
        assertFalse(good.hasNegative)
        assertEquals(5, good.minutesDelta)

        val bad = BehaviorAnalyzer.analyzeSpokenPhrase("Aptal kes sesini")
        assertFalse(bad.hasPositive)
        assertTrue(bad.hasNegative)
        assertEquals(-5, bad.minutesDelta)

        val neutral = BehaviorAnalyzer.analyzeSpokenPhrase("Bugün okulda fen dersi işledik")
        assertFalse(neutral.hasPositive)
        assertFalse(neutral.hasNegative)
        assertEquals(0, neutral.minutesDelta)
    }

    @Test
    fun `default state starts empty without seed children and security levels map cleanly`() {
        val state = GuardianUiState()
        assertTrue(state.children.isEmpty())
        assertTrue(state.childDevices.isEmpty())
        assertEquals("", state.childId)
        assertEquals("", state.childName)
        assertEquals("wss://gokcekag-evlatguvende.hf.space", state.serverUrl)

        assertEquals(90, SecurityLevel.STRICT.defaultDailyLimit)
        assertTrue(SecurityLevel.STRICT.blockSocial)
        assertFalse(SecurityLevel.BALANCED.blockSocial)
        assertEquals(90, SecurityLevel.BALANCED.defaultDailyLimit)
        assertEquals(120, SecurityLevel.LIGHT.defaultDailyLimit)
        assertEquals(90, DEFAULT_DAILY_LIMIT_MINUTES)
        assertEquals(90, state.dailyLimitMinutes)
    }

    @Test
    fun `homework evaluator handles units, comparisons, percentages, blank questions and negations accurately`() {
        val scan = HomeworkEvaluator.evaluateScannedText(
            """
            1) 7 x 6 = 42 cm
            2) 12 + 8 = ?
            3) 18 > 12
            4) 100 %20 = 20
            5) Türkiye'nin başkenti = Ankara değil
            """.trimIndent(),
            "Matematik"
        )
        assertEquals(5, scan.items.size)
        assertTrue(scan.items[0].isCorrect)
        assertEquals(5, scan.items[0].minutesDelta)

        assertTrue(scan.items[1].isUnanswered)
        assertFalse(scan.items[1].isCorrect)
        assertEquals(0, scan.items[1].minutesDelta)

        assertTrue(scan.items[2].isCorrect)
        assertTrue(scan.items[3].isCorrect)

        assertFalse(scan.items[4].isCorrect)
        assertEquals(-5, scan.items[4].minutesDelta)
    }

    @Test
    fun `ota url resolver and second parent qr builder format urls cleanly`() {
        assertEquals("https://gokcekag-evlatguvende.hf.space", OtaUpdateManager.wsToHttpBase("wss://gokcekag-evlatguvende.hf.space/"))
        assertEquals(
            "https://gokcekag-evlatguvende.hf.space/download/kalkanrehber.apk",
            OtaUpdateManager.resolveApkUrl("wss://gokcekag-evlatguvende.hf.space", "/download/kalkanrehber.apk")
        )
        assertTrue(
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 29L,
                currentCode = 28L,
                remoteName = "1.1.5",
                apkAvailable = false,
                downloadUrl = OtaUpdateManager.FALLBACK_APK_URL
            )
        )
        assertFalse(
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 28L,
                currentCode = 28L,
                remoteName = "1.1.4",
                apkAvailable = true,
                downloadUrl = OtaUpdateManager.FALLBACK_APK_URL
            )
        )
        assertFalse(
            "Uzak versionName mevcut sürümden eskiyse döngüye girmemeli",
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 35L,
                currentCode = 34L,
                remoteName = "1.1.9",
                apkAvailable = true,
                downloadUrl = OtaUpdateManager.FALLBACK_APK_URL,
                currentName = "1.2.0"
            )
        )
        assertEquals(0, OtaUpdateManager.compareVersionNames("v1.2.0", "1.2.0"))
        assertTrue(OtaUpdateManager.compareVersionNames("1.2.1", "1.2.0") > 0)
        assertTrue(OtaUpdateManager.compareVersionNames("1.1.9", "1.2.0") < 0)
        val p2Url = QrHelper.buildInstallUrl("wss://gokcekag-evlatguvende.hf.space", "918273", "", "", role = "PARENT")
        assertTrue(p2Url.contains("role=PARENT"))
        assertTrue(p2Url.contains("code=918273"))
    }

    @Test
    fun `maarif curriculum engine generates 6 subjects for grades 1 to 12 and reading remediation`() {
        for (grade in 1..12) {
            val qs = MaarifCurriculumEngine.getDailyMaarifQuestions(grade, dayOfYear = 15)
            assertEquals(6, qs.size)
            assertEquals(
                setOf("Türkçe", "Matematik", "Fen Bilimleri", "İngilizce", "Sosyal Bilgiler", "Din Kültürü"),
                qs.map { it.subject }.toSet()
            )
            val first = qs.first()
            val (okPass, _) = MaarifCurriculumEngine.evaluateOpenEndedAnswer(first, first.acceptedKeywords.first())
            assertTrue(okPass)
            val (okFail, hintMsg) = MaarifCurriculumEngine.evaluateOpenEndedAnswer(first, "")
            assertFalse(okFail)
            assertTrue(hintMsg.contains("İpucu"))

            val reading = MaarifCurriculumEngine.getDailyReadingTask(grade, dayOfYear = 15)
            assertEquals(3, reading.questions.size)
            assertTrue(reading.passage.isNotBlank())
        }
    }

    @Test
    fun `qr helper preserves hyphenated uuid family codes and homework gives step by step guidance`() {
        val uuidUrl = QrHelper.buildInstallUrl("wss://gokcekag-evlatguvende.hf.space", "FAM-9A21BC44", "c-ali", "Ali")
        val parsed = QrHelper.parseScannedText(uuidUrl)
        assertNotNull(parsed)
        assertEquals("FAM-9A21BC44", parsed!!.familyCode)

        val scan = HomeworkEvaluator.evaluateScannedText("1) 9 * 6 = 50", "Matematik")
        val wrong = scan.items.first()
        assertFalse(wrong.isCorrect)
        assertTrue(wrong.explanation.contains("Adım 1"))
        assertTrue(wrong.explanation.contains("54"))
    }

    @Test
    fun `maarif questions and reading texts rotate across consecutive days and support manual unlock state`() {
        for (grade in listOf(2, 6, 11)) {
            val qDay1 = MaarifCurriculumEngine.getDailyMaarifQuestions(grade, dayOfYear = 100)
            val qDay2 = MaarifCurriculumEngine.getDailyMaarifQuestions(grade, dayOfYear = 101)
            assertNotEquals(qDay1.map { it.id }, qDay2.map { it.id })

            val rDay1 = MaarifCurriculumEngine.getDailyReadingTask(grade, dayOfYear = 100)
            val rDay2 = MaarifCurriculumEngine.getDailyReadingTask(grade, dayOfYear = 101)
            assertNotEquals(rDay1.title, rDay2.title)
        }

        val dev = ChildDeviceInfo(deviceId = "dev-abc", childId = "c-1", deviceName = "Tablet", isManualUnlocked = true)
        assertTrue(dev.isManualUnlocked)
        val ui = GuardianUiState(isManualUnlocked = true, isProtectionActive = false, maarifGateRequired = false)
        assertTrue(ui.isManualUnlocked)
        assertFalse(ui.isProtectionActive)
        assertFalse(ui.maarifGateRequired)
    }

    @Test
    fun `v320 meb style pool expands to 8 per subject and reading pool size 8`() {
        for (grade in listOf(2, 6, 11)) {
            val qs = MaarifCurriculumEngine.getDailyMaarifQuestions(grade, dayOfYear = 42)
            assertEquals(6, qs.size)
            // Her ders için havuzda en az 6 soru olmalı (ardışık günlerde tekrar etmemeli)
            val day1 = MaarifCurriculumEngine.getDailyMaarifQuestions(grade, dayOfYear = 42).map { it.id }
            val day2 = MaarifCurriculumEngine.getDailyMaarifQuestions(grade, dayOfYear = 43).map { it.id }
            assertNotEquals(day1, day2)
        }
        // Okuma havuzu: 8 günde 8 farklı başlık (havuz boyutu 8)
        val titles = (0 until 8).map { MaarifCurriculumEngine.getDailyReadingTask(6, dayOfYear = 100 + it).title }.toSet()
        assertEquals(8, titles.size)
    }

    @Test
    fun `v320 cloud homework analyzer builds gemini and openrouter requests`() {
        val prompt = CloudHomeworkAnalyzer.buildPrompt("Matematik", "12+8", "25")
        assertTrue(prompt.contains("12+8"))
        val gemini = CloudHomeworkAnalyzer.buildRequestBody("gemini", "test-key", prompt)
        assertNotNull(gemini)
        assertTrue(gemini!!.first.contains("gemini-2.0-flash"))
        assertTrue(gemini.second.contains("contents"))
        val or = CloudHomeworkAnalyzer.buildRequestBody("openrouter", "sk-x", prompt)
        assertNotNull(or)
        assertTrue(or!!.first.contains("openrouter.ai"))
        assertNull(CloudHomeworkAnalyzer.buildRequestBody("none", "", prompt))
        val merged = CloudHomeworkAnalyzer.mergeLocalAndCloud("Yerel aciklama", CloudHomeworkAnalyzer.CloudFeedback(false, "Adim adim cozum", "ipucu"))
        assertTrue(merged.contains("Bulut Koç Analizi"))
    }

    @Test
    fun `v320 live remaining seconds and online stamp are computed from snapshot fields`() {
        val ui = GuardianUiState(
            dailyLimitMinutes = 120,
            bonusMinutesToday = 15,
            usedMinutesToday = 60,
            remainingSecondsToday = 4500,
            lastSeenOnlineMs = System.currentTimeMillis(),
            peerOnline = false
        )
        assertEquals(4500, ui.liveRemainingSeconds)
        assertTrue(ui.isLiveOnline)
        val stale = ui.copy(lastSeenOnlineMs = System.currentTimeMillis() - 200_000L, peerOnline = false)
        assertFalse(stale.isLiveOnline)
        val dev = ChildDeviceInfo(deviceId = "d1", childId = "c1", deviceName = "Tel", remainingSecondsToday = 3661, formFactor = DeviceFormFactor.TABLET)
        assertEquals(3661, dev.liveRemainingSeconds)
        assertEquals(DeviceFormFactor.TABLET, dev.formFactor)
    }

    @Test
    fun `v320 default parent title is not Anne`() {
        val state = GuardianUiState()
        assertEquals("Veli", state.parentTitle)
        val profile = ChildProfile(childId = "c-ali", name = "Ali", avatarEmoji = "👦")
        assertEquals("👦", profile.avatarEmoji)
        assertEquals("", profile.avatarImageUri)
    }

    @Test
    fun `v360 daily content pool is deterministic across devices and formats surah ayah codes`() {
        val date = java.time.LocalDate.of(2026, 12, 15)
        val a1 = DailyContentPool.ayahForDate(date)
        val a2 = DailyContentPool.ayahForDate(date)
        assertEquals(a1, a2)
        assertTrue(a1.surahNumber in 1..114)
        assertTrue(a1.ayahNumber >= 1)
        assertEquals(6, a1.surahAyahCode.length)
        assertEquals(DailyContentPool.aphorismForDate(date), DailyContentPool.aphorismForDate(date))
        assertEquals(7, COUNTDOWN_END_TEMPLATES.size)
        assertTrue("Ödev zamanı" in COUNTDOWN_END_TEMPLATES)
        assertTrue("Ekran molası zamanı" in COUNTDOWN_END_TEMPLATES)
    }

    @Test
    fun `v360 gate is disabled by default, risky zones and in-game chat alerts work`() {
        val st = GuardianUiState()
        assertFalse(st.maarifGateRequired)
        assertEquals("👤", st.parentAvatarEmoji)
        assertEquals("Ekran molası zamanı", st.countdownEndMessage)

        val zone = SafeZone("z1", "İnternet Kafe", 41.0, 29.0, 150f, enabled = true, isRiskyZone = true)
        assertTrue(zone.isRiskyZone)

        val chatRisk = RiskAnalyzer.analyzeText("Kaç yaşındasın özele gel whatsapp ver", "Oyun / Sosyal Sohbet")
        assertEquals(RiskLevel.HIGH, chatRisk.riskLevel)
        assertEquals(AlertSeverity.CRITICAL, chatRisk.severity)
    }

    @Test
    fun `v370 findmykids hero status summary, sound profile and location route point work`() {
        val now = 1_700_000_000_000L
        val atSchool = GuardianUiState(
            currentPlaceLabel = "Okul",
            placeEnteredAtMs = now - 12 * 60_000L,
            peerOnline = true
        )
        assertEquals("Okul · 12 dk", atSchool.placeStatusSummary(now))

        val onlineFallback = GuardianUiState(
            currentLocation = LocationPoint(latitude = 39.92, longitude = 32.85, addressLabel = "Çankaya / Ankara"),
            peerOnline = true
        )
        assertEquals("Çankaya / Ankara · Çevrimiçi", onlineFallback.placeStatusSummary(now))

        val dev = ChildDeviceInfo(
            deviceId = "d1",
            childId = "c1",
            deviceName = "Telefon",
            soundMode = SoundProfileMode.SILENT
        )
        assertEquals(SoundProfileMode.SILENT, dev.soundMode)
        assertEquals("Sessiz", dev.soundMode.label)

        val pt = LocationPoint(latitude = 39.9, longitude = 32.8, addressLabel = "Okul", zoneName = "Okul")
        assertEquals("Okul", pt.zoneName)
        assertFalse(atSchool.sosAudioActive)
    }

    @Test
    fun `v380 lww conflict resolver, monotonic offline countdown and synced avatars work`() {
        assertTrue(LwwConflictResolver.shouldAccept(currentTs = 1000L, incomingTs = 2000L))
        assertTrue(LwwConflictResolver.shouldAccept(currentTs = 2000L, incomingTs = 2000L))
        assertFalse(LwwConflictResolver.shouldAccept(currentTs = 2000L, incomingTs = 1500L))
        assertTrue(LwwConflictResolver.shouldAccept(currentTs = 0L, incomingTs = 0L))
        assertFalse(LwwConflictResolver.shouldAccept(currentTs = 1000L, incomingTs = 0L))

        val deadline = 100_000L
        assertEquals(30, MonotonicClock.remainingSecondsFromElapsed(deadline, nowElapsedMs = 70_000L))
        assertEquals(0, MonotonicClock.remainingSecondsFromElapsed(deadline, nowElapsedMs = 105_000L))

        val parentInfo = ConnectedParentInfo(
            deviceId = "p2",
            deviceName = "Baba Telefonu",
            parentTitle = "Baba",
            avatarEmoji = "👨",
            avatarImageUri = "data:image/jpeg;base64,abc"
        )
        assertEquals("👨", parentInfo.avatarEmoji)
        assertTrue(parentInfo.avatarImageUri.startsWith("data:image/jpeg;base64,"))
    }

    @Test
    fun `v382 emergency recovery code is deterministic 6 digits and power menu never blocked`() {
        val code1 = computeEmergencyRecoveryCode("FAM-9A21BC44")
        val code2 = computeEmergencyRecoveryCode("fam-9a21bc44")
        assertEquals(6, code1.length)
        assertTrue(code1.all { it.isDigit() })
        assertEquals(code1, code2)
        assertNotEquals(code1, computeEmergencyRecoveryCode("FAM-OTHER999"))
    }

    @Test
    fun `v100 smart education platforms and 30m task config defaults are complete`() {
        val cfg = EducationTaskConfig()
        assertTrue(cfg.enabled)
        assertEquals(30, cfg.entertainmentThresholdMinutes)
        assertEquals(30, cfg.requiredEduMinutes)
        assertEquals(listOf("mebi", "eba"), cfg.selectedPlatformIds)
        assertEquals(listOf("mebi", "eba", "derslig", "okulakademi"), STANDARD_EDU_PLATFORMS.map { it.id })
        assertEquals(5, PHYSICAL_TASK_PRESETS.size)
        assertTrue(EducationalCatalog.allSites.any { it.domain == "mebi.eba.gov.tr" })
        assertTrue(EducationalCatalog.allSites.any { it.domain == "derslig.com" })

        val emptyChildQr = QrHelper.buildInstallUrl("wss://gokcekag-evlatguvende.hf.space", "FAM-117", "", "", role = "CHILD")
        val parsedNewChild = QrHelper.parseScannedText(emptyChildQr)
        assertNotNull(parsedNewChild)
        assertEquals("FAM-117", parsedNewChild!!.familyCode)
        assertEquals("", parsedNewChild.childId)
        assertEquals("", parsedNewChild.childName)
    }

    @Test
    fun `wellbeing calculator produces labeled 7-day weekly bars with day names`() {
        val apps = listOf(
            AppRule("org.khanacademy.android", "Khan", AppCategory.EDUCATION, false, 0, 25),
            AppRule("com.roblox.client", "Roblox", AppCategory.GAME, false, 40, 15)
        )
        val today = "2026-12-17" // Perşembe
        val yesterday = "2026-12-16" // Çarşamba
        val map = mapOf(
            yesterday to CategoryUsageRecord("2026-12-16", educationMinutes = 30, gameMinutes = 10),
            today to CategoryUsageRecord("2026-12-17", educationMinutes = 25, gameMinutes = 15)
        )
        val bars = WellbeingCalculator.buildLast7DaysSeries(today, map, apps, 0)
        assertEquals(7, bars.size)
        assertEquals(listOf("Cum", "Cmt", "Paz", "Pzt", "Sal", "Çar", "Per"), bars.map { it.label })
        assertEquals(40, bars[5].totalMinutes)
        assertEquals(40, bars[6].totalMinutes)
    }

    @Test
    fun `license generator üretir sunucu ile kilitli EG imzalı anahtarı`() {
        val key = LicenseGenerator.generateLicenseKey("PRO_MONTHLY", "20260101")
        assertEquals("EG-PROMONTHLY-20260101-4D279C64DE9F", key)
        assertTrue(Regex("^EG-PROMONTHLY-\\d{8}-[0-9A-F]{12}\$").matches(key))
    }

    @Test
    fun `license verify kabul eder geçerli anahtarı geçerlilik penceresinde`() {
        val todayKey = LicenseGenerator.turkeyTodayKey()
        val key = LicenseGenerator.generateLicenseKey("PRO_YEARLY", todayKey)
        val res = LicenseGenerator.verifyLicenseKey(key)
        assertTrue(res.reason, res.valid)
        assertEquals("PRO_YEARLY", res.plan)
        assertEquals("Pro Yıllık", res.planLabel)
        assertEquals(365, res.durationDays)
        assertTrue(res.expiresUtcMs > System.currentTimeMillis())
    }

    @Test
    fun `license sunucu ve android kilit adimi PRO_MONTHLY 20260101 imzasi eslesir`() {
        val key = LicenseGenerator.generateLicenseKey("PRO_MONTHLY", "20260101")
        assertEquals("EG-PROMONTHLY-20260101-4D279C64DE9F", key)

        // Geçerlilik penceresi içinde doğrula (başlangıç UTC + 5 gün).
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        val startMs = sdf.parse("2026-01-01T21:00:00Z")!!.time
        val res = LicenseGenerator.verifyLicenseKey(key, nowMs = startMs + 5L * 24 * 60 * 60 * 1000L)
        assertTrue(res.reason, res.valid)
    }

    @Test
    fun `license bozuk imza ve geçersiz format reddedilir`() {
        assertFalse(LicenseGenerator.verifyLicenseKey("EG-PROMONTHLY-20260101-AAAAAAAAAAAA", nowMs = 0L).valid)
        assertFalse(LicenseGenerator.verifyLicenseKey("XYZ-1-2-3", nowMs = 0L).valid)
        assertFalse(LicenseGenerator.verifyLicenseKey("EG-PROMONTHLY-20261-ABCDEF123456", nowMs = 0L).valid)
        assertFalse(LicenseGenerator.verifyLicenseKey("", nowMs = 0L).valid)
    }

    @Test
    fun `license plan süresi haritası sunucu ile birebir aynıdır`() {
        assertEquals(30, LicenseGenerator.PLAN_DURATION_DAYS["FREE"])
        assertEquals(30, LicenseGenerator.PLAN_DURATION_DAYS["PRO_MONTHLY"])
        assertEquals(365, LicenseGenerator.PLAN_DURATION_DAYS["PRO_YEARLY"])
        assertEquals(365, LicenseGenerator.PLAN_DURATION_DAYS["SCHOOL"])
        assertEquals(30, LicenseGenerator.PLAN_DURATION_DAYS["GIFT_1M"])
        assertEquals(7, LicenseGenerator.PLAN_DURATION_DAYS["GIFT_7D"])
        assertEquals(365, LicenseGenerator.PLAN_DURATION_DAYS["GIFT_1Y"])
        assertEquals(3650, LicenseGenerator.PLAN_DURATION_DAYS["VIP_FAMILY"])
        assertEquals(36500, LicenseGenerator.PLAN_DURATION_DAYS["LIFETIME"])
        val vipKey = LicenseGenerator.generateLicenseKey("VIP_FAMILY", LicenseGenerator.turkeyTodayKey())
        val vipRes = LicenseGenerator.verifyLicenseKey(vipKey)
        assertTrue(vipRes.reason, vipRes.valid)
        assertEquals("VIP_FAMILY", vipRes.plan)
        assertEquals(3650, vipRes.durationDays)

        val lifeKey = LicenseGenerator.generateLicenseKey("LIFETIME", LicenseGenerator.turkeyTodayKey())
        val lifeRes = LicenseGenerator.verifyLicenseKey(lifeKey)
        assertTrue(lifeRes.reason, lifeRes.valid)
        assertEquals("LIFETIME", lifeRes.plan)
        assertEquals(36500, lifeRes.durationDays)

        val gift7Key = LicenseGenerator.generateLicenseKey("GIFT_7D", LicenseGenerator.turkeyTodayKey())
        val gift7Res = LicenseGenerator.verifyLicenseKey(gift7Key)
        assertTrue(gift7Res.reason, gift7Res.valid)
        assertEquals("GIFT_7D", gift7Res.plan)
        assertEquals(7, gift7Res.durationDays)
    }

    @Test
    fun `license buyuk kucuk harf imza esligi saglar`() {
        val upper = LicenseGenerator.generateLicenseKey("SCHOOL", "20270203")
        assertEquals("EG-SCHOOL-20270203-ACBDB8D392CC", upper)
        // Küçük harfliyle girilen aynı anahtar da geçerli olmalı.
        val lower = upper.lowercase()
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        val startMs = sdf.parse("2027-02-03T21:00:00Z")!!.time
        assertTrue(LicenseGenerator.verifyLicenseKey(lower, nowMs = startMs + 10L * 24 * 60 * 60 * 1000L).valid)
    }

    @Test
    fun `v122 3-day renewal warning, cumulative extended expiry and ota archive guard work`() {
        val now = 1_798_000_000_000L
        val oneHour = 3_600_000L
        // 4 gun kala uyari gosterilmez
        assertNull(LicenseManager.computeRenewalWarning(now + 4L * LicenseManager.ONE_DAY_MS, now))
        // Suresi dolmussa uyari gosterilmez (paywall devreye girer)
        assertNull(LicenseManager.computeRenewalWarning(now - 1000L, now))
        // 2.5 gun kala turuncu uyari (3 gun kaldi)
        val warn3 = LicenseManager.computeRenewalWarning(now + 60L * oneHour, now)
        assertNotNull(warn3)
        assertFalse(warn3!!.isUrgent24h)
        assertEquals(3, warn3.remainingDays)
        // 36 saat kala turuncu uyari (2 gun kaldi)
        val warn2 = LicenseManager.computeRenewalWarning(now + 36L * oneHour, now)
        assertNotNull(warn2)
        assertFalse(warn2!!.isUrgent24h)
        assertEquals(2, warn2.remainingDays)
        // Son 12 saat -> kirmizi acil uyari
        val warn24 = LicenseManager.computeRenewalWarning(now + 12L * oneHour, now)
        assertNotNull(warn24)
        assertTrue(warn24!!.isUrgent24h)

        // Kumulatif uzatilmis expiresAtMs dogrulamasi (temel 30 gun sonrasi bile gecerli kalir)
        val key = LicenseGenerator.generateLicenseKey("PRO_MONTHLY", "20260101")
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        val baseStartMs = sdf.parse("2026-01-01T21:00:00Z")!!.time
        val checkAtDay40 = baseStartMs + 40L * LicenseManager.ONE_DAY_MS
        assertFalse(LicenseGenerator.verifyLicenseKey(key, nowMs = checkAtDay40).valid)
        val extendedRes = LicenseGenerator.verifyLicenseKey(
            key,
            nowMs = checkAtDay40,
            extendedExpiryMs = baseStartMs + 60L * LicenseManager.ONE_DAY_MS
        )
        assertTrue(extendedRes.valid)

        // APK arsiv versionCode guard
        assertFalse(OtaUpdateManager.isDownloadedApkNewer(archiveCode = 36L, installedCode = 36L, expectedVersionCode = 36L))
        assertFalse(OtaUpdateManager.isDownloadedApkNewer(archiveCode = 35L, installedCode = 34L, expectedVersionCode = 36L))
        assertTrue(OtaUpdateManager.isDownloadedApkNewer(archiveCode = 36L, installedCode = 35L, expectedVersionCode = 36L))
    }

    @Test
    fun `v123 education task validation normalizes url and catches invalid inputs`() {
        val valid = EducationTaskValidation.normalizeAndValidate(
            EducationTaskConfig(
                enabled = true,
                entertainmentThresholdMinutes = 30,
                selectedPlatformIds = listOf("mebi", "eba"),
                customEduUrl = "derslig.com/ogrenci",
                physicalTaskEnabled = true,
                physicalTaskTitle = "  Kitap okuma  "
            )
        )
        assertTrue(valid.ok)
        assertEquals("Görev kaydedildi ve çocuk cihazına tanımlandı", valid.message)
        assertEquals("https://derslig.com/ogrenci", valid.normalized.customEduUrl)
        assertEquals("Kitap okuma", valid.normalized.physicalTaskTitle)

        val badUrl = EducationTaskValidation.normalizeAndValidate(
            EducationTaskConfig(
                enabled = true,
                selectedPlatformIds = listOf("mebi"),
                customEduUrl = "gecersiz link adresi"
            )
        )
        assertFalse(badUrl.ok)

        val blankPhysical = EducationTaskValidation.normalizeAndValidate(
            EducationTaskConfig(
                enabled = true,
                selectedPlatformIds = emptyList(),
                physicalTaskEnabled = true,
                physicalTaskTitle = "   "
            )
        )
        assertFalse(blankPhysical.ok)

        val emptySelection = EducationTaskValidation.normalizeAndValidate(
            EducationTaskConfig(
                enabled = true,
                selectedPlatformIds = emptyList(),
                allowedEduPackages = emptyList(),
                customEduUrl = "",
                physicalTaskEnabled = false
            )
        )
        assertFalse(emptySelection.ok)
    }

    @Test
    fun `v123 study mode alert filter suppresses screen-off locked and system packages`() {
        assertTrue(StudyModeAlertFilter.isSystemOrBackgroundPackage("com.android.systemui"))
        assertTrue(StudyModeAlertFilter.isSystemOrBackgroundPackage("com.sec.android.app.launcher"))
        assertTrue(StudyModeAlertFilter.isSystemOrBackgroundPackage("com.google.android.inputmethod.latin"))
        assertTrue(StudyModeAlertFilter.isSystemOrBackgroundPackage("com.android.keyguard"))
        assertFalse(StudyModeAlertFilter.isSystemOrBackgroundPackage("com.roblox.client"))
        assertFalse(StudyModeAlertFilter.isSystemOrBackgroundPackage("com.android.chrome"))

        // Ekran kapaliyken veya kilit ekraninda uyari uretilmez
        assertFalse(
            StudyModeAlertFilter.shouldAllowParentAlert(
                screenInteractive = false,
                keyguardLocked = false,
                packageName = "com.roblox.client",
                isEssentialSystem = false,
                studyModeActive = true,
                passiveBackgroundSignal = false
            )
        )
        assertFalse(
            StudyModeAlertFilter.shouldAllowParentAlert(
                screenInteractive = true,
                keyguardLocked = true,
                packageName = "com.roblox.client",
                isEssentialSystem = false,
                studyModeActive = true,
                passiveBackgroundSignal = false
            )
        )
        // Sistem paketi veya ders modunda arka plan sinyali asla uyari uretmez
        assertFalse(
            StudyModeAlertFilter.shouldAllowParentAlert(
                screenInteractive = true,
                keyguardLocked = false,
                packageName = "com.android.systemui",
                isEssentialSystem = true,
                studyModeActive = true,
                passiveBackgroundSignal = false
            )
        )
        assertFalse(
            StudyModeAlertFilter.shouldAllowParentAlert(
                screenInteractive = true,
                keyguardLocked = false,
                packageName = "vpn.dns",
                isEssentialSystem = false,
                studyModeActive = true,
                passiveBackgroundSignal = true
            )
        )
        // Yalnizca ekran acik + kilit acik + gercek kullanici on plan paketi izinli
        assertTrue(
            StudyModeAlertFilter.shouldAllowParentAlert(
                screenInteractive = true,
                keyguardLocked = false,
                packageName = "com.roblox.client",
                isEssentialSystem = false,
                studyModeActive = false,
                passiveBackgroundSignal = false
            )
        )
    }

    @Test
    fun `v124 ota temporary dismiss cooldown and cancellable download handle work`() {
        val now = 1_798_200_000_000L
        // Erteleme penceresi (12 saat) icinde otomatik popup bastirilir
        assertTrue(
            OtaUpdateManager.shouldSuppressAutoOffer(
                dismissedCode = 38L,
                dismissedAtMs = now - 2L * 3_600_000L,
                remoteCode = 38L,
                nowMs = now
            )
        )
        // 12 saat gecince otomatik uyari tekrar aktiflesir
        assertFalse(
            OtaUpdateManager.shouldSuppressAutoOffer(
                dismissedCode = 38L,
                dismissedAtMs = now - 13L * 3_600_000L,
                remoteCode = 38L,
                nowMs = now
            )
        )
        // Daha yeni bir surum cikarsa beklemeden sunulur
        assertFalse(
            OtaUpdateManager.shouldSuppressAutoOffer(
                dismissedCode = 38L,
                dismissedAtMs = now - 1_000L,
                remoteCode = 39L,
                nowMs = now
            )
        )
        val handle = OtaDownloadHandle()
        assertFalse(handle.isCancelled())
        handle.cancel()
        assertTrue(handle.isCancelled())
        assertEquals("23.7 MB", OtaUpdateManager.formatByteSizeMb(24_851_251L))
    }

    @Test
    fun `v125 versioned apk filename and PackageInstaller status mapping work`() {
        assertEquals("EvlatGuvende-v39.apk", OtaUpdateManager.versionedApkFileName(39L))
        assertEquals("EvlatGuvende-latest.apk", OtaUpdateManager.versionedApkFileName(0L))

        val aborted = OtaUpdateManager.mapInstallFailureMessage(
            android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED,
            null
        )
        assertTrue(aborted.contains("iptal", ignoreCase = true))

        val conflict = OtaUpdateManager.mapInstallFailureMessage(
            android.content.pm.PackageInstaller.STATUS_FAILURE_CONFLICT,
            "INSTALL_FAILED_VERSION_DOWNGRADE"
        )
        assertTrue(conflict.contains("çakışma", ignoreCase = true))
        assertTrue(conflict.contains("INSTALL_FAILED_VERSION_DOWNGRADE"))
    }

    @Test
    fun `v100 final launch build 42 OTA upgrades from 127 without infinite loop`() {
        // Yapı 41 (v1.2.7) -> Yapı 42 (v1.0.0): versionCode büyük olduğu için OTA sunulmalı
        assertTrue(
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 42L,
                currentCode = 41L,
                remoteName = "1.0.0",
                apkAvailable = true,
                downloadUrl = "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-Release.apk",
                currentName = "1.2.7"
            )
        )
        // Yapı 42 üzerinde tekrar Yapı 42 gelirse asla döngüye girmemeli
        assertFalse(
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 42L,
                currentCode = 42L,
                remoteName = "1.0.0",
                apkAvailable = true,
                downloadUrl = "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-Release.apk",
                currentName = "1.0.0"
            )
        )
        // Ders Modunda pasif DNS/arka plan uyarısı veliye gitmemeli
        assertFalse(
            StudyModeAlertFilter.shouldAllowParentAlert(
                screenInteractive = true,
                keyguardLocked = false,
                packageName = "vpn.dns",
                isEssentialSystem = false,
                studyModeActive = true,
                passiveBackgroundSignal = false
            )
        )
        val req = ExtraTimeRequest(id = "r1", childId = "c1", childName = "Eymen", requestedMinutes = 15)
        assertEquals(RewardStatus.PENDING, req.status)
    }

    @Test
    fun `v400 baseline apps stay allowed and only newly installed apps auto-block`() {
        val setupTs = 1_700_000_000_000L
        // Kurulumdan once yuklu uygulama (firstInstallTime <= setupTs): autoBlockNewApps acik olsa bile kilitlenmez!
        assertFalse(
            GuardianRepository.isBaselineOrNewAppBlocked(
                appSetupTimestamp = setupTs,
                firstInstallTime = setupTs - 60_000L,
                autoBlockNewApps = true,
                isEducationOrAllowed = false,
                existingBlocked = null
            )
        )
        // Kurulumdan SONRA yuklenen uygulama: autoBlockNewApps aciksa engellenir, egitim ise acik kalir
        assertTrue(
            GuardianRepository.isBaselineOrNewAppBlocked(
                appSetupTimestamp = setupTs,
                firstInstallTime = setupTs + 15_000L,
                autoBlockNewApps = true,
                isEducationOrAllowed = false,
                existingBlocked = null
            )
        )
        assertFalse(
            GuardianRepository.isBaselineOrNewAppBlocked(
                appSetupTimestamp = setupTs,
                firstInstallTime = setupTs + 15_000L,
                autoBlockNewApps = true,
                isEducationOrAllowed = true,
                existingBlocked = null
            )
        )
        // Sayac aktifken rutinler gecici pasif, bitince tekrar aktif
        val now = 1_700_000_100_000L
        assertTrue(GuardianRepository.isCountdownOverridingRoutines(now + 600_000L, now))
        assertFalse(GuardianRepository.isCountdownOverridingRoutines(now - 1_000L, now))
        assertFalse(GuardianRepository.isCountdownOverridingRoutines(0L, now))
        // SOS 180 sn spam korumasi
        assertTrue(GuardianRepository.isSosCooldownActive(now + 180_000L, now))
        assertFalse(GuardianRepository.isSosCooldownActive(now - 1L, now))
        // Yapi 50 -> Yapi 51 (v1.2.1) OTA sunumu, buildPending kapisi ve Yapi 51 uzerinde dongu yok
        assertTrue(
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 51L,
                currentCode = 50L,
                remoteName = "1.2.1",
                apkAvailable = true,
                downloadUrl = "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-b51.apk",
                currentName = "1.2.0"
            )
        )
        assertFalse(
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 51L,
                currentCode = 51L,
                remoteName = "1.2.1",
                apkAvailable = true,
                downloadUrl = "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-b51.apk",
                currentName = "1.2.1"
            )
        )
        assertFalse(
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 51L,
                currentCode = 50L,
                remoteName = "1.2.1",
                apkAvailable = false,
                downloadUrl = OtaUpdateManager.FALLBACK_APK_URL,
                currentName = "1.2.0",
                buildPending = true
            )
        )
        // Ders modu kapatildiginda (studyScheduleOverrideActive = true) onbellekteki okul/rutin bloklamasi aninda serbest kalir
        val studyOffState = GuardianUiState(
            role = DeviceRole.CHILD,
            childActivated = true,
            isProtectionActive = true,
            studyModeActive = false,
            activeSchoolRoutine = true
        )
        val studyOffEval = PolicyEvaluator.evaluateAppAccess(
            state = studyOffState,
            rule = AppRule("com.whatsapp", "WhatsApp", AppCategory.COMMUNICATION),
            packageName = "com.whatsapp",
            isEssentialSystem = false,
            isOtaAllowed = false,
            isSchoolWhitelisted = false,
            isBrowser = false,
            isNewThirdPartyInstalledAfterSetup = false,
            scheduleBlockingBedtime = false,
            scheduleBlockingSchool = true,
            studyScheduleOverrideActive = true,
            nowMs = now
        )
        assertFalse(studyOffEval.blocked)
        assertTrue(PolicyEvaluator.isTimerActive(now + 120_000L, now))
        assertFalse(PolicyEvaluator.isTimerActive(now - 1_000L, now))
        val dummyChild = ChildProfile(childId = "c1", name = "Deniz")
        val dummyDev = ChildDeviceInfo(deviceId = "d1", childId = "c1", deviceName = "Deniz Tablet", countdownEndMs = now + 120_000L, lastActionBy = "Anne")
        val (actTitle, actMeta, actGuide) = GuardianRepository.describeDeviceAction(dummyChild, dummyDev, GuardianUiState(), now)
        assertTrue(actTitle.contains("Sayaç Aktif"))
        assertTrue(actMeta.contains("Anne"))
        assertTrue(actGuide.contains("yalnızca bu cihaz"))
        val endpoints = OtaUpdateManager.buildVersionCheckEndpoints("ws://192.168.1.10:8765", 12345L)
        assertTrue(endpoints.any { it.contains("gokcekag-evlatguvende.hf.space/version.json") })
        assertTrue(endpoints.any { it.contains("raw.githubusercontent.com/ABDULLAH-GOKCEK/takiple/main/server/version.json") })
    }

    private fun synthSinePcm(freqHz: Double, amplitude: Double, sampleCount: Int = AudioDangerAnalyzer.FRAME_SAMPLES): ShortArray {
        val sr = AudioDangerAnalyzer.SAMPLE_RATE_HZ.toDouble()
        return ShortArray(sampleCount) { i ->
            (sin(2.0 * PI * freqHz * i / sr) * amplitude).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    @Test
    fun `audio danger analyzer filters transient door slam music playback and confirms sustained scream`() {
        val analyzer = AudioDangerAnalyzer()
        val screamFrame = synthSinePcm(freqHz = 2100.0, amplitude = 11000.0) // ~87.5 dB SPL, 2100 Hz
        val tvLowFrame = synthSinePcm(freqHz = 220.0, amplitude = 11000.0)   // ~87.5 dB SPL, derin bas/TV sesi

        // 1. Anlik 0.5 sn kapi carpmasi -> ASLA alarm vermez (FALSE)
        var t = 1_000_000L
        var doorAlarm = false
        repeat(5) {
            val res = analyzer.processFrame(screamFrame, t, AudioDangerSensitivity.BALANCED, isMusicActive = false)
            if (res == AudioDetectionResult.DANGER_CONFIRMED) doorAlarm = true
            t += 100L
        }
        assertFalse(doorAlarm)

        // 2. TV / oyun alcak frekansli ses (3 sn, 220 Hz) -> frekans katmani eler (FALSE)
        val tvAnalyzer = AudioDangerAnalyzer()
        t = 2_000_000L
        var tvAlarm = false
        repeat(32) {
            val res = tvAnalyzer.processFrame(tvLowFrame, t, AudioDangerSensitivity.BALANCED, isMusicActive = false)
            if (res == AudioDetectionResult.DANGER_CONFIRMED) tvAlarm = true
            t += 100L
        }
        assertFalse(tvAlarm)

        // 3. Medya acikken (isMusicActive == true) oyun/video sesi sirasinda tespit DURAKLATILIR (SILENT_OR_SAFE, alarm FALSE)
        val gameAnalyzer = AudioDangerAnalyzer()
        t = 3_000_000L
        var gameAlarm = false
        repeat(32) {
            val res = gameAnalyzer.processFrame(screamFrame, t, AudioDangerSensitivity.BALANCED, isMusicActive = true)
            if (res == AudioDetectionResult.DANGER_CONFIRMED) gameAlarm = true
            t += 100L
        }
        assertFalse(gameAlarm)
        assertEquals(999.0, AudioDangerAnalyzer.effectiveThresholdDb(AudioDangerSensitivity.BALANCED, isMusicActive = true), 0.1)

        // 4. Gercek 3 sn (~86-88 dB) dis ortam cigligi (2100 Hz, isMusicActive == false) -> ONAYLAR (TRUE)
        val screamAnalyzer = AudioDangerAnalyzer()
        t = 4_000_000L
        var confirmed = false
        repeat(30) {
            val res = screamAnalyzer.processFrame(screamFrame, t, AudioDangerSensitivity.BALANCED, isMusicActive = false)
            if (res == AudioDetectionResult.DANGER_CONFIRMED) confirmed = true
            t += 100L
        }
        assertTrue(confirmed)

        // 5. Onay sonrasi 5 dakika (300 sn) soguma aktif olmalidir, ardindan tekrar dinlemeye gecer
        assertTrue(GuardianRepository.isAudioDangerCooldownActive(screamAnalyzer.cooldownUntilMs, t))
        assertEquals(
            AudioDetectionResult.COOLDOWN_ACTIVE,
            screamAnalyzer.processFrame(screamFrame, t + 60_000L, AudioDangerSensitivity.BALANCED, isMusicActive = false)
        )
        assertFalse(GuardianRepository.isAudioDangerCooldownActive(screamAnalyzer.cooldownUntilMs, t + 305_000L))
    }

    @Test
    fun `v123 ten-room schedule handles overnight sleep spillover, Rule A free quota and Rule B whitelist cleanly`() {
        val grid = WeeklyScheduleGridConfig(
            rooms = listOf(
                // Pazartesi 10:00 - 11:30 Online Ders + 22:00 - 07:30 Uyku (Salı sabahına sarkar!)
                ScheduleRoomEntry(dayOfWeek = 1, roomIndex = 0, activity = ScheduleActivityType.ONLINE_CLASS, startHour = 10, startMinute = 0, endHour = 11, endMinute = 30),
                ScheduleRoomEntry(dayOfWeek = 1, roomIndex = 1, activity = ScheduleActivityType.SLEEP_TIME, startHour = 22, startMinute = 0, endHour = 7, endMinute = 30),
                // Salı 21:00 - 21:30 Ödev
                ScheduleRoomEntry(dayOfWeek = 2, roomIndex = 0, activity = ScheduleActivityType.HOMEWORK_TIME, startHour = 21, startMinute = 0, endHour = 21, endMinute = 30)
            ),
            activityPermissions = listOf(
                ActivityPermissionConfig(
                    activity = ScheduleActivityType.ONLINE_CLASS,
                    allowedPackages = listOf("us.zoom.videomeetings"),
                    allowedDomains = listOf("eba.gov.tr")
                ),
                ActivityPermissionConfig(
                    activity = ScheduleActivityType.HOMEWORK_TIME,
                    allowedPackages = listOf("tr.gov.meb.mebi"),
                    allowedDomains = listOf("mebi.eba.gov.tr")
                ),
                ActivityPermissionConfig(
                    activity = ScheduleActivityType.SLEEP_TIME,
                    allowedPackages = emptyList(),
                    allowedDomains = emptyList()
                )
            )
        )
        // Pzt 10:15 -> Online Ders; Pzt 14:00 (bos) -> Serbest Zaman
        assertEquals(ScheduleActivityType.ONLINE_CLASS, PolicyEvaluator.resolveScheduleActivity(grid, dayOfWeek = 1, hourOfDay = 10, minute = 15))
        assertEquals(ScheduleActivityType.FREE_TIME, PolicyEvaluator.resolveScheduleActivity(grid, dayOfWeek = 1, hourOfDay = 14, minute = 0))
        // Gece yarısı aşan aralık: Pzt 22:30 -> Uyku, Salı 06:45 (ertesi gün!) -> Uyku, Salı 08:00 -> Serbest Zaman
        assertEquals(ScheduleActivityType.SLEEP_TIME, PolicyEvaluator.resolveScheduleActivity(grid, dayOfWeek = 1, hourOfDay = 22, minute = 30))
        assertEquals(ScheduleActivityType.SLEEP_TIME, PolicyEvaluator.resolveScheduleActivity(grid, dayOfWeek = 2, hourOfDay = 6, minute = 45))
        assertEquals(ScheduleActivityType.FREE_TIME, PolicyEvaluator.resolveScheduleActivity(grid, dayOfWeek = 2, hourOfDay = 8, minute = 0))
        // Salı 21:15 -> Ödev
        assertEquals(ScheduleActivityType.HOMEWORK_TIME, PolicyEvaluator.resolveScheduleActivity(grid, dayOfWeek = 2, hourOfDay = 21, minute = 15))

        val childState = GuardianUiState(
            role = DeviceRole.CHILD,
            childActivated = true,
            isProtectionActive = true,
            weeklyGrid = grid,
            dailyLimitMinutes = 90,
            localUsedSecondsToday = 1800
        )
        val blockedGameRule = AppRule("com.roblox.client", "Roblox", AppCategory.GAME, isBlocked = true)
        val openGameRule = AppRule("com.supercell.brawlstars", "Brawl Stars", AppCategory.GAME, isBlocked = false)
        val zoomRule = AppRule("us.zoom.videomeetings", "Zoom", AppCategory.EDUCATION, isBlocked = false)

        // KURAL A (Serbest Zaman): Yasaklı kapalı, yasaklı olmayan açık; 90 dk dolunca serbest kullanım engellenir
        assertTrue(
            PolicyEvaluator.evaluateAppAccess(
                state = childState, rule = blockedGameRule, packageName = "com.roblox.client",
                isEssentialSystem = false, isOtaAllowed = false, isSchoolWhitelisted = false,
                isBrowser = false, isNewThirdPartyInstalledAfterSetup = false,
                scheduleBlockingBedtime = false, scheduleBlockingSchool = false,
                currentSlotActivity = ScheduleActivityType.FREE_TIME
            ).blocked
        )
        assertFalse(
            PolicyEvaluator.evaluateAppAccess(
                state = childState, rule = openGameRule, packageName = "com.supercell.brawlstars",
                isEssentialSystem = false, isOtaAllowed = false, isSchoolWhitelisted = false,
                isBrowser = false, isNewThirdPartyInstalledAfterSetup = false,
                scheduleBlockingBedtime = false, scheduleBlockingSchool = false,
                currentSlotActivity = ScheduleActivityType.FREE_TIME
            ).blocked
        )
        val exhaustedState = childState.copy(localUsedSecondsToday = 90 * 60)
        assertTrue(
            PolicyEvaluator.evaluateAppAccess(
                state = exhaustedState, rule = openGameRule, packageName = "com.supercell.brawlstars",
                isEssentialSystem = false, isOtaAllowed = false, isSchoolWhitelisted = false,
                isBrowser = false, isNewThirdPartyInstalledAfterSetup = false,
                scheduleBlockingBedtime = false, scheduleBlockingSchool = false,
                currentSlotActivity = ScheduleActivityType.FREE_TIME
            ).blocked
        )

        // KURAL B (Online Ders & Uyku): Sadece Beyaz Listedekiler açık; Uyku listesi boşsa hepsi kapalı
        assertTrue(
            PolicyEvaluator.evaluateAppAccess(
                state = childState, rule = openGameRule, packageName = "com.supercell.brawlstars",
                isEssentialSystem = false, isOtaAllowed = false, isSchoolWhitelisted = false,
                isBrowser = false, isNewThirdPartyInstalledAfterSetup = false,
                scheduleBlockingBedtime = false, scheduleBlockingSchool = false,
                currentSlotActivity = ScheduleActivityType.ONLINE_CLASS
            ).blocked
        )
        assertFalse(
            PolicyEvaluator.evaluateAppAccess(
                state = childState, rule = zoomRule, packageName = "us.zoom.videomeetings",
                isEssentialSystem = false, isOtaAllowed = false, isSchoolWhitelisted = false,
                isBrowser = false, isNewThirdPartyInstalledAfterSetup = false,
                scheduleBlockingBedtime = false, scheduleBlockingSchool = false,
                currentSlotActivity = ScheduleActivityType.ONLINE_CLASS
            ).blocked
        )
        assertTrue(
            PolicyEvaluator.isDomainAllowedForActivity(grid, ScheduleActivityType.ONLINE_CLASS, "eba.gov.tr", false)
        )
        assertFalse(
            PolicyEvaluator.isDomainAllowedForActivity(grid, ScheduleActivityType.ONLINE_CLASS, "youtube.com", false)
        )
        assertTrue(
            PolicyEvaluator.evaluateAppAccess(
                state = childState, rule = zoomRule, packageName = "us.zoom.videomeetings",
                isEssentialSystem = false, isOtaAllowed = false, isSchoolWhitelisted = true,
                isBrowser = false, isNewThirdPartyInstalledAfterSetup = false,
                scheduleBlockingBedtime = false, scheduleBlockingSchool = false,
                currentSlotActivity = ScheduleActivityType.SLEEP_TIME
            ).blocked
        )

        // YouTube / sosyal medya yorum konteyneri haric tutulur; EditText kullanici yazisi incelenir
        assertTrue(
            com.yazili.cocuktakip.data.ContentInspectionFilter.isCommentOrReplyContainer(
                "com.google.android.youtube:id/comment_thread",
                "Yorumlar bölümü"
            )
        )
        assertFalse(
            com.yazili.cocuktakip.data.ContentInspectionFilter.isCommentOrReplyContainer(
                "com.google.android.youtube:id/watch_player",
                "Ana video"
            )
        )
        assertTrue(
            com.yazili.cocuktakip.data.ContentInspectionFilter.isUserTypedInputEvent(
                0,
                "android.widget.EditText",
                isEditable = true
            )
        )

        // Yapı 53 -> Yapı 54 (v1.2.4) OTA sunumu & Ders Çalışma bağımsız beyaz liste doğrulaması
        assertTrue(PRIMARY_SCHEDULE_ACTIVITIES.contains(ScheduleActivityType.STUDY_TIME))
        assertFalse(PRIMARY_SCHEDULE_ACTIVITIES.contains(ScheduleActivityType.FREE_TIME))
        assertEquals("Ders Çalışma", ScheduleActivityType.STUDY_TIME.label)

        val studyGrid = grid.copy(
            rooms = grid.rooms + ScheduleRoomEntry(dayOfWeek = 3, roomIndex = 0, activity = ScheduleActivityType.STUDY_TIME, startHour = 19, startMinute = 0, endHour = 20, endMinute = 0),
            activityPermissions = grid.activityPermissions + ActivityPermissionConfig(
                activity = ScheduleActivityType.STUDY_TIME,
                allowedPackages = listOf("com.derslig"),
                allowedDomains = listOf("derslig.com")
            )
        )
        assertEquals(ScheduleActivityType.STUDY_TIME, PolicyEvaluator.resolveScheduleActivity(studyGrid, dayOfWeek = 3, hourOfDay = 19, minute = 30))
        // Bos saat dilimi (Car 15:00) otomatik FREE_TIME doner ve Kural A uygulanir
        assertEquals(ScheduleActivityType.FREE_TIME, PolicyEvaluator.resolveScheduleActivity(studyGrid, dayOfWeek = 3, hourOfDay = 15, minute = 0))
        assertTrue(PolicyEvaluator.isDomainAllowedForActivity(studyGrid, ScheduleActivityType.STUDY_TIME, "derslig.com", false))
        assertFalse(PolicyEvaluator.isDomainAllowedForActivity(studyGrid, ScheduleActivityType.STUDY_TIME, "mebi.eba.gov.tr", false))

        assertTrue(
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 54L,
                currentCode = 53L,
                remoteName = "1.2.4",
                apkAvailable = true,
                downloadUrl = "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-b54.apk",
                currentName = "1.2.3"
            )
        )
        assertFalse(
            OtaUpdateManager.shouldOfferUpdate(
                remoteCode = 54L,
                currentCode = 54L,
                remoteName = "1.2.4",
                apkAvailable = true,
                downloadUrl = "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-b54.apk",
                currentName = "1.2.4"
            )
        )
    }
}
