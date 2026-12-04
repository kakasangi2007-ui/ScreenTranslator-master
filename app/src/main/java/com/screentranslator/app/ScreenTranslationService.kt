
package com.screentranslator.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.view.*
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions

class ScreenTranslationService : Service() {

    companion object {
        const val RESULT_ACTION = "com.screentranslator.RESULT"
        const val STATUS_ACTION = "com.screentranslator.STATUS"
        const val ACTION_STOP = "com.screentranslator.STOP"
        const val ACTION_DOWNLOAD = "com.screentranslator.DOWNLOAD"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_TARGET = "target"
        const val EXTRA_INTERVAL_MS = "intervalMs"
        const val EXTRA_OVERLAY = "overlay"
        private const val CHANNEL_ID = "screen_translation"
        private const val NOTIFICATION_ID = 1001
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var translator: Translator? = null

    private var recognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private var overlayBubble: TextView? = null
    private val lineOverlays = mutableListOf<TextView>()

    private var overlayGeneration = 0
    private var captureWidth = 1
    private var captureHeight = 1

    private val handler = Handler(Looper.getMainLooper())
    private var processing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_DOWNLOAD) {
            createChannel()

            val source = intent.getStringExtra(EXTRA_SOURCE)
                ?: TranslateLanguage.ENGLISH

            val target = intent.getStringExtra(EXTRA_TARGET)
                ?: TranslateLanguage.PERSIAN

            downloadModels(source, target)
            return START_NOT_STICKY
        }

        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0

        val data = if (intent?.hasExtra(EXTRA_DATA) == true) {
            if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(EXTRA_DATA)
            }
        } else {
            null
        }

        val source = intent?.getStringExtra(EXTRA_SOURCE)
            ?: TranslateLanguage.ENGLISH

        val target = intent?.getStringExtra(EXTRA_TARGET)
            ?: TranslateLanguage.PERSIAN

        val interval = intent?.getLongExtra(
            EXTRA_INTERVAL_MS,
            1500L
        )?.coerceIn(500L, 5000L) ?: 1500L

        if (data == null || resultCode == 0) {
            publishStatus("Missing MediaProjection permission")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        stopExistingCapture()

        val manager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        projection = manager.getMediaProjection(resultCode, data)

        projection?.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    publishStatus("Screen capture stopped")
                    stopSelf()
                }
            },
            handler
        )

        if (intent?.getBooleanExtra(EXTRA_OVERLAY, false) == true) {
            showOverlay()
        }

        startCapture(source, target, interval)

        return START_NOT_STICKY
    }

    private fun startCapture(
        source: String,
        target: String,
        intervalMs: Long
    ) {

        publishStatus("Preparing models...")

        val metrics = DisplayMetrics()
        val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)

        val width = metrics.widthPixels.coerceAtMost(1920)
        val height = metrics.heightPixels.coerceAtMost(1920)

        captureWidth = width
        captureHeight = height

        recognizer.close()

        recognizer = when (source) {
            TranslateLanguage.CHINESE ->
                TextRecognition.getClient(
                    ChineseTextRecognizerOptions.Builder().build()
                )

            TranslateLanguage.HINDI,
            TranslateLanguage.MARATHI ->
                TextRecognition.getClient(
                    DevanagariTextRecognizerOptions.Builder().build()
                )

            TranslateLanguage.JAPANESE ->
                TextRecognition.getClient(
                    JapaneseTextRecognizerOptions.Builder().build()
                )

            TranslateLanguage.KOREAN ->
                TextRecognition.getClient(
                    KoreanTextRecognizerOptions.Builder().build()
                )

            else ->
                TextRecognition.getClient(
                    TextRecognizerOptions.DEFAULT_OPTIONS
                )
        }

        imageReader = ImageReader.newInstance(
            width,
            height,
            PixelFormat.RGBA_8888,
            2
        )

        virtualDisplay = projection?.createVirtualDisplay(
            "ScreenTranslator",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            handler
        )

        translator?.close()

        translator = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(source)
                .setTargetLanguage(target)
                .build()
        )

        translator?.downloadModelIfNeeded()
            ?.addOnSuccessListener {
                publishStatus("Capture running")
            }
            ?.addOnFailureListener {
                publishStatus("Translation model download failed")
            }

        val runnable = object : Runnable {
            override fun run() {
                translator?.let {
                    if (!processing) {
                        processFrame(it)
                    }
                }

                handler.postDelayed(this, intervalMs)
            }
        }

        handler.post(runnable)
    }

    private fun downloadModels(source: String, target: String) {

        val tempTranslator = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(source)
                .setTargetLanguage(target)
                .build()
        )

        tempTranslator.downloadModelIfNeeded()
            .addOnSuccessListener {
                publishStatus("Offline model ready")
                tempTranslator.close()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            .addOnFailureListener {
                publishStatus("Offline model download failed")
                tempTranslator.close()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
    }

    private fun processFrame(translator: Translator) {

        val image = imageReader?.acquireLatestImage() ?: return

        processing = true

        val bitmap = try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val packedWidth = plane.rowStride / plane.pixelStride

            val temp = Bitmap.createBitmap(
                packedWidth,
                image.height,
                Bitmap.Config.ARGB_8888
            )

            buffer.rewind()
            temp.copyPixelsFromBuffer(buffer)

            val cropped = Bitmap.createBitmap(
                temp,
                0,
                0,
                image.width,
                image.height
            )

            temp.recycle()
            cropped

        } catch (_: Throwable) {
            null

        } finally {
            image.close()
        } ?: run {
            processing = false
            return
        }

        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->

                bitmap.recycle()

                val sourceText = result.text.trim()

                if (sourceText.isEmpty()) {
                    processing = false
                    return@addOnSuccessListener
                }

                // ترجمه متن کامل صفحه
                translator.translate(sourceText)
                    .addOnSuccessListener { translated ->
                        publish(sourceText, translated)
                    }
                    .addOnFailureListener {
                        publishStatus("Translation failed")
                    }
                    .addOnCompleteListener {
                        processing = false
                    }

                // ترجمه خطوط و نمایش روی محل متن اصلی
                showLineTranslations(
                    result.textBlocks.flatMap { it.lines },
                    translator
                )
            }
            .addOnFailureListener {

                bitmap.recycle()

                publishStatus("OCR failed")
                processing = false
            }
    }

    private fun publish(source: String, translated: String) {

        val intent = Intent(RESULT_ACTION)
            .putExtra(EXTRA_SOURCE, source)
            .putExtra("translated", translated)

        LocalBroadcastManager.getInstance(this)
            .sendBroadcast(intent)
    }

    private fun publishStatus(message: String) {

        val intent = Intent(STATUS_ACTION)
            .putExtra("status", message)

        LocalBroadcastManager.getInstance(this)
            .sendBroadcast(intent)
    }

    private fun showOverlay() {

        if (
            Build.VERSION.SDK_INT >= 23 &&
            !android.provider.Settings.canDrawOverlays(this)
        ) {
            publishStatus("Overlay permission is disabled")
            return
        }

        if (overlayBubble != null) return

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager

        val params = WindowManager.LayoutParams(
            dp(58),
            dp(58),
            if (Build.VERSION.SDK_INT >= 26)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 18
            y = 260
        }

        val bubble = TextView(this).apply {
            text = "文\nA"
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD

            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                colors = intArrayOf(
                    0xFF7795FF.toInt(),
                    0xFF5268D9.toInt()
                )
                setStroke(dp(2), 0xFFB9C8FF.toInt())
            }

            elevation = dp(10).toFloat()
        }

        bubble.setOnTouchListener(object : View.OnTouchListener {

            private var downX = 0f
            private var downY = 0f
            private var startX = 0
            private var startY = 0
            private var moved = false

            override fun onTouch(
                v: View,
                event: MotionEvent
            ): Boolean {

                when (event.action) {

                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY

                        startX = params.x
                        startY = params.y

                        moved = false
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {

                        val dx = (event.rawX - downX).toInt()
                        val dy = (event.rawY - downY).toInt()

                        if (
                            kotlin.math.abs(dx) +
                            kotlin.math.abs(dy) > dp(5)
                        ) {
                            moved = true
                        }

                        params.x = startX + dx
                        params.y = startY + dy

                        try {
                            wm.updateViewLayout(v, params)
                        } catch (_: Exception) {
                        }

                        return true
                    }

                    MotionEvent.ACTION_UP -> {

                        if (!moved) {
                            translator?.let { activeTranslator ->
                                if (!processing) {
                                    processFrame(activeTranslator)
                                } else {
                                    publishStatus(
                                        "Please wait for the current translation"
                                    )
                                }
                            } ?: publishStatus(
                                "Translator is still preparing"
                            )
                        }

                        return true
                    }
                }

                return true
            }
        })

        overlayBubble = bubble

        try {
            wm.addView(bubble, params)
        } catch (_: Exception) {
            overlayBubble = null
        }
    }

    private fun showLineTranslations(
        lines: List<com.google.mlkit.vision.text.Text.Line>,
        activeTranslator: Translator
    ) {

        if (overlayBubble == null) return

        val generation = ++overlayGeneration

        clearLineOverlays()

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager

        val metrics = DisplayMetrics()

        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager)
            .defaultDisplay.getRealMetrics(metrics)

        val sx = metrics.widthPixels.toFloat() /
            captureWidth.toFloat()

        val sy = metrics.heightPixels.toFloat() /
            captureHeight.toFloat()

        lines.take(12).forEach { line ->

            val bounds = line.boundingBox ?: return@forEach

            if (line.text.isBlank()) return@forEach

            activeTranslator.translate(line.text)
                .addOnSuccessListener { translated ->

                    if (
                        generation != overlayGeneration ||
                        overlayBubble == null ||
                        translated.isBlank()
                    ) {
                        return@addOnSuccessListener
                    }

                    val label = TextView(this).apply {
                        text = translated
                        textSize = 13f
                        setTextColor(0xFFFFFFFF.toInt())

                        setPadding(
                            dp(7),
                            dp(4),
                            dp(7),
                            dp(4)
                        )

                        setBackgroundColor(0xD91A2540.toInt())
                        elevation = dp(5).toFloat()
                    }

                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        if (Build.VERSION.SDK_INT >= 26)
                            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        else
                            @Suppress("DEPRECATION")
                            WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT
                    ).apply {

                        gravity = Gravity.TOP or Gravity.START

                        x = (bounds.left * sx)
                            .toInt()
                            .coerceAtLeast(0)

                        y = (bounds.top * sy)
                            .toInt()
                            .coerceAtLeast(dp(24))
                    }

                    try {
                        wm.addView(label, params)
                        lineOverlays.add(label)
                    } catch (_: Exception) {
                    }
                }
        }
    }

    private fun clearLineOverlays() {

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager

        lineOverlays.toList().forEach { view ->
            try {
                wm.removeView(view)
            } catch (_: Exception) {
            }
        }

        lineOverlays.clear()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun hideOverlay() {

        overlayGeneration++

        clearLineOverlays()

        overlayBubble?.let {
            try {
                (getSystemService(WINDOW_SERVICE) as WindowManager)
                    .removeView(it)
            } catch (_: Exception) {
            }
        }

        overlayBubble = null
    }

    private fun createChannel() {

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Screen Translation",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Live OCR and translation service"
            setSound(null, null)
        }

        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {

        val stopIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, ScreenTranslationService::class.java)
                .setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        val openIntent = PendingIntent.getActivity(
            this,
            1,
            packageManager.getLaunchIntentForPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Screen Translator is running")
            .setContentText("Capturing text privately on this device")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                android.R.drawable.ic_delete,
                "Stop",
                stopIntent
            )
            .build()
    }

    private fun stopExistingCapture() {

        handler.removeCallbacksAndMessages(null)

        virtualDisplay?.release()
        virtualDisplay = null

        imageReader?.close()
        imageReader = null

        projection?.stop()
        projection = null
    }

    override fun onDestroy() {

        stopExistingCapture()

        translator?.close()
        translator = null

        recognizer.close()

        hideOverlay()

        super.onDestroy()
    }
}
