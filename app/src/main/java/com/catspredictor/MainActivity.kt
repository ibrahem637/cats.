package com.catspredictor

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF0D0F1A.toInt())
            setPadding(48, 48, 48, 48)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        col.addView(TextView(this).apply {
            text = "CATS Predictor"; textSize = 28f; gravity = Gravity.CENTER
            setTextColor(0xFF22D3EE.toInt())
        })
        col.addView(TextView(this).apply {
            text = "\nاضغط تشغيل، ثم امنح صلاحية الظهور فوق التطبيقات، ثم اسمح بتسجيل الشاشة.\n" +
                "افتح اللعبة، وعند شاشة الرهانات يظهر اسم الفائز المتوقع في وسط الشاشة.\n" +
                "الأيقونة ✅ على اليسار: اضغط لإيقاف أو تشغيل التحليل، واضغط مطولًا للإغلاق.\n"
            textSize = 16f; setTextColor(0xFFEEF0FF.toInt()); gravity = Gravity.CENTER
        })
        col.addView(Button(this).apply { text = "تشغيل"; setOnClickListener { start() } })
        setContentView(col)
    }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "فعّل الصلاحية ثم ارجع واضغط تشغيل", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val m = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(m.createScreenCaptureIntent(), 100)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 100 && res == RESULT_OK && data != null) {
            startForegroundService(Intent(this, OverlayService::class.java).putExtra("code", res).putExtra("data", data))
            finish()
        }
    }
}
