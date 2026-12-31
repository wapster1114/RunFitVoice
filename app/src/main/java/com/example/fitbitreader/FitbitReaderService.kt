package com.example.fitbitreader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import java.util.Calendar
import java.util.Locale

class FitbitReaderService : NotificationListenerService(), TextToSpeech.OnInitListener {

    companion object {
        const val PREFS_NAME = "fitbit_reader_prefs"
        const val KEY_READ_HEART_RATE = "read_heart_rate"
        const val KEY_READ_CURRENT_TIME = "read_current_time"

        const val PAUSE_BETWEEN_SEGMENTS_MS = 500L

        @Volatile
        var isServiceConnected: Boolean = false
            private set

        @Volatile
        var isServiceRunningMode: Boolean = false
            private set

        internal data class ParsedDistance(val value: String, val isMiles: Boolean)
        internal data class ParsedElapsedTime(val hours: Int, val minutes: Int, val seconds: Int?)

        fun resolveTtsLocale(): Locale {
            return if (Locale.getDefault().language == "ja") Locale.JAPAN else Locale.US
        }

        fun formatCurrentTime24h(context: Context): String {
            val cal = Calendar.getInstance()
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val minute = cal.get(Calendar.MINUTE)
            return context.getString(R.string.tts_current_time, hour, minute)
        }

        fun formatDistance(context: Context, value: String, isMiles: Boolean): String {
            val isSingular = value == "1"
            val resId = when {
                isMiles && isSingular -> R.string.tts_distance_mi_singular
                isMiles -> R.string.tts_distance_mi
                isSingular -> R.string.tts_distance_km_singular
                else -> R.string.tts_distance_km
            }
            return context.getString(resId, value)
        }

        fun formatElapsedTime(context: Context, hours: Int, minutes: Int, seconds: Int?): String {
            val res = context.resources
            return when {
                hours > 0 && seconds != null -> context.getString(
                    R.string.tts_time_hms,
                    res.getQuantityString(R.plurals.tts_hours, hours, hours),
                    res.getQuantityString(R.plurals.tts_minutes, minutes, minutes),
                    res.getQuantityString(R.plurals.tts_seconds, seconds, seconds)
                )
                hours > 0 -> context.getString(
                    R.string.tts_time_hm,
                    res.getQuantityString(R.plurals.tts_hours, hours, hours),
                    res.getQuantityString(R.plurals.tts_minutes, minutes, minutes)
                )
                seconds != null && minutes == 0 -> res.getQuantityString(
                    R.plurals.tts_seconds,
                    seconds,
                    seconds
                )
                seconds != null -> context.getString(
                    R.string.tts_time_ms,
                    res.getQuantityString(R.plurals.tts_minutes, minutes, minutes),
                    res.getQuantityString(R.plurals.tts_seconds, seconds, seconds)
                )
                else -> res.getQuantityString(R.plurals.tts_minutes, minutes, minutes)
            }
        }

        fun formatHeartRate(context: Context, bpm: String): String {
            return context.getString(R.string.tts_heart_rate, bpm)
        }

        private const val FITBIT_PACKAGE = "com.fitbit.FitbitMobile"
        private const val YT_MUSIC_PACKAGE = "com.google.android.apps.youtube.music"
        private const val CONNECTED_GPS_KEYWORD = "connected gps"

        private const val CHANNEL_ID = "fitbit_reader_running"
        private const val FOREGROUND_NOTIFICATION_ID = 999

        private const val RECLAIM_PULSE_MS = 80L
        private const val WAKE_CHECK_FIRST_MS = 600L
        private const val WAKE_CHECK_FINAL_MS = 1500L
        private const val SAFETY_RESUME_MS = 8000L

        private const val UTTERANCE_STARTUP = "STARTUP_SPEAK"
        private const val UTTERANCE_FINAL = "FINAL_SPEAK"

        private val DISTANCE_REGEX = Regex(
            """(?<![\d.])(\d+(?:\.\d+)?)\s*(kilomet(?:er|re)s?|km|miles?|mi|キロメートル|キロ|マイル)(?![a-zA-Z])(?!/[a-zA-Z])""",
            RegexOption.IGNORE_CASE
        )
        private val JP_HMS_REGEX = Regex("""(\d+)\s*時間\s*(\d+)\s*分\s*(\d+)\s*秒""")
        private val JP_MS_REGEX = Regex("""(\d+)\s*分\s*(\d+)\s*秒""")
        private val JP_HM_REGEX = Regex("""(\d+)\s*時間\s*(\d+)\s*分""")
        private val EN_HMS_REGEX = Regex(
            """(?<!\d)(\d+)\s*(?:hours?|hrs?|h)(?![a-zA-Z])\s*,?\s*(\d+)\s*(?:minutes?|mins?|m)(?![a-zA-Z])\s*,?\s*(\d+)\s*(?:seconds?|secs?|s)(?![a-zA-Z])""",
            RegexOption.IGNORE_CASE
        )
        private val EN_MS_REGEX = Regex(
            """(?<!\d)(\d+)\s*(?:minutes?|mins?|m)(?![a-zA-Z])\s*,?\s*(\d+)\s*(?:seconds?|secs?|s)(?![a-zA-Z])""",
            RegexOption.IGNORE_CASE
        )
        private val EN_HM_REGEX = Regex(
            """(?<!\d)(\d+)\s*(?:hours?|hrs?|h)(?![a-zA-Z])\s*,?\s*(\d+)\s*(?:minutes?|mins?|m)(?![a-zA-Z])""",
            RegexOption.IGNORE_CASE
        )
        private val HMS_REGEX = Regex("""(?<![\d:])(\d+):(\d{2}):(\d{2})(?![\d:])""")
        private val MS_REGEX = Regex(
            """(?<![\d:])(\d+):(\d{2})(?![\d:])(?!\s*(?:/|\bper\s+)\s*(?:km|mi|miles?|kilomet(?:er|re)s?|キロ))""",
            RegexOption.IGNORE_CASE
        )
        private val HR_SUFFIX_REGEX = Regex(
            """(?<![\d.])(\d+)\s*(?:bpm|beats\s+per\s+minute|beats/min|心拍数)(?![a-zA-Z])""",
            RegexOption.IGNORE_CASE
        )
        private val HR_PREFIX_REGEX = Regex(
            """(?:(?i:\bheart\s*rate)|心拍数)\s*[:：]?\s*(\d+)(?!\d)|(?<![a-zA-Z\d])HR\s*[:：]?\s*(\d+)(?!\d)(?!\s*(?i:minutes?|mins?|m(?![a-zA-Z])))"""
        )

        internal fun extractDistance(text: String): ParsedDistance? {
            val match = DISTANCE_REGEX.find(text) ?: return null
            val value = match.groupValues[1]
            val unit = match.groupValues[2].lowercase(Locale.ROOT)
            val isMiles = unit == "mi" || unit.startsWith("mile") || unit == "マイル"
            return ParsedDistance(value, isMiles)
        }

        internal fun extractElapsedTime(text: String): ParsedElapsedTime? {
            JP_HMS_REGEX.find(text)?.let {
                return ParsedElapsedTime(
                    it.groupValues[1].toInt(),
                    it.groupValues[2].toInt(),
                    it.groupValues[3].toInt()
                )
            }
            JP_MS_REGEX.find(text)?.let {
                return ParsedElapsedTime(0, it.groupValues[1].toInt(), it.groupValues[2].toInt())
            }
            JP_HM_REGEX.find(text)?.let {
                return ParsedElapsedTime(it.groupValues[1].toInt(), it.groupValues[2].toInt(), null)
            }
            EN_HMS_REGEX.find(text)?.let {
                return ParsedElapsedTime(
                    it.groupValues[1].toInt(),
                    it.groupValues[2].toInt(),
                    it.groupValues[3].toInt()
                )
            }
            EN_MS_REGEX.find(text)?.let {
                return ParsedElapsedTime(0, it.groupValues[1].toInt(), it.groupValues[2].toInt())
            }
            EN_HM_REGEX.find(text)?.let {
                return ParsedElapsedTime(it.groupValues[1].toInt(), it.groupValues[2].toInt(), null)
            }
            HMS_REGEX.find(text)?.let {
                return ParsedElapsedTime(
                    it.groupValues[1].toInt(),
                    it.groupValues[2].toInt(),
                    it.groupValues[3].toInt()
                )
            }
            MS_REGEX.find(text)?.let {
                return ParsedElapsedTime(0, it.groupValues[1].toInt(), it.groupValues[2].toInt())
            }
            return null
        }

        internal fun extractHeartRate(text: String): String? {
            HR_SUFFIX_REGEX.find(text)?.let { return it.groupValues[1] }
            HR_PREFIX_REGEX.find(text)?.let {
                return it.groupValues[1].ifEmpty { it.groupValues[2] }
            }
            return null
        }
    }

    private lateinit var tts: TextToSpeech
    private lateinit var mediaSession: MediaSessionCompat
    private var silentTrack: AudioTrack? = null
    private var focusRequest: AudioFocusRequest? = null
    private var screenWakeLock: PowerManager.WakeLock? = null

    private var isRunningMode: Boolean = false
    private var isTtsReady: Boolean = false
    private var isSpeaking: Boolean = false
    private var isWaitingForWakeNotification: Boolean = false
    private var pendingStartupSpeak: Boolean = false
    private var shouldResumeMusicAfterSpeech: Boolean = false
    private var lastTriggerTime: Long = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceComponent by lazy { ComponentName(this, FitbitReaderService::class.java) }

    private val mediaAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    private val speechAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    // --- 遅延実行タスク ---

    private val reclaimStep1Runnable = Runnable {
        if (!isRunningMode) return@Runnable
        try {
            if (silentTrack == null) {
                startSilentAudioTrack()
            } else {
                silentTrack?.pause()
            }
            mainHandler.postDelayed(reclaimStep2Runnable, RECLAIM_PULSE_MS)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private val reclaimStep2Runnable = Runnable {
        if (!isRunningMode) return@Runnable
        try {
            silentTrack?.play()
            setSessionPlayingState()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private val followUpReclaimRunnable = Runnable {
        if (isRunningMode && !isSpeaking) {
            scheduleReclaim(0L)
        }
    }

    private val checkExitRunningModeRunnable = Runnable {
        if (!hasActiveConnectedGpsNotification()) {
            exitRunningMode()
        }
    }

    private val safetyResumeRunnable = Runnable {
        finishSpeechAndResumeMusic()
    }

    private val wakeCheckFirstRunnable = Runnable {
        if (!isWaitingForWakeNotification) return@Runnable
        val segments = tryExtractFitbitSegments()
        if (segments.isNotEmpty()) {
            completeWakeAndSpeak(segments)
        }
    }

    private val wakeCheckFinalRunnable = Runnable {
        if (!isWaitingForWakeNotification) return@Runnable
        val segments = tryExtractFitbitSegments()
        completeWakeAndSpeak(segments.ifEmpty { listOf(getString(R.string.tts_notification_not_found)) })
    }

    // --- 外部メディア監視 ---

    private val externalControllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = onExternalMediaChanged()
        override fun onMetadataChanged(metadata: MediaMetadata?) = onExternalMediaChanged()
    }

    private val sessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        if (isRunningMode) {
            registerExternalControllers(controllers)
        }
    }

    private fun onExternalMediaChanged() {
        if (isRunningMode && !isSpeaking) {
            scheduleReclaim(300L)
            mainHandler.removeCallbacks(followUpReclaimRunnable)
            mainHandler.postDelayed(followUpReclaimRunnable, 1500L)
        }
    }

    // --- ライフサイクル ---

    override fun onCreate() {
        super.onCreate()
        setupMediaButtonReceiver()
        tts = TextToSpeech(this, this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isTtsReady) {
            tts.language = resolveTtsLocale()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isServiceConnected = true
        if (hasActiveConnectedGpsNotification()) {
            enterRunningMode()
        } else {
            exitRunningMode()
        }

        if (isTtsReady) {
            speakSegments(listOf(getString(R.string.tts_startup)), isStartup = true)
        } else {
            pendingStartupSpeak = true
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isServiceConnected = false
        exitRunningMode()
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return

        tts.language = resolveTtsLocale()
        tts.setAudioAttributes(speechAttributes)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                mainHandler.post {
                    if (isSpeaking) scheduleSafetyResume()
                }
            }
            override fun onDone(utteranceId: String?) {
                if (utteranceId == UTTERANCE_FINAL || utteranceId == UTTERANCE_STARTUP) {
                    mainHandler.post { finishSpeechAndResumeMusic() }
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainHandler.post { finishSpeechAndResumeMusic() }
            }
        })
        isTtsReady = true

        if (pendingStartupSpeak) {
            pendingStartupSpeak = false
            speakSegments(listOf(getString(R.string.tts_startup)), isStartup = true)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceConnected = false
        exitRunningMode()
        mainHandler.removeCallbacksAndMessages(null)
        abandonAudioFocus()
        if (::tts.isInitialized) tts.shutdown()
        if (::mediaSession.isInitialized) mediaSession.release()
    }

    // --- ランニングモード（稼働・休眠）管理 ---

    private fun enterRunningMode() {
        mainHandler.removeCallbacks(checkExitRunningModeRunnable)
        if (isRunningMode) return
        isRunningMode = true
        isServiceRunningMode = true

        startForegroundServiceNotification()
        startSilentAudioTrack()
        try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            msm.addOnActiveSessionsChangedListener(sessionsChangedListener, serviceComponent)
            registerExternalControllers(msm.getActiveSessions(serviceComponent))
        } catch (e: Exception) {
            e.printStackTrace()
        }
        scheduleReclaim(100L)
    }

    private fun exitRunningMode() {
        isRunningMode = false
        isServiceRunningMode = false
        cancelWakeWait()
        releaseWakeLock()
        mainHandler.removeCallbacks(reclaimStep1Runnable)
        mainHandler.removeCallbacks(reclaimStep2Runnable)
        mainHandler.removeCallbacks(followUpReclaimRunnable)
        mainHandler.removeCallbacks(checkExitRunningModeRunnable)

        stopForegroundServiceNotification()

        try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            msm.removeOnActiveSessionsChangedListener(sessionsChangedListener)
            msm.getActiveSessions(serviceComponent).forEach { controller ->
                runCatching { controller.unregisterCallback(externalControllerCallback) }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        runCatching {
            silentTrack?.stop()
            silentTrack?.release()
        }
        silentTrack = null

        if (::mediaSession.isInitialized) {
            val noneState = PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_NONE, 0L, 0.0f, SystemClock.elapsedRealtime())
                .build()
            mediaSession.setPlaybackState(noneState)
            mediaSession.isActive = false
        }
    }

    private fun startForegroundServiceNotification() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                )
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.createNotificationChannel(channel)
            }

            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notification_foreground_title))
                .setContentText(getString(R.string.notification_foreground_text))
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    FOREGROUND_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(FOREGROUND_NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun stopForegroundServiceNotification() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    // --- メディアセッション・ボタン中継 ---

    private fun registerExternalControllers(controllers: List<MediaController>?) {
        controllers?.forEach { controller ->
            if (controller.packageName != packageName) {
                runCatching {
                    controller.unregisterCallback(externalControllerCallback)
                    controller.registerCallback(externalControllerCallback)
                }
            }
        }
    }

    private fun startSilentAudioTrack() {
        try {
            if (silentTrack == null) {
                val sampleRate = 8000
                val bufferSize = sampleRate * 2
                val track = AudioTrack.Builder()
                    .setAudioAttributes(mediaAttributes)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(ByteArray(bufferSize), 0, bufferSize)
                track.setLoopPoints(0, sampleRate, -1)
                track.play()
                silentTrack = track
            }
            setSessionPlayingState()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun scheduleReclaim(delayMs: Long) {
        if (!isRunningMode) return
        mainHandler.removeCallbacks(reclaimStep1Runnable)
        mainHandler.removeCallbacks(reclaimStep2Runnable)
        mainHandler.postDelayed(reclaimStep1Runnable, delayMs)
    }

    private fun setSessionPlayingState() {
        if (!::mediaSession.isInitialized || !isRunningMode) return
        val actions = PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_STOP

        val playingState = PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(PlaybackStateCompat.STATE_PLAYING, 0L, 1.0f, SystemClock.elapsedRealtime())
            .build()
        mediaSession.setPlaybackState(playingState)
        mediaSession.isActive = true
    }

    private fun setupMediaButtonReceiver() {
        mediaSession = MediaSessionCompat(this, "FitbitReaderSession").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
                    val keyEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonEvent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonEvent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    } ?: return super.onMediaButtonEvent(mediaButtonEvent)

                    if (keyEvent.action == KeyEvent.ACTION_DOWN && keyEvent.repeatCount == 0) {
                        when (keyEvent.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> triggerSpeak()
                            KeyEvent.KEYCODE_MEDIA_NEXT -> forwardNextToMusicApp()
                            KeyEvent.KEYCODE_MEDIA_PLAY,
                            KeyEvent.KEYCODE_MEDIA_PAUSE,
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                            KeyEvent.KEYCODE_HEADSETHOOK -> forwardPlayPauseToMusicApp()
                        }
                    }
                    return true
                }

                override fun onSkipToPrevious() = triggerSpeak()
                override fun onSkipToNext() = forwardNextToMusicApp()
                override fun onPlay() = forwardPlayPauseToMusicApp()
                override fun onPause() = forwardPlayPauseToMusicApp()
            })
        }
    }

    private fun shouldDebounce(intervalMs: Long): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTriggerTime < intervalMs) return true
        lastTriggerTime = now
        return false
    }

    private fun findMusicController(): MediaController? {
        return try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val controllers = msm.getActiveSessions(serviceComponent)
            controllers.firstOrNull { it.packageName == YT_MUSIC_PACKAGE }
                ?: controllers.firstOrNull { it.packageName != packageName }
        } catch (e: Exception) {
            null
        }
    }

    private fun isExternalMusicPlaying(controller: MediaController?): Boolean {
        val state = controller?.playbackState?.state
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
    }

    private fun forwardPlayPauseToMusicApp() {
        if (shouldDebounce(300L)) return
        val controller = findMusicController()
        if (controller != null) {
            if (isExternalMusicPlaying(controller)) {
                shouldResumeMusicAfterSpeech = false
                controller.transportControls.pause()
            } else {
                controller.transportControls.play()
            }
        }
        scheduleReclaim(400L)
    }

    private fun forwardNextToMusicApp() {
        if (shouldDebounce(300L)) return
        findMusicController()?.transportControls?.skipToNext()
        scheduleReclaim(400L)
    }

    // --- 画面点灯と音声読み上げ ---

    private fun triggerSpeak() {
        if (shouldDebounce(400L)) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) {
            wakeScreenAndWaitForNotification(pm)
        } else {
            val segments = tryExtractFitbitSegments()
            speakSegments(
                segments.ifEmpty { listOf(getString(R.string.tts_notification_not_found)) },
                isStartup = false
            )
        }
    }

    private fun wakeScreenAndWaitForNotification(pm: PowerManager) {
        cancelWakeWait()
        releaseWakeLock()
        isWaitingForWakeNotification = true

        try {
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "FitbitReader:ScreenWake"
            )
            wl.acquire(2500L)
            screenWakeLock = wl
        } catch (e: Exception) {
            isWaitingForWakeNotification = false
            e.printStackTrace()
            speakSegments(listOf(getString(R.string.tts_notification_not_found)), isStartup = false)
            return
        }

        mainHandler.postDelayed(wakeCheckFirstRunnable, WAKE_CHECK_FIRST_MS)
        mainHandler.postDelayed(wakeCheckFinalRunnable, WAKE_CHECK_FINAL_MS)
    }

    private fun completeWakeAndSpeak(segments: List<String>) {
        cancelWakeWait()
        releaseWakeLock()
        speakSegments(segments, isStartup = false)
    }

    private fun cancelWakeWait() {
        isWaitingForWakeNotification = false
        mainHandler.removeCallbacks(wakeCheckFirstRunnable)
        mainHandler.removeCallbacks(wakeCheckFinalRunnable)
    }

    private fun releaseWakeLock() {
        runCatching {
            screenWakeLock?.takeIf { it.isHeld }?.release()
        }
        screenWakeLock = null
    }

    private fun speakSegments(segments: List<String>, isStartup: Boolean) {
        if (!isTtsReady || segments.isEmpty()) return
        isSpeaking = true

        if (!isStartup) {
            val controller = findMusicController()
            if (isExternalMusicPlaying(controller)) {
                shouldResumeMusicAfterSpeech = true
                controller?.transportControls?.pause()
            }
        }

        requestAudioFocus()
        scheduleSafetyResume()

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }

        segments.forEachIndexed { i, text ->
            val queueMode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val isLast = (i == segments.lastIndex)
            val utteranceId = when {
                isLast && isStartup -> UTTERANCE_STARTUP
                isLast -> UTTERANCE_FINAL
                else -> "SEG_$i"
            }

            tts.speak(text, queueMode, params, utteranceId)
            if (!isLast) {
                tts.playSilentUtterance(PAUSE_BETWEEN_SEGMENTS_MS, TextToSpeech.QUEUE_ADD, "PAUSE_$i")
            }
        }
    }

    private fun scheduleSafetyResume() {
        mainHandler.removeCallbacks(safetyResumeRunnable)
        mainHandler.postDelayed(safetyResumeRunnable, SAFETY_RESUME_MS)
    }

    private fun finishSpeechAndResumeMusic() {
        mainHandler.removeCallbacks(safetyResumeRunnable)
        isSpeaking = false
        releaseWakeLock()
        abandonAudioFocus()

        if (shouldResumeMusicAfterSpeech) {
            shouldResumeMusicAfterSpeech = false
            findMusicController()?.transportControls?.play()
        }
        if (isRunningMode) {
            scheduleReclaim(400L)
        }
    }

    private fun requestAudioFocus() {
        runCatching {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(speechAttributes)
                .build().also { focusRequest = it }
            audioManager.requestAudioFocus(req)
        }
    }

    private fun abandonAudioFocus() {
        runCatching {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        }
    }

    // --- Fitbit通知の監視とデータ抽出 ---

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != FITBIT_PACKAGE) return
        if (!isRunningMode) {
            if (isConnectedGpsNotification(sbn)) {
                enterRunningMode()
            }
            return
        }
        if (isWaitingForWakeNotification) {
            mainHandler.post {
                if (!isWaitingForWakeNotification) return@post
                val extracted = extractSegmentsFromSbn(sbn)
                if (extracted.isNotEmpty()) {
                    completeWakeAndSpeak(extracted)
                }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == FITBIT_PACKAGE && isRunningMode) {
            mainHandler.removeCallbacks(checkExitRunningModeRunnable)
            mainHandler.postDelayed(checkExitRunningModeRunnable, 1000L)
        }
    }

    // Connected GPS 通知のみをランニング中フラグとして判定する
    private fun isConnectedGpsNotification(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != FITBIT_PACKAGE) return false
        val extras = sbn.notification.extras ?: return false
        val extraText = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        ).joinToString(" ").lowercase(Locale.ROOT)

        return extraText.contains(CONNECTED_GPS_KEYWORD)
    }

    private fun hasActiveConnectedGpsNotification(): Boolean {
        return runCatching {
            activeNotifications?.any { isConnectedGpsNotification(it) } == true
        }.getOrDefault(false)
    }

    private fun tryExtractFitbitSegments(): List<String> {
        return runCatching {
            activeNotifications
                ?.filter { it.packageName == FITBIT_PACKAGE }
                ?.firstNotNullOfOrNull { sbn ->
                    extractSegmentsFromSbn(sbn).takeIf { it.isNotEmpty() }
                }
                ?: emptyList()
        }.getOrDefault(emptyList())
    }

    private fun extractSegmentsFromSbn(sbn: StatusBarNotification): List<String> {
        val notification = sbn.notification
        val remoteViewsList = listOfNotNull(
            notification.bigContentView,
            notification.contentView,
            notification.publicVersion?.bigContentView,
            notification.publicVersion?.contentView
        )

        for (rv in remoteViewsList) {
            val descList = mutableListOf<String>()
            val textList = mutableListOf<String>()
            runCatching {
                val inflatedView = rv.apply(this, FrameLayout(this))
                collectFromViewTree(inflatedView, descList, textList)
            }

            parseToOrderedSegments(descList).takeIf { it.isNotEmpty() }?.let { return it }
            parseToOrderedSegments(textList).takeIf { it.isNotEmpty() }?.let { return it }
        }

        val extras = notification.extras ?: return emptyList()
        val extraList = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        )
        return parseToOrderedSegments(extraList)
    }

    private fun parseToOrderedSegments(rawList: List<String>): List<String> {
        val joined = rawList.asSequence()
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.contains("ランニングが進行中") &&
                    !it.equals("Fitbit", ignoreCase = true)
            }
            .distinct()
            .joinToString(" ")

        if (joined.none { it.isDigit() }) return emptyList()

        val distance = extractDistance(joined)?.let {
            formatDistance(this, it.value, it.isMiles)
        }

        val time = extractElapsedTime(joined)?.let {
            formatElapsedTime(this, it.hours, it.minutes, it.seconds)
        }

        val heartRate = extractHeartRate(joined)?.let { bpm ->
            formatHeartRate(this, bpm)
        }

        if (distance == null && heartRate == null) return emptyList()

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val readHeartRate = prefs.getBoolean(KEY_READ_HEART_RATE, true)
        val readCurrentTime = prefs.getBoolean(KEY_READ_CURRENT_TIME, false)

        val segments = mutableListOf<String>()
        distance?.let { segments.add(it) }
        time?.let { segments.add(it) }
        if (readHeartRate) {
            heartRate?.let { segments.add(it) }
        }

        if (segments.isEmpty()) return emptyList()

        if (readCurrentTime) {
            segments.add(formatCurrentTime24h(this))
        }
        return segments
    }

    private fun collectFromViewTree(
        view: View?,
        descList: MutableList<String>,
        textList: MutableList<String>
    ) {
        if (view == null || view.javaClass.simpleName == "DateTimeView") return

        view.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            descList.add(it)
        }
        if (view is TextView) {
            view.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
                textList.add(it)
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectFromViewTree(view.getChildAt(i), descList, textList)
            }
        }
    }
}
