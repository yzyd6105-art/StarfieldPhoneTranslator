package com.starfield.phonetranslator

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

class MainActivity : AppCompatActivity() {

    private lateinit var ipInput: EditText
    private lateinit var statusText: TextView

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val tvIp = ipInput.text.toString().trim()
            val serviceIntent = Intent(this, CaptureService::class.java).apply {
                putExtra("RESULT_CODE", result.resultCode)
                putExtra("DATA", result.data)
                putExtra("TV_IP", tvIp)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            statusText.text = "✓ الترجمة تعمل الآن! افتح PS Remote Play واستمتع"
        } else {
            statusText.text = "تم إلغاء إذن التقاط الشاشة"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            setBackgroundColor(0xFF121212.toInt())
        }

        val titleText = TextView(this).apply {
            text = "Starfield Phone Translator\nمترجم القوائم الفوري للشاشة"
            textSize = 24f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }

        val hintText = TextView(this).apply {
            text = "\nأدخل عنوان الـ IP الخاص بشاشة Google TV:"
            textSize = 16f
            setTextColor(0xFFCCCCCC.toInt())
            gravity = Gravity.CENTER
        }

        ipInput = EditText(this).apply {
            hint = "مثال: 192.168.1.5"
            setText("192.168.1.")
            textSize = 20f
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF888888.toInt())
            gravity = Gravity.CENTER
        }

        statusText = TextView(this).apply {
            text = "\nجاري تجهيز قاموس الترجمة المجاني (بدون إنترنت)..."
            textSize = 16f
            setTextColor(0xFF4CAF50.toInt())
            gravity = Gravity.CENTER
        }

        val startButton = Button(this).apply {
            text = "بدء الترجمة الفورية للشاشة"
            textSize = 18f
            isEnabled = false
            setOnClickListener {
                val projectionManager =
                    getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
            }
        }

        layout.addView(titleText)
        layout.addView(hintText)
        layout.addView(ipInput)
        layout.addView(statusText)
        layout.addView(startButton)
        setContentView(layout)

        downloadOfflineTranslationModel(startButton)
    }

    private fun downloadOfflineTranslationModel(startButton: Button) {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.ARABIC)
            .build()
        val translator = Translation.getClient(options)
        val conditions = DownloadConditions.Builder().build()

        translator.downloadModelIfNeeded(conditions)
            .addOnSuccessListener {
                statusText.text = "\n✓ قاموس الترجمة جاهز! أدخل IP الشاشة واضغط بدء"
                startButton.isEnabled = true
            }
            .addOnFailureListener {
                statusText.text = "\nتأكد من اتصال الجوال بالإنترنت لتحميل القاموس لأول مرة"
            }
    }
}
