package com.lexipit3268.volumehelpers

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import kotlin.math.abs
import kotlin.math.roundToInt

class FloatingVolumeService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {

    private var windowManager: WindowManager? = null
    private var floatingButton: ImageView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var audioManager: AudioManager? = null
    private lateinit var prefs: SharedPreferences

    private val handler = Handler(Looper.getMainLooper())
    private val dimRunnable = Runnable {
        if (prefs.getBoolean(VolumePrefs.KEY_AUTO_DIM, true)) {
            floatingButton?.animate()?.alpha(0.35f)?.setDuration(250)?.start()
        }
    }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateVolumeIcon()
        }
    }

    companion object {
        private const val CHANNEL_ID = "VolumeHelperChannel"
        var isRunning = false
            private set
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        isRunning = true
        prefs = VolumePrefs.get(this)
        prefs.registerOnSharedPreferenceChangeListener(this)

        startForegroundNotification()

        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager

        floatingButton = ImageView(this)
        val sizePx = dpToPx(prefs.getInt(VolumePrefs.KEY_SIZE_DP, 48))

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(VolumePrefs.KEY_POS_X, 0)
            y = prefs.getInt(VolumePrefs.KEY_POS_Y, dpToPx(240))
        }

        applyAppearance()
        updateVolumeIcon()
        setupTouchListener()

        windowManager?.addView(floatingButton, layoutParams)
        scheduleDim()

        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(volumeReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(volumeReceiver, filter)
        }
    }

    private fun applyAppearance() {
        val view = floatingButton ?: return
        val params = layoutParams ?: return

        val bgColorHex = prefs.getString(VolumePrefs.KEY_BG_COLOR, "#18181B") ?: "#18181B"
        val iconColorHex = prefs.getString(VolumePrefs.KEY_ICON_COLOR, "#FFFFFF") ?: "#FFFFFF"
        val opacity = prefs.getFloat(VolumePrefs.KEY_OPACITY, 0.9f)
        val sizeDp = prefs.getInt(VolumePrefs.KEY_SIZE_DP, 48)

        val bgColor = parseSafeColor(bgColorHex, Color.parseColor("#18181B"))
        val iconColor = parseSafeColor(iconColorHex, Color.WHITE)

        val sizePx = dpToPx(sizeDp)
        val paddingPx = (sizePx * 0.25f).roundToInt()

        val shape = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgColor)
            setStroke(dpToPx(1), Color.argb(50, 255, 255, 255))
        }

        view.background = shape
        view.setColorFilter(iconColor)
        view.setPadding(paddingPx, paddingPx, paddingPx, paddingPx)
        view.alpha = opacity

        params.width = sizePx
        params.height = sizePx
        if (view.isAttachedToWindow) {
            windowManager?.updateViewLayout(view, params)
        }
        scheduleDim()
    }

    private fun updateVolumeIcon() {
        val am = audioManager ?: return
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val ratio = current.toFloat() / max.toFloat()

        val resId = when {
            current == 0 -> R.drawable.ic_lucide_volume_x
            ratio < 0.5f -> R.drawable.ic_lucide_volume_1
            else -> R.drawable.ic_lucide_volume_2
        }
        floatingButton?.setImageResource(resId)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchListener() {
        floatingButton?.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f
            private var isMoved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val params = layoutParams ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        handler.removeCallbacks(dimRunnable)
                        v.animate().cancel()
                        v.alpha = prefs.getFloat(VolumePrefs.KEY_OPACITY, 0.9f)

                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        isMoved = false
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - initialTouchX).toInt()
                        val dy = (event.rawY - initialTouchY).toInt()
                        if (abs(dx) > 10 || abs(dy) > 10) {
                            isMoved = true
                            params.x = initialX + dx
                            params.y = initialY + dy
                            windowManager?.updateViewLayout(v, params)
                        }
                        return true
                    }

                    MotionEvent.ACTION_UP -> {
                        if (!isMoved) {
                            audioManager?.adjustStreamVolume(
                                AudioManager.STREAM_MUSIC,
                                AudioManager.ADJUST_SAME,
                                AudioManager.FLAG_SHOW_UI
                            )
                            updateVolumeIcon()
                        } else if (prefs.getBoolean(VolumePrefs.KEY_SNAP_EDGE, true)) {
                            snapToNearestEdge(params)
                        } else {
                            savePosition(params.x, params.y)
                        }
                        scheduleDim()
                        return true
                    }
                }
                return false
            }
        })
    }

    private fun snapToNearestEdge(params: WindowManager.LayoutParams) {
        val screenWidth = resources.displayMetrics.widthPixels
        val buttonWidth = params.width
        val targetX = if (params.x + buttonWidth / 2 < screenWidth / 2) 0 else screenWidth - buttonWidth

        ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 200
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                floatingButton?.let { view ->
                    if (view.isAttachedToWindow) {
                        windowManager?.updateViewLayout(view, params)
                    }
                }
            }
            start()
        }
        savePosition(targetX, params.y)
    }

    private fun savePosition(x: Int, y: Int) {
        prefs.edit().putInt(VolumePrefs.KEY_POS_X, x).putInt(VolumePrefs.KEY_POS_Y, y).apply()
    }

    private fun scheduleDim() {
        handler.removeCallbacks(dimRunnable)
        if (prefs.getBoolean(VolumePrefs.KEY_AUTO_DIM, true)) {
            handler.postDelayed(dimRunnable, 3000L)
        } else {
            floatingButton?.alpha = prefs.getFloat(VolumePrefs.KEY_OPACITY, 0.9f)
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        if (key in listOf(
                VolumePrefs.KEY_BG_COLOR,
                VolumePrefs.KEY_ICON_COLOR,
                VolumePrefs.KEY_OPACITY,
                VolumePrefs.KEY_SIZE_DP,
                VolumePrefs.KEY_AUTO_DIM
            )
        ) {
            applyAppearance()
        }
    }

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Nút âm lượng nổi",
                NotificationManager.IMPORTANCE_MIN
            ).apply { setShowBadge(false) }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Nút âm lượng đang bật")
            .setContentText("Chạm để mở cài đặt")
            .setSmallIcon(R.drawable.ic_lucide_volume_2)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()

        startForeground(1, notification)
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).roundToInt()

    private fun parseSafeColor(hex: String, fallback: Int): Int = try {
        Color.parseColor(if (hex.startsWith("#")) hex else "#$hex")
    } catch (_: Exception) {
        fallback
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        handler.removeCallbacks(dimRunnable)
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        try {
            unregisterReceiver(volumeReceiver)
        } catch (_: Exception) {
        }
        floatingButton?.let { if (it.isAttachedToWindow) windowManager?.removeView(it) }
        floatingButton = null
    }

    override fun onBind(intent: Intent?): IBinder? = null
}