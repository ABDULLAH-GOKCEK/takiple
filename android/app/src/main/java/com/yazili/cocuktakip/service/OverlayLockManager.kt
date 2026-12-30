package com.yazili.cocuktakip.service

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.yazili.cocuktakip.R
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.MonotonicClock

/**
 * Çocuk cihazındaki pencere üstü (SYSTEM_ALERT_WINDOW) görünümlerini yönetir:
 * 1. Tam Cihaz Kilidi (PIN ile kilidi aç + klavye odak korumalı).
 * 2. Akıllı Uyarı Ekranı (yasaklı/süresi dolmuş uygulama açıldığında ana ekrana dönüp bilgi verir).
 * 3. Dokunma geçiren yüzen köşe geri sayım sayacı (oyun/video oynarken son 1 dakikada engel oluşturmaz).
 */
object OverlayLockManager {
    private var lockView: View? = null
    private var reasonTextView: TextView? = null
    private var pinEditText: EditText? = null

    private var smartWarningView: View? = null
    private var countdownCornerView: TextView? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    fun isShowing(): Boolean = lockView != null && lockView?.isAttachedToWindow == true

    // Madde 4: "Ana Ekrana Dön" sonsuz döngü koruması — aynı saniye içinde tekrar
    // kilit gösterimi istenirse (HOME → gate → HOME) ilk gösterim korunur, yeni
    // gösterim bastırılır. Ayrıca kısa süre önce HOME'a dönülmüşse kilit tekrar
    // çekilmez; kullanıcı kilit ekranında kalması gereken durumda PIN/SOS ile
    // kurtulur.
    @Volatile
    private var lastHomeRedirectMs: Long = 0L

    @Volatile
    private var lastHomeRedirectPkg: String = ""

    @Volatile
    private var lastLockShowMs: Long = 0L

    @Volatile
    private var powerMenuSuppressUntilMs: Long = 0L

    @Volatile
    private var powerMenuSuppressedAtMs: Long = 0L

    @Volatile
    private var isTamperPinMode: Boolean = false

    @Volatile
    private var renderedTamperPinMode: Boolean? = null

    @Volatile
    private var tamperCancelAction: (() -> Unit)? = null

    private const val HOME_REDIRECT_COOLDOWN_MS = 2200L
    private const val LOCK_RESHOW_SUPPRESS_MS = 1500L

    fun noteHomeRedirect(pkg: String = "") {
        lastHomeRedirectMs = System.currentTimeMillis()
        lastHomeRedirectPkg = pkg
    }

    fun wasRecentHomeRedirect(pkg: String = ""): Boolean {
        if (System.currentTimeMillis() - lastHomeRedirectMs >= HOME_REDIRECT_COOLDOWN_MS) return false
        return pkg.isBlank() || lastHomeRedirectPkg.isBlank() || pkg == lastHomeRedirectPkg
    }

    fun shouldSuppressLockReshow(): Boolean {
        val since = System.currentTimeMillis() - lastLockShowMs
        return since in 0..LOCK_RESHOW_SUPPRESS_MS
    }

    fun markLockShown() {
        lastLockShowMs = System.currentTimeMillis()
    }

    /** Madde 13 & v3.8.2: Fiziksel güç menüsü (Power Dialog / Shutdown) açıkken kilidi geçici gizler. */
    fun allowsPhysicalPowerButton(context: Context): Boolean = true

    fun isPowerMenuSuppressed(): Boolean = MonotonicClock.elapsedRealtimeMs() < powerMenuSuppressUntilMs

    fun canReassertAfterPowerMenu(): Boolean {
        val now = MonotonicClock.elapsedRealtimeMs()
        return powerMenuSuppressUntilMs > 0L && (now - powerMenuSuppressedAtMs) >= 650L
    }

    fun clearPowerMenuSuppression() {
        powerMenuSuppressUntilMs = 0L
        powerMenuSuppressedAtMs = 0L
    }

    fun suppressForPowerMenu(context: Context, durationMs: Long = 10_000L) {
        val now = MonotonicClock.elapsedRealtimeMs()
        powerMenuSuppressedAtMs = now
        powerMenuSuppressUntilMs = now + durationMs
        hide(context)
        hideSmartAppWarning(context)
        mainHandler.postDelayed({
            val repo = runCatching { GuardianRepository.get(context) }.getOrNull() ?: return@postDelayed
            val st = repo.state.value
            if (MonotonicClock.elapsedRealtimeMs() >= powerMenuSuppressUntilMs &&
                st.role == com.yazili.cocuktakip.model.DeviceRole.CHILD &&
                st.isDeviceLocked &&
                !st.isManualUnlocked &&
                !repo.isCountdownOverrideActive(st)
            ) {
                presentUnifiedLock(context, st.lockReason, repo)
            }
        }, durationMs + 250L)
    }

    fun reassertLockAfterPowerMenu(context: Context, repo: GuardianRepository) {
        clearPowerMenuSuppression()
        val st = repo.state.value
        if (st.role == com.yazili.cocuktakip.model.DeviceRole.CHILD &&
            st.isDeviceLocked &&
            !st.isManualUnlocked &&
            !repo.isCountdownOverrideActive(st)
        ) {
            presentUnifiedLock(context, st.lockReason, repo)
        }
    }

    fun showTamperPinLock(context: Context, reason: String, onCancelToHome: (() -> Unit)? = null) {
        showLock(context, reason, tamperPinMode = true, onCancelToHome = onCancelToHome)
    }

    /**
     * Uygulama ön plandaysa Compose `DeviceLockedScreen` gösterilir ve çift overlay bindirilmez;
     * arka planda başka uygulama açıksa tek bir birleşik overlay kilidi (izin yoksa Activity) açılır.
     */
    fun presentUnifiedLock(context: Context, reason: String, repo: GuardianRepository) {
        if (isPowerMenuSuppressed()) return
        if (repo.isAppInForeground) {
            hideIfNotTamper(context)
            return
        }
        if (Settings.canDrawOverlays(context)) {
            showLock(context, reason, tamperPinMode = false)
        } else if (!wasRecentHomeRedirect() && shouldSuppressLockReshow().not()) {
            markLockShown()
            val lockIntent = Intent(context, com.yazili.cocuktakip.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            }
            runCatching { context.startActivity(lockIntent) }
        }
    }

    fun hideIfNotTamper(context: Context) {
        mainHandler.post {
            val existing = lockView ?: return@post
            if (isTamperPinMode) return@post
            runCatching {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                pinEditText?.windowToken?.let { imm.hideSoftInputFromWindow(it, 0) }
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                wm.removeView(existing)
            }
            lockView = null
            reasonTextView = null
            pinEditText = null
            renderedTamperPinMode = null
            isTamperPinMode = false
            tamperCancelAction = null
        }
    }

    fun showLock(
        context: Context,
        reason: String,
        tamperPinMode: Boolean = false,
        onCancelToHome: (() -> Unit)? = null
    ) {
        if (isPowerMenuSuppressed()) return
        if (!tamperPinMode && wasRecentHomeRedirect() && isShowing()) return
        if (isShowing() && renderedTamperPinMode == tamperPinMode && shouldSuppressLockReshow()) return
        markLockShown()
        val displayReason = reason.ifBlank {
            if (tamperPinMode) {
                "Kaldırma, durdurma veya izin değişikliği için Veli PIN kodunu girin."
            } else {
                "Dinlenme / Mola zamanı. Veli cihaz kilidini açana veya PIN girene kadar bekleyiniz."
            }
        }
        mainHandler.post {
            if (isPowerMenuSuppressed()) return@post
            if (!Settings.canDrawOverlays(context)) return@post
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

            val currentAttached = lockView?.isAttachedToWindow == true
            if (currentAttached && renderedTamperPinMode == tamperPinMode) {
                tamperCancelAction = onCancelToHome
                reasonTextView?.text = displayReason
                return@post
            }
            if (lockView != null) {
                runCatching {
                    val immPrev = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    pinEditText?.windowToken?.let { immPrev.hideSoftInputFromWindow(it, 0) }
                    wm.removeView(lockView)
                }
                lockView = null
                reasonTextView = null
                pinEditText = null
            }
            isTamperPinMode = tamperPinMode
            renderedTamperPinMode = tamperPinMode
            tamperCancelAction = onCancelToHome
            val overlayShownElapsedMs = MonotonicClock.elapsedRealtimeMs()
            var sosArmedUntilMs = 0L

            val outerBackdrop = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#F4F6FBF9"))
                setPadding(44, 44, 44, 44)
                isFocusableInTouchMode = false
            }

            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 56f
                    setColor(Color.WHITE)
                    setStroke(3, if (tamperPinMode) Color.parseColor("#0B1F3A") else Color.parseColor("#FCA5A5"))
                }
                setPadding(52, 56, 52, 56)
                isFocusableInTouchMode = false
            }

            val logoView = ImageView(context).apply {
                setImageResource(R.mipmap.ic_launcher_round)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            val logoLp = LinearLayout.LayoutParams(170, 170).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setMargins(0, 0, 0, 18)
            }

            val title = TextView(context).apply {
                text = if (tamperPinMode) "EvlatGüvende • Veli PIN" else "EvlatGüvende • Ekran Kilitli"
                textSize = 20f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#0B1F3A"))
                gravity = Gravity.CENTER
                setPadding(0, 4, 0, 10)
            }

            val statusChip = TextView(context).apply {
                text = if (tamperPinMode) "🔐 Ayar Doğrulaması" else "🔒 Ekran Kilitli"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(if (tamperPinMode) Color.parseColor("#0B1F3A") else Color.parseColor("#DC2626"))
                }
                setPadding(34, 12, 34, 12)
            }

            val reasonView = TextView(context).apply {
                text = displayReason
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#0B1F3A"))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 28f
                    setColor(Color.parseColor("#FEF2F2"))
                    setStroke(2, Color.parseColor("#FECACA"))
                }
                gravity = Gravity.CENTER
                setPadding(28, 22, 28, 22)
            }
            reasonTextView = reasonView

            val pinInput = EditText(context).apply {
                hint = if (tamperPinMode) "Veli PIN Girin (Ayar İzni)" else "Veli PIN veya Kurtarma Kodu"
                setHintTextColor(Color.parseColor("#64748B"))
                setTextColor(Color.parseColor("#0B1F3A"))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 24f
                    setColor(Color.parseColor("#F8FAFC"))
                    setStroke(2, Color.parseColor("#CBD5E1"))
                }
                setPadding(32, 24, 32, 24)
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                gravity = Gravity.CENTER
                isFocusable = true
                isFocusableInTouchMode = true
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            }
            pinEditText = pinInput

            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            pinInput.setOnClickListener {
                pinInput.requestFocus()
                imm.showSoftInput(pinInput, InputMethodManager.SHOW_IMPLICIT)
            }

            fun exitTamperToHome() {
                imm.hideSoftInputFromWindow(pinInput.windowToken, 0)
                hide(context)
                noteHomeRedirect("TAMPER_EXIT")
                runCatching { tamperCancelAction?.invoke() }
                val home = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(home)
            }

            val unlockBtn = Button(context).apply {
                text = if (tamperPinMode) "Veli PIN Doğrula & Ayarı Aç" else "🔓 Veli PIN ile Kilidi Aç"
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 28f
                    setColor(Color.parseColor("#0B1F3A"))
                }
                setTextColor(Color.WHITE)
                isAllCaps = false
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setOnClickListener {
                    val repo = GuardianRepository.get(context)
                    val pin = pinInput.text.toString().trim()
                    if (isTamperPinMode) {
                        if (repo.unlockTamperWithPin(pin)) {
                            imm.hideSoftInputFromWindow(pinInput.windowToken, 0)
                            hide(context)
                        } else {
                            pinInput.setText("")
                            Toast.makeText(context, "Hatalı Veli PIN! Ana ekrana dönülüyor.", Toast.LENGTH_SHORT).show()
                            exitTamperToHome()
                        }
                    } else if (repo.unlockByParentPin(pin)) {
                        imm.hideSoftInputFromWindow(pinInput.windowToken, 0)
                        hide(context)
                    } else {
                        Toast.makeText(context, "Hatalı Veli PIN", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            val homeBtn = Button(context).apply {
                text = if (tamperPinMode) "İptal • Ana Ekrana Dön" else "Ana Ekrana Dön"
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 28f
                    setColor(Color.parseColor("#F1F5F9"))
                    setStroke(2, Color.parseColor("#CBD5E1"))
                }
                setTextColor(Color.parseColor("#0B1F3A"))
                isAllCaps = false
                setOnClickListener {
                    if (isTamperPinMode) {
                        exitTamperToHome()
                        return@setOnClickListener
                    }
                    noteHomeRedirect()
                    val home = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(home)
                    if (!GuardianRepository.get(context).state.value.isDeviceLocked) {
                        imm.hideSoftInputFromWindow(pinInput.windowToken, 0)
                        hide(context)
                    }
                }
            }

            val sosBtn = Button(context).apply {
                text = "🚨 Acil Durumda Veliye Seslen"
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 28f
                    setColor(Color.WHITE)
                    setStroke(3, Color.parseColor("#DC2626"))
                }
                setTextColor(Color.parseColor("#DC2626"))
                isAllCaps = false
                visibility = if (tamperPinMode) View.GONE else View.VISIBLE
                setOnClickListener {
                    val nowEl = MonotonicClock.elapsedRealtimeMs()
                    if (nowEl - overlayShownElapsedMs < 2000L) {
                        return@setOnClickListener
                    }
                    if (nowEl > sosArmedUntilMs) {
                        sosArmedUntilMs = nowEl + 5000L
                        text = "⚠️ Acil Çağrıyı Onaylamak İçin Tekrar Dokunun"
                        setTextColor(Color.parseColor("#92400E"))
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = 28f
                            setColor(Color.parseColor("#FEF3C7"))
                            setStroke(3, Color.parseColor("#F59E0B"))
                        }
                        mainHandler.postDelayed({
                            if (MonotonicClock.elapsedRealtimeMs() >= sosArmedUntilMs) {
                                text = "🚨 Acil Durumda Veliye Seslen"
                                setTextColor(Color.parseColor("#DC2626"))
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.RECTANGLE
                                    cornerRadius = 28f
                                    setColor(Color.WHITE)
                                    setStroke(3, Color.parseColor("#DC2626"))
                                }
                            }
                        }, 5100L)
                        Toast.makeText(context, "Gerçek acil durumsa onaylamak için tekrar dokunun", Toast.LENGTH_SHORT).show()
                    } else {
                        sosArmedUntilMs = 0L
                        text = "🚨 Acil Durumda Veliye Seslen"
                        setTextColor(Color.parseColor("#DC2626"))
                        GuardianRepository.get(context).sendChildSos()
                        Toast.makeText(context, "Veliye acil durum bildirimi gönderildi", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            val spacerParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 18, 0, 0)
            }
            val chipParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setMargins(0, 6, 0, 14)
            }

            root.addView(logoView, logoLp)
            root.addView(title)
            root.addView(statusChip, chipParams)
            root.addView(reasonView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            root.addView(pinInput, spacerParams)
            root.addView(unlockBtn, spacerParams)
            root.addView(homeBtn, spacerParams)
            root.addView(sosBtn, spacerParams)
            outerBackdrop.addView(root, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))

            val scrollRoot = ScrollView(context).apply {
                isFillViewport = true
                setBackgroundColor(Color.parseColor("#F4F6FBF9"))
                addView(outerBackdrop)
                setOnKeyListener { _, keyCode, _ ->
                    if (isTamperPinMode && keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                        exitTamperToHome()
                        true
                    } else {
                        false
                    }
                }
            }

            @Suppress("DEPRECATION")
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                0,
                PixelFormat.TRANSLUCENT
            ).apply {
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            }

            try {
                wm.addView(scrollRoot, params)
                lockView = scrollRoot
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Madde 14: Yasaklı veya süresi dolmuş uygulama/site açıldığında cihazı tamamen dondurmak
     * yerine ana ekrana atıp bilgilendirici şık uyarı ekranı gösterir.
     */
    fun showSmartAppWarning(context: Context, title: String, message: String) {
        if (isPowerMenuSuppressed()) return
        mainHandler.post {
            if (isPowerMenuSuppressed()) return@post
            if (!Settings.canDrawOverlays(context)) return@post
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

            // Halihazırda uyarı açıksa kaldırıp temiz göster
            smartWarningView?.let { old ->
                runCatching { wm.removeView(old) }
                smartWarningView = null
            }

            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#E60F172A"))
                setPadding(56, 56, 56, 56)
            }

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.WHITE)
                setPadding(44, 44, 44, 44)
            }

            val emoji = TextView(context).apply {
                text = "⏳"
                textSize = 44f
                gravity = Gravity.CENTER
            }
            val titleView = TextView(context).apply {
                text = title
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#0B1F3A"))
                gravity = Gravity.CENTER
                setPadding(0, 12, 0, 8)
            }
            val msgView = TextView(context).apply {
                text = message
                textSize = 14f
                setTextColor(Color.parseColor("#475569"))
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 20)
            }
            val okBtn = Button(context).apply {
                text = "Anladım • Ana Ekrana Dön"
                setBackgroundColor(Color.parseColor("#0D9488"))
                setTextColor(Color.WHITE)
                setOnClickListener {
                    // Madde 4: HOME'a dönüşü işaretle ki gate/lock anında geri çekmesin
                    noteHomeRedirect()
                    hideSmartAppWarning(context)
                    val home = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(home)
                }
            }

            card.addView(emoji)
            card.addView(titleView)
            card.addView(msgView)
            card.addView(okBtn)
            container.addView(card)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )

            try {
                wm.addView(container, params)
                smartWarningView = container
            } catch (_: Exception) {
            }
        }
    }

    fun hideSmartAppWarning(context: Context) {
        mainHandler.post {
            val v = smartWarningView ?: return@post
            runCatching {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                wm.removeView(v)
            }
            smartWarningView = null
        }
    }

    /**
     * Madde 4+15: Oyun/video sırasında periyodik olarak (10-15 dk'da bir) veya son 1 dakikada
     * ekran köşesinde dokunmaları engellemeyen (FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE)
     * şeffaf yüzen geri sayım sayacı gösterir.
     */
    fun showOrUpdateCountdownPill(context: Context, remainingSeconds: Int, isUrgent: Boolean = remainingSeconds <= 60) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val mins = remainingSeconds / 60
            val secs = remainingSeconds % 60
            val textLabel = if (isUrgent) {
                "⏳ Son %02d:%02d".format(mins, secs)
            } else {
                "⏱️ Kalan %02d:%02d".format(mins, secs)
            }
            val bgColor = if (isUrgent) Color.parseColor("#D9DC2626") else Color.parseColor("#CC0B1F3A")
            val strokeColor = if (isUrgent) Color.parseColor("#FFFCA5A5") else Color.parseColor("#FF2DD4BF")

            val existing = countdownCornerView
            if (existing != null && existing.isAttachedToWindow) {
                existing.text = textLabel
                existing.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 28f
                    setColor(bgColor)
                    setStroke(2, strokeColor)
                }
                return@post
            }

            val badge = TextView(context).apply {
                text = textLabel
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 28f
                    setColor(bgColor)
                    setStroke(2, strokeColor)
                }
                setPadding(24, 12, 24, 12)
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = 24
                y = 90
            }

            try {
                wm.addView(badge, params)
                countdownCornerView = badge
            } catch (_: Exception) {
            }
        }
    }

    fun hideCountdownPill(context: Context) {
        mainHandler.post {
            val v = countdownCornerView ?: return@post
            runCatching {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                wm.removeView(v)
            }
            countdownCornerView = null
        }
    }

    fun hide(context: Context) {
        mainHandler.post {
            val existing = lockView ?: return@post
            try {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                pinEditText?.windowToken?.let { imm.hideSoftInputFromWindow(it, 0) }
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                wm.removeView(existing)
            } catch (_: Exception) {
            }
            lockView = null
            reasonTextView = null
            pinEditText = null
            renderedTamperPinMode = null
            isTamperPinMode = false
            tamperCancelAction = null
        }
    }
}
