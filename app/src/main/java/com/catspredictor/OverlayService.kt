package com.catspredictor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.exp
import kotlin.math.ln

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var proj: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var capW = 0
    private var capH = 0
    private var dens = 0
    private val h = Handler(Looper.getMainLooper())
    private var active = true
    private var busy = false
    private var lastKey = ""
    private var miss = 0
    private lateinit var toggle: TextView
    private lateinit var banner: TextView
    private lateinit var bannerLp: WindowManager.LayoutParams
    private val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (proj != null || intent == null) return START_NOT_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("cats", "CATS", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "cats").setContentTitle("CATS Predictor")
            .setContentText("يعمل فوق اللعبة").setSmallIcon(android.R.drawable.ic_menu_view).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)

        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>("data")!!
        val mpm = getSystemService(MediaProjectionManager::class.java)
        proj = mpm.getMediaProjection(intent.getIntExtra("code", 0), data)
        proj!!.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, h)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        dens = resources.displayMetrics.densityDpi
        buildViews()
        h.post(tick)
        return START_NOT_STICKY
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun bg(color: Int, stroke: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(14).toFloat(); setStroke(dp(2), stroke)
    }

    private fun realMetrics(): DisplayMetrics {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
        return m
    }

    private fun buildViews() {
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        toggle = TextView(this).apply {
            text = "✅"; textSize = 26f; setPadding(dp(10), dp(6), dp(10), dp(6))
            background = bg(0xCC0D0F1A.toInt(), 0xFF22D3EE.toInt())
            setOnClickListener {
                active = !active
                text = if (active) "✅" else "⬜"
                if (!active) banner.visibility = View.GONE
            }
            setOnLongClickListener { stopSelf(); true }
        }
        val tlp = WindowManager.LayoutParams(-2, -2, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        tlp.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        wm.addView(toggle, tlp)

        banner = TextView(this).apply {
            textSize = 22f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER
            setPadding(dp(18), dp(8), dp(18), dp(8))
            background = bg(0xDD2A1450.toInt(), 0xFFA855F7.toInt())
            visibility = View.GONE
        }
        bannerLp = WindowManager.LayoutParams(-2, -2, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT)
        bannerLp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        bannerLp.y = (realMetrics().heightPixels * 0.39).toInt()
        wm.addView(banner, bannerLp)
    }

    private val tick = object : Runnable {
        override fun run() {
            try { if (active && !busy) grab() } catch (e: Exception) { busy = false }
            h.postDelayed(this, 1500)
        }
    }

    private fun setup(w: Int, hh: Int) {
        val nr = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2)
        if (vd == null) {
            vd = proj!!.createVirtualDisplay("cats", w, hh, dens, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, nr.surface, null, null)
        } else {
            vd!!.resize(w, hh, dens)
            vd!!.surface = nr.surface
        }
        reader?.close()
        reader = nr
        capW = w; capH = hh
        bannerLp.y = (hh * 0.39).toInt()
        wm.updateViewLayout(banner, bannerLp)
    }

    private fun grab() {
        val m = realMetrics()
        if (m.widthPixels != capW || m.heightPixels != capH) { setup(m.widthPixels, m.heightPixels); return }
        val img = reader!!.acquireLatestImage() ?: return
        val bmp = try {
            val p = img.planes[0]
            val rw = p.rowStride / p.pixelStride
            val full = Bitmap.createBitmap(rw, capH, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(p.buffer)
            val top = Bitmap.createBitmap(full, 0, 0, capW, (capH * 0.4).toInt())
            full.recycle()
            top
        } finally { img.close() }
        busy = true
        rec.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { handle(it, capW, capH); busy = false }
            .addOnFailureListener { busy = false }
    }

    // Parse names + health/attack numbers from the betting screen (top area, left and right halves).
    private fun handle(t: Text, w: Int, hh: Int) {
        val nums = arrayOf(mutableListOf<Pair<Int, Int>>(), mutableListOf())
        val names = arrayOf(mutableListOf<String>(), mutableListOf())
        for (b in t.textBlocks) for (l in b.lines) for (e in l.elements) {
            val r = e.boundingBox ?: continue
            if (r.centerY() > hh * 0.38) continue
            if (r.centerX() > w * 0.38 && r.centerX() < w * 0.62) continue
            val side = if (r.centerX() < w / 2) 0 else 1
            val s = e.text.trim()
            if (Regex("^\\d{2,4}$").matches(s)) nums[side].add(Pair(r.centerY(), s.toInt()))
            else if (Regex("^[A-Za-z][A-Za-z0-9_.\\-]{2,}$").matches(s)) names[side].add(s)
        }
        for (i in 0..1) nums[i].sortBy { it.first }
        if (nums[0].size < 2 || nums[1].size < 2) {
            if (++miss >= 3) { banner.visibility = View.GONE; lastKey = "" }
            return
        }
        miss = 0
        val h1 = nums[0][0].second.toDouble(); val a1 = nums[0][1].second.toDouble()
        val h2 = nums[1][0].second.toDouble(); val a2 = nums[1][1].second.toDouble()
        val key = "$h1/$a1/$h2/$a2"
        if (key != lastKey) { lastKey = key; return } // require the same reading twice
        val n1 = names[0].maxByOrNull { it.length } ?: "اليسار"
        val n2 = names[1].maxByOrNull { it.length } ?: "اليمين"
        val z = 2.5 * ln(h1 / h2) + 2.5 * ln(a1 / a2)
        val p1 = (1 / (1 + exp(-z))).coerceIn(0.08, 0.92)
        val win = if (p1 >= 0.5) n1 else n2
        val pct = Math.round((if (p1 >= 0.5) p1 else 1 - p1) * 100)
        banner.text = "🏆 $win  $pct%"
        banner.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        try { wm.removeView(toggle); wm.removeView(banner) } catch (e: Exception) {}
        vd?.release(); reader?.close(); proj?.stop(); rec.close()
        super.onDestroy()
    }
}
