package com.example.fitbitreader

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    companion object {
        private const val REQ_POST_NOTIFICATIONS = 1001
        private const val KEY_NOTIF_REQUESTED_ONCE = "notif_requested_once"
    }

    private enum class TurnScreenOnState { GRANTED, DENIED, UNKNOWN }

    private var tts: TextToSpeech? = null
    private var isTtsReady: Boolean = false

    private lateinit var cardStatus: LinearLayout
    private lateinit var tvStatusTitle: TextView
    private lateinit var tvStatusSub: TextView

    private lateinit var cardSetupNotification: LinearLayout
    private lateinit var tvBadgeNotification: TextView
    private lateinit var layoutDetailNotification: LinearLayout
    private lateinit var btnSetupNotification: Button

    private lateinit var cardSetupListener: LinearLayout
    private lateinit var tvBadgeListener: TextView
    private lateinit var layoutDetailListener: LinearLayout
    private lateinit var btnSetupListener: Button

    private lateinit var cardSetupTurnScreenOn: LinearLayout
    private lateinit var tvBadgeTurnScreenOn: TextView
    private lateinit var layoutDetailTurnScreenOn: LinearLayout
    private lateinit var tvGuideTurnScreenOn: TextView
    private lateinit var btnSetupTurnScreenOn: Button

    private lateinit var cardSetupBattery: LinearLayout
    private lateinit var tvBadgeBattery: TextView
    private lateinit var layoutDetailBattery: LinearLayout
    private lateinit var btnSetupBattery: Button

    private lateinit var cardSpeechSettings: LinearLayout
    private lateinit var cbReadHeartRate: CheckBox
    private lateinit var cbReadCurrentTime: CheckBox

    private lateinit var btnTestSpeak: Button
    private lateinit var btnAppInfo: Button

    private val prefs by lazy {
        getSharedPreferences(FitbitReaderService.PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        applySystemBarInsets()
        bindViews()
        applyCardStyles()
        setupListeners()

        tts = TextToSpeech(this, this)
    }

    override fun onResume() {
        super.onResume()
        refreshSetupStatus()
    }

    override fun onDestroy() {
        super.onDestroy()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = FitbitReaderService.resolveTtsLocale()
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            isTtsReady = true
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_POST_NOTIFICATIONS) {
            refreshSetupStatus()
        }
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.rootScrollView)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun bindViews() {
        val tvVersion = findViewById<TextView>(R.id.tvVersion)
        tvVersion.text = getString(R.string.version_format, getAppVersionName())

        cardStatus = findViewById(R.id.cardStatus)
        tvStatusTitle = findViewById(R.id.tvStatusTitle)
        tvStatusSub = findViewById(R.id.tvStatusSub)

        cardSetupNotification = findViewById(R.id.cardSetupNotification)
        tvBadgeNotification = findViewById(R.id.tvBadgeNotification)
        layoutDetailNotification = findViewById(R.id.layoutDetailNotification)
        btnSetupNotification = findViewById(R.id.btnSetupNotification)

        cardSetupListener = findViewById(R.id.cardSetupListener)
        tvBadgeListener = findViewById(R.id.tvBadgeListener)
        layoutDetailListener = findViewById(R.id.layoutDetailListener)
        btnSetupListener = findViewById(R.id.btnSetupListener)

        cardSetupTurnScreenOn = findViewById(R.id.cardSetupTurnScreenOn)
        tvBadgeTurnScreenOn = findViewById(R.id.tvBadgeTurnScreenOn)
        layoutDetailTurnScreenOn = findViewById(R.id.layoutDetailTurnScreenOn)
        tvGuideTurnScreenOn = findViewById(R.id.tvGuideTurnScreenOn)
        btnSetupTurnScreenOn = findViewById(R.id.btnSetupTurnScreenOn)

        cardSetupBattery = findViewById(R.id.cardSetupBattery)
        tvBadgeBattery = findViewById(R.id.tvBadgeBattery)
        layoutDetailBattery = findViewById(R.id.layoutDetailBattery)
        btnSetupBattery = findViewById(R.id.btnSetupBattery)

        cardSpeechSettings = findViewById(R.id.cardSpeechSettings)
        cbReadHeartRate = findViewById(R.id.cbReadHeartRate)
        cbReadCurrentTime = findViewById(R.id.cbReadCurrentTime)

        btnTestSpeak = findViewById(R.id.btnTestSpeak)
        btnAppInfo = findViewById(R.id.btnAppInfo)

        cbReadHeartRate.isChecked = prefs.getBoolean(FitbitReaderService.KEY_READ_HEART_RATE, true)
        cbReadCurrentTime.isChecked = prefs.getBoolean(FitbitReaderService.KEY_READ_CURRENT_TIME, false)
    }

    private fun applyCardStyles() {
        val whiteCardColor = Color.WHITE
        val borderColor = Color.parseColor("#E0E6EB")
        listOf(
            cardSetupNotification,
            cardSetupListener,
            cardSetupTurnScreenOn,
            cardSetupBattery,
            cardSpeechSettings
        ).forEach { view ->
            view.background = createRoundedBackground(whiteCardColor, borderColor, 14f)
        }

        val primaryColor = Color.parseColor("#0F3D4C")
        listOf(
            btnSetupNotification,
            btnSetupListener,
            btnSetupTurnScreenOn,
            btnSetupBattery,
            btnTestSpeak
        ).forEach { btn ->
            btn.background = createRoundedBackground(primaryColor, primaryColor, 10f)
            btn.setTextColor(Color.WHITE)
        }

        btnAppInfo.background = createRoundedBackground(Color.WHITE, primaryColor, 10f)
        btnAppInfo.setTextColor(primaryColor)
    }

    private fun setupListeners() {
        btnSetupNotification.setOnClickListener { handleNotificationSetupClick() }
        btnSetupListener.setOnClickListener { showNotificationAccessDisclosure() }
        btnSetupTurnScreenOn.setOnClickListener { openTurnScreenOnSettings() }
        btnSetupBattery.setOnClickListener { openBatterySettings() }

        cbReadHeartRate.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(FitbitReaderService.KEY_READ_HEART_RATE, isChecked).apply()
        }
        cbReadCurrentTime.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(FitbitReaderService.KEY_READ_CURRENT_TIME, isChecked).apply()
        }

        btnTestSpeak.setOnClickListener { runTestSpeech() }
        btnAppInfo.setOnClickListener { openAppDetailsSettings() }
    }

    // --- 状態チェックとUI更新 ---

    private fun refreshSetupStatus() {
        val notifOk = isNotificationPermissionGranted()
        val listenerOk = isNotificationListenerEnabled()
        val screenOnState = checkTurnScreenOnState()
        val batteryOk = isIgnoringBatteryOptimizations()

        updateChecklistItem(
            isCompleted = notifOk,
            badgeView = tvBadgeNotification,
            detailView = layoutDetailNotification
        )
        updateChecklistItem(
            isCompleted = listenerOk,
            badgeView = tvBadgeListener,
            detailView = layoutDetailListener
        )
        when (screenOnState) {
            TurnScreenOnState.GRANTED -> {
                updateChecklistItem(true, tvBadgeTurnScreenOn, layoutDetailTurnScreenOn)
            }
            TurnScreenOnState.DENIED -> {
                tvGuideTurnScreenOn.text = getString(R.string.setup_turn_screen_on_guide_denied)
                updateChecklistItem(false, tvBadgeTurnScreenOn, layoutDetailTurnScreenOn)
            }
            TurnScreenOnState.UNKNOWN -> {
                tvBadgeTurnScreenOn.text = getString(R.string.badge_check_required)
                tvBadgeTurnScreenOn.setTextColor(Color.parseColor("#B45309"))
                tvGuideTurnScreenOn.text = getString(R.string.setup_turn_screen_on_guide_unknown)
                layoutDetailTurnScreenOn.visibility = View.VISIBLE
            }
        }
        updateChecklistItem(
            isCompleted = batteryOk,
            badgeView = tvBadgeBattery,
            detailView = layoutDetailBattery
        )

        var missingCount = 0
        if (!notifOk) missingCount++
        if (!listenerOk) missingCount++
        if (screenOnState == TurnScreenOnState.DENIED) missingCount++
        if (!batteryOk) missingCount++

        if (missingCount == 0) {
            cardStatus.background = createRoundedBackground(
                Color.parseColor("#E6F4EA"),
                Color.parseColor("#A8DAB5"),
                14f
            )
            tvStatusTitle.text = getString(R.string.status_ready)
            tvStatusTitle.setTextColor(Color.parseColor("#137333"))
        } else {
            cardStatus.background = createRoundedBackground(
                Color.parseColor("#FEF3C7"),
                Color.parseColor("#FCD34D"),
                14f
            )
            tvStatusTitle.text = resources.getQuantityString(
                R.plurals.status_missing_setup,
                missingCount,
                missingCount
            )
            tvStatusTitle.setTextColor(Color.parseColor("#92400E"))
        }

        val serviceStateText = when {
            !listenerOk -> getString(R.string.status_sub_stopped_no_listener)
            FitbitReaderService.isServiceRunningMode -> getString(R.string.status_sub_active)
            FitbitReaderService.isServiceConnected -> getString(R.string.status_sub_idle)
            else -> getString(R.string.status_sub_waiting_service)
        }
        tvStatusSub.text = serviceStateText
    }

    private fun updateChecklistItem(
        isCompleted: Boolean,
        badgeView: TextView,
        detailView: View
    ) {
        if (isCompleted) {
            badgeView.text = getString(R.string.badge_completed)
            badgeView.setTextColor(Color.parseColor("#137333"))
            detailView.visibility = View.GONE
        } else {
            badgeView.text = getString(R.string.badge_not_set)
            badgeView.setTextColor(Color.parseColor("#B45309"))
            detailView.visibility = View.VISIBLE
        }
    }

    private fun isNotificationPermissionGranted(): Boolean {
        val channelEnabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            return granted && channelEnabled
        }
        return channelEnabled
    }

    private fun isNotificationListenerEnabled(): Boolean {
        return NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
    }

    private fun checkTurnScreenOnState(): TurnScreenOnState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return TurnScreenOnState.GRANTED
        }
        return try {
            val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = appOps.unsafeCheckOpNoThrow(
                "android:turn_screen_on",
                Process.myUid(),
                packageName
            )
            if (mode == AppOpsManager.MODE_ALLOWED) {
                TurnScreenOnState.GRANTED
            } else {
                TurnScreenOnState.DENIED
            }
        } catch (e: Exception) {
            TurnScreenOnState.UNKNOWN
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    // --- 各設定アクション ---

    private fun handleNotificationSetupClick() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

            if (!granted) {
                val requestedOnce = prefs.getBoolean(KEY_NOTIF_REQUESTED_ONCE, false)
                val shouldShowRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                )
                if (!requestedOnce || shouldShowRationale) {
                    prefs.edit().putBoolean(KEY_NOTIF_REQUESTED_ONCE, true).apply()
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        REQ_POST_NOTIFICATIONS
                    )
                    return
                }
            }
        }
        openAppNotificationSettings()
    }

    private fun openAppNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        startActivitySafely(intent) { openAppDetailsSettings() }
    }

    private fun showNotificationAccessDisclosure() {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_notification_access_title)
            .setMessage(R.string.dialog_notification_access_message)
            .setPositiveButton(R.string.dialog_open_settings) { _, _ ->
                startActivitySafely(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) {
                    openAppDetailsSettings()
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun openTurnScreenOnSettings() {
        Toast.makeText(
            this,
            R.string.toast_turn_screen_on,
            Toast.LENGTH_LONG
        ).show()

        val candidates = listOf(
            Intent("android.settings.TURN_SCREEN_ON_SETTINGS").apply {
                data = Uri.fromParts("package", packageName, null)
            },
            Intent("android.settings.TURN_SCREEN_ON_SETTINGS"),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
        )
        for (intent in candidates) {
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
    }

    private fun openBatterySettings() {
        Toast.makeText(
            this,
            R.string.toast_battery_unrestricted,
            Toast.LENGTH_LONG
        ).show()
        openAppDetailsSettings()
    }

    private fun openAppDetailsSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        runCatching { startActivity(intent) }
    }

    private fun startActivitySafely(intent: Intent, fallback: () -> Unit) {
        if (runCatching { startActivity(intent) }.isFailure) {
            fallback()
        }
    }

    // --- 読み上げテスト ---

    private fun runTestSpeech() {
        if (!isTtsReady || tts == null) {
            Toast.makeText(this, R.string.toast_tts_not_ready, Toast.LENGTH_SHORT).show()
            return
        }

        val segments = mutableListOf(
            FitbitReaderService.formatDistance(this, "3.2", isMiles = false),
            FitbitReaderService.formatElapsedTime(this, hours = 0, minutes = 16, seconds = 45)
        )
        if (cbReadHeartRate.isChecked) {
            segments.add(FitbitReaderService.formatHeartRate(this, "148"))
        }
        if (cbReadCurrentTime.isChecked) {
            segments.add(FitbitReaderService.formatCurrentTime24h(this))
        }

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        segments.forEachIndexed { i, text ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            tts?.speak(text, mode, params, "TEST_$i")
            if (i != segments.lastIndex) {
                tts?.playSilentUtterance(
                    FitbitReaderService.PAUSE_BETWEEN_SEGMENTS_MS,
                    TextToSpeech.QUEUE_ADD,
                    "TEST_PAUSE_$i"
                )
            }
        }
    }

    // --- ユーティリティ ---

    private fun createRoundedBackground(fillColor: Int, strokeColor: Int, radiusDp: Float): GradientDrawable {
        val density = resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(fillColor)
            setStroke((1f * density).toInt().coerceAtLeast(1), strokeColor)
        }
    }

    private fun getAppVersionName(): String {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionName
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0).versionName
            }
        }.getOrNull() ?: "1.0"
    }
}
