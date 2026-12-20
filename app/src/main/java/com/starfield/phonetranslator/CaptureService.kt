package com.starfield.phonetranslator

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

class CaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var tvIp: String = ""
    private var isRunning = false
    private var lastSentPayload = ""
    private val handler = Handler(Looper.getMainLooper())
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private lateinit var translator: Translator
    private val customDictionary = HashMap<String, String>()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        loadStarfieldDictionary()
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.ARABIC)
            .build()
        translator = Translation.getClient(options)
    }

    private fun loadStarfieldDictionary() {
        val quickMenus = mapOf(
            "continue" to "استمرار", "new" to "لعبة جديدة", "load" to "تحميل",
            "creations" to "الإبداعات", "settings" to "الإعدادات", "photo gallery" to "معرض الصور",
            "crew" to "الطاقم", "confirm" to "تأكيد", "cancel" to "إلغاء",
            "inventory" to "المخزون", "missions" to "المهام", "starmap" to "خريطة النجوم",
            "ship" to "السفينة", "powers" to "القوى", "skills" to "المهارات",
            "weapons" to "الأسلحة", "spacesuits" to "بدلات الفضاء", "helmets" to "الخوذ",
            "packs" to "الحقائب النفاثة", "ammo" to "الذخيرة", "aid" to "الإسعافات",
            "misc" to "متنوعات", "resources" to "الموارد", "mass" to "الوزن", "value" to "القيمة"
        )
        customDictionary.putAll(quickMenus)
        try {
            val reader = BufferedReader(InputStreamReader(assets.open("translate_en.txt"), "UTF-8"))
            reader.forEachLine { line ->
                val parts = line.split("\t")
                if (parts.size >= 2) {
                    val key = parts[0].trim().removePrefix("$").lowercase()
                    val value = parts[1].trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) customDictionary[key] = value
                }
            }
            reader.close()
        } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationCompat.Builder(this, "capture_channel")
            .setContentTitle("Starfield Translator")
            .setContentText("متصل بالشاشة - ترجمة نظيفة نشطة")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(2, notification)
        }

        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("DATA", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("DATA")
        }
        tvIp = intent?.getStringExtra("TV_IP") ?: ""

        if (resultCode == Activity.RESULT_OK && data != null && !isRunning) {
            try {
                val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                mediaProjection = projectionManager.getMediaProjection(resultCode, data)
                mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() { isRunning = false; stopSelf() }
                }, handler)
                setupVirtualDisplay()
                isRunning = true
                startCaptureLoop()
            } catch (_: Exception) { stopSelf() }
        }
        return START_NOT_STICKY
    }
    private fun setupVirtualDisplay() {
        val metrics = resources.displayMetrics
        val longSide = maxOf(metrics.widthPixels, metrics.heightPixels) / 2
        val shortSide = minOf(metrics.widthPixels, metrics.heightPixels) / 2
        imageReader = ImageReader.newInstance(longSide, shortSide, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "StarfieldCapture", longSide, shortSide, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader?.surface, null, handler
        )
    }

    private fun startCaptureLoop() {
        thread {
            while (isRunning) {
                try {
                    val image = imageReader?.acquireLatestImage()
                    if (image != null) {
                        val planes = image.planes
                        val buffer = planes[0].buffer
                        val pixelStride = planes[0].pixelStride
                        val rowPadding = planes[0].rowStride - pixelStride * image.width
                        val bitmap = Bitmap.createBitmap(image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888)
                        bitmap.copyPixelsFromBuffer(buffer)
                        val croppedBitmap = Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height)
                        image.close()
                        processFrame(croppedBitmap)
                    }
                    Thread.sleep(1000)
                } catch (_: Exception) { try { Thread.sleep(1000) } catch (_: Exception) {} }
            }
        }
    }

    private fun isValidEnglishGameText(text: String): Boolean {
        if (text.length < 3) return false
        val lettersCount = text.count { it in 'A'..'Z' || it in 'a'..'z' }
        return lettersCount >= 3 && lettersCount.toFloat() / text.length >= 0.6f
    }

    private fun processFrame(bitmap: Bitmap) {
        try {
            val visionText = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
            val jsonArray = JSONArray()
            val imgWidth = bitmap.width.toFloat()
            val imgHeight = bitmap.height.toFloat()

            for (block in visionText.textBlocks) {
                val box = block.boundingBox ?: continue
                val xRatio = box.left / imgWidth
                val yRatio = box.top / imgHeight
                if (yRatio < 0.08f || yRatio > 0.92f) continue

                val cleanBlockText = block.text.replace("\n", " ").trim()
                if (!isValidEnglishGameText(cleanBlockText)) continue

                if (yRatio > 0.72f) {
                    val translated = try { Tasks.await(translator.translate(cleanBlockText)) } catch (_: Exception) { continue }
                    jsonArray.put(JSONObject().apply {
                        put("text", translated); put("x", xRatio.toDouble()); put("y", yRatio.toDouble())
                    })
                } else {
                    for (line in block.lines) {
                        val rawLine = line.text.trim()
                        val lineBox = line.boundingBox ?: continue
                        if (!isValidEnglishGameText(rawLine)) continue
                        val translated = customDictionary[rawLine.lowercase()] ?: try { Tasks.await(translator.translate(rawLine)) } catch (_: Exception) { continue }
                        jsonArray.put(JSONObject().apply {
                            put("text", translated); put("x", (lineBox.left / imgWidth).toDouble()); put("y", (lineBox.top / imgHeight).toDouble())
                        })
                    }
                }
            }

            val payload = jsonArray.toString()
            if (tvIp.isNotEmpty() && jsonArray.length() > 0 && payload != lastSentPayload) {
                lastSentPayload = payload
                sendToTv(payload)
            }
        } catch (_: Exception) {}
    }

    private fun sendToTv(payload: String) {
        try {
            val socket = Socket()
            socket.connect(InetSocketAddress(tvIp, 8899), 800)
            val writer = OutputStreamWriter(socket.getOutputStream(), "UTF-8")
            writer.write(payload + "\n"); writer.flush(); socket.close()
        } catch (_: Exception) {}
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("capture_channel", "Starfield Capture Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        isRunning = false
        try { virtualDisplay?.release(); imageReader?.close(); mediaProjection?.stop() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
