package com.monazem.network

import android.app.Activity
import android.app.AppOpsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.Manifest
import android.graphics.Color
import android.content.Context
import android.content.IntentFilter
import android.view.Gravity
import android.view.View
import android.widget.*
import android.content.res.ColorStateList
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.io.OutputStreamWriter
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val server = "http://127.0.0.1:8000"
    private val prefs by lazy {
        getSharedPreferences("monazem_device", Context.MODE_PRIVATE)
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private val green = Color.rgb(50, 220, 115)
    private val blue = Color.rgb(25, 115, 235)
    private val white = Color.WHITE
    private val gray = Color.LTGRAY

    private var step = 0
    private var connectionText: TextView? = null

    private val heartbeatTask = object : Runnable {
        override fun run() {
            sendHeartbeat()
            handler.postDelayed(this, 60000)
        }
    }

    private val titles = arrayOf(
        "إذن الموقع",
        "إذن الإشعارات",
        "إذن جهات الاتصال",
        "إذن الصور والملفات",
        "معلومات التطبيقات",
        "سجل النشاط",
        "إذن الرسائل SMS",
        "العمل في الخلفية"
    )

    private val descriptions = arrayOf(
        "يُستخدم الموقع لتشغيل ميزة تحديد موقع الجهاز عند موافقتك. يمكنك رفض الإذن ومتابعة استخدام بقية الميزات.",
        "يسمح هذا الإذن للتطبيق بإرسال إشعاراته إليك. ولا يمنح حق قراءة إشعارات التطبيقات الأخرى.",
        "يُستخدم للوصول إلى جهات الاتصال عند تشغيل الميزة وبموافقتك.",
        "اختر الصور والملفات التي تريد مشاركتها بنفسك. لن يطلب التطبيق الوصول الشامل إلى ملفاتك.",
        "يمكن عرض معلومات التطبيقات التي يسمح Android للتطبيق بالاطلاع عليها، وقد تكون القائمة محدودة.",
        "يتطلب سجل الاستخدام تفعيل إذن خاص يدوياً من إعدادات Android، ويستخدم فقط للميزة التي توافق عليها.",
        "قراءة الرسائل SMS مقيدة من Android وGoogle Play. لن نقرأ رسائلك الخاصة أو نطلب صلاحية غير مؤهلة.",
        "لا يوجد إذن عام باسم العمل في الخلفية. يطبق Android قيود الخلفية، وتحتاج المهام المستمرة إلى آلية نظام مناسبة."
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showSplash()

        handler.postDelayed({
            if (prefs.getBoolean("setup_done", false)) {
                showSuccess()
                registerOrHeartbeat()
            } else {
                step = 0
                showStep()
            }
        }, 1300)
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("setup_done", false)) {
            handler.removeCallbacks(heartbeatTask)
            sendHeartbeat()
            handler.postDelayed(heartbeatTask, 60000)
        }
    }

    override fun onPause() {
        handler.removeCallbacks(heartbeatTask)
        super.onPause()
    }

    private fun makeText(
        value: String,
        size: Float,
        color: Int = white
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            setPadding(8, 10, 8, 10)
        }
    }

    private fun makeRoot(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(25, 28, 25, 25)
            setBackgroundColor(Color.BLACK)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
    }

    private fun addButton(
        root: LinearLayout,
        label: String,
        color: Int,
        action: () -> Unit
    ) {
        val button = Button(this).apply {
            text = label
            textSize = 16f
            setTextColor(white)
            backgroundTintList = ColorStateList.valueOf(color)
            setOnClickListener { action() }
        }

        root.addView(
            button,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 7, 0, 7)
            }
        )
    }

    private fun showSplash() {
        val root = makeRoot()
        root.gravity = Gravity.CENTER
        root.addView(makeText("⚙", 100f))
        setContentView(root)
    }

    private fun showStep() {
        if (step >= titles.size) {
            finishSetup()
            return
        }

        val root = makeRoot()
        val scroll = ScrollView(this)
        scroll.addView(root)

        root.addView(makeText("⚙", 75f))
        root.addView(makeText("منظّم الشبكات", 26f))
        root.addView(
            makeText("الإذن ${step + 1} من ${titles.size}", 15f, green)
        )
        root.addView(makeText(titles[step], 23f))
        root.addView(
            makeText(descriptions[step], 17f, gray)
        )

        addButton(root, "سماح", blue) {
            handleAllow()
        }

        addButton(root, "رفض / تخطي", Color.rgb(48, 48, 48)) {
            nextStep()
        }

        root.addView(
            makeText(
                "يمكنك متابعة بقية الإعدادات حتى عند رفض أي إذن.",
                13f,
                gray
            )
        )

        setContentView(scroll)
    }

    private fun handleAllow() {
        when (step) {
            0 -> {
                val missing = arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ).filter { !hasPermission(it) }

                if (missing.isEmpty()) nextStep()
                else requestPermissions(missing.toTypedArray(), 100)
            }

            1 -> {
                if (Build.VERSION.SDK_INT >= 33) {
                    val permission = "android.permission.POST_NOTIFICATIONS"
                    if (hasPermission(permission)) nextStep()
                    else requestPermissions(arrayOf(permission), 100)
                } else nextStep()
            }

            2 -> {
                val permission = Manifest.permission.READ_CONTACTS
                if (hasPermission(permission)) nextStep()
                else requestPermissions(arrayOf(permission), 100)
            }

            3 -> {
                try {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = "*/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }
                    startActivityForResult(intent, 200)
                } catch (_: Exception) {
                    nextStep()
                }
            }

            4 -> nextStep()

            5 -> {
                if (hasUsageAccess()) nextStep()
                else {
                    try {
                        startActivityForResult(
                            Intent("android.settings.USAGE_ACCESS_SETTINGS"),
                            201
                        )
                    } catch (_: Exception) {
                        nextStep()
                    }
                }
            }

            6 -> {
                Toast.makeText(
                    this,
                    "يمكن استخدام تطبيق الرسائل دون قراءة صندوق الرسائل",
                    Toast.LENGTH_LONG
                ).show()
                nextStep()
            }

            7 -> {
                Toast.makeText(
                    this,
                    "سيحترم التطبيق قيود العمل في الخلفية في Android",
                    Toast.LENGTH_LONG
                ).show()
                nextStep()
            }
        }
    }

    private fun nextStep() {
        step++
        showStep()
    }

    private fun finishSetup() {
        prefs.edit().putBoolean("setup_done", true).apply()
        showSuccess()
        registerOrHeartbeat()
    }

    private fun hasPermission(permission: String): Boolean {
        return if (Build.VERSION.SDK_INT < 23) true
        else checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasUsageAccess(): Boolean {
        return try {
            val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            ) == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    private fun showSuccess() {
        val root = makeRoot()
        root.gravity = Gravity.CENTER

        root.addView(makeText("⚙", 70f))
        root.addView(makeText("✓", 100f, green))
        root.addView(makeText("يعمل المنظّم بنجاح", 25f, white))

        connectionText = makeText("جارٍ الاتصال بصفحة التحكم...", 15f, gray)
        root.addView(connectionText)

        addButton(root, "الإعدادات", Color.rgb(48, 48, 48)) {
            showSettings()
        }

        addButton(root, "إعادة فحص الاتصال", blue) {
            registerOrHeartbeat()
        }

        setContentView(root)
    }

    private fun showSettings() {
        val root = makeRoot()
        root.addView(makeText("⚙", 65f))
        root.addView(makeText("إعدادات منظّم الشبكات", 23f))

        val location = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
                hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)

        val contacts = hasPermission(Manifest.permission.READ_CONTACTS)

        val notifications = Build.VERSION.SDK_INT < 33 ||
                hasPermission("android.permission.POST_NOTIFICATIONS")

        root.addView(makeText(
            "الموقع: ${if (location) "مسموح" else "غير ممنوح"}",
            16f, gray
        ))
        root.addView(makeText(
            "جهات الاتصال: ${if (contacts) "مسموح" else "غير ممنوح"}",
            16f, gray
        ))
        root.addView(makeText(
            "الإشعارات: ${if (notifications) "مسموح" else "غير ممنوح"}",
            16f, gray
        ))
        root.addView(makeText(
            "سجل النشاط: ${if (hasUsageAccess()) "مسموح" else "غير ممنوح"}",
            16f, gray
        ))

        addButton(root, "فتح إعدادات أذونات Android", blue) {
            startActivity(
                Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        }

        addButton(root, "العودة", Color.rgb(48, 48, 48)) {
            showSuccess()
        }

        setContentView(root)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100) nextStep()
    }

    @Deprecated("Legacy activity result")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == 200) {
            if (resultCode == RESULT_OK && data?.data != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        data.data!!,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {}
            }
            nextStep()
        }

        if (requestCode == 201) {
            nextStep()
        }
    }

    private fun formBody(values: Map<String, String>): String {
        return values.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" +
                    URLEncoder.encode(it.value, "UTF-8")
        }
    }

    private fun httpRequest(
        path: String,
        method: String,
        values: Map<String, String>,
        token: String? = null
    ): Pair<Int, String> {
        val connection = URL(server + path).openConnection() as HttpURLConnection

        try {
            connection.requestMethod = method
            connection.connectTimeout = 6000
            connection.readTimeout = 6000
            connection.setRequestProperty(
                "Content-Type",
                "application/x-www-form-urlencoded; charset=UTF-8"
            )

            if (!token.isNullOrEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer $token")
            }

            connection.doOutput = true
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use {
                it.write(formBody(values))
                it.flush()
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val response = stream?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: ""

            return Pair(code, response)
        } finally {
            connection.disconnect()
        }
    }

    private fun batteryLevel(): String {
        return try {
            val intent = registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val level = intent?.getIntExtra("level", -1) ?: -1
            val scale = intent?.getIntExtra("scale", 100) ?: 100

            if (level >= 0 && scale > 0) {
                ((level * 100) / scale).toString()
            } else "-1"
        } catch (_: Exception) {
            "-1"
        }
    }

    private fun registerOrHeartbeat() {
        connectionText?.text = "جارٍ الاتصال بالخادم..."

        executor.execute {
            try {
                var token = prefs.getString("device_token", null)

                if (token.isNullOrEmpty()) {
                    val name = "${Build.MANUFACTURER} ${Build.MODEL}"
                    val result = httpRequest(
                        "/api/devices",
                        "POST",
                        mapOf(
                            "name" to name,
                            "kind" to "Android"
                        )
                    )

                    if (result.first !in 200..299) {
                        throw Exception("فشل تسجيل الجهاز: ${result.second}")
                    }

                    val json = JSONObject(result.second)
                    token = json.getString("token")

                    prefs.edit()
                        .putString("device_token", token)
                        .putString("device_id", json.optString("id"))
                        .apply()
                }

                val heartbeat = httpRequest(
                    "/api/heartbeat",
                    "PUT",
                    mapOf("battery" to batteryLevel()),
                    token
                )

                if (heartbeat.first !in 200..299) {
                    throw Exception("فشل إرسال حالة الجهاز: ${heartbeat.second}")
                }

                runOnUiThread {
                    connectionText?.text = "متصل بصفحة التحكم ✓"
                    connectionText?.setTextColor(green)
                }

            } catch (e: Exception) {
                runOnUiThread {
                    connectionText?.text =
                        "غير متصل بالخادم. تأكد من تشغيل Termux والخادم."
                    connectionText?.setTextColor(Color.rgb(255, 170, 70))
                }
            }
        }
    }

    private fun sendHeartbeat() {
        val token = prefs.getString("device_token", null) ?: return

        executor.execute {
            try {
                val result = httpRequest(
                    "/api/heartbeat",
                    "PUT",
                    mapOf("battery" to batteryLevel()),
                    token
                )

                runOnUiThread {
                    if (result.first in 200..299) {
                        connectionText?.text = "متصل بصفحة التحكم ✓"
                        connectionText?.setTextColor(green)
                    } else {
                        connectionText?.text = "تعذر تحديث اتصال الجهاز"
                        connectionText?.setTextColor(Color.rgb(255, 170, 70))
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    connectionText?.text = "الخادم غير متاح حالياً"
                    connectionText?.setTextColor(Color.rgb(255, 170, 70))
                }
            }
        }
    }
}
