package com.example.networkorganizer

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var content: LinearLayout
    private val items = listOf(
        "الموقع" to "يُستخدم لتحديد موقع هذا الجهاز فقط عند تفعيلك مشاركة الموقع.",
        "الإشعارات" to "يسمح للتطبيق بعرض إشعاراته هو. هذا لا يعني قراءة محادثات أو إشعارات التطبيقات الأخرى.",
        "جهات الاتصال" to "يتيح اختيارياً قراءة جهات الاتصال عند استخدام ميزة تتطلب ذلك.",
        "الصور والملفات" to "ستختار بنفسك الملفات أو الصور التي تريد فتحها أو مشاركتها؛ لن نطلب وصولاً شاملاً للملفات.",
        "معلومات التطبيقات المثبتة" to "يعرض التطبيقات التي يسمح أندرويد للتطبيق برؤيتها، وقد تكون القائمة محدودة وفق النظام.",
        "سجل النشاط" to "يعرض سجل استخدام هذا التطبيق نفسه فقط، ولا يقرأ سجل الهاتف أو نشاط الأشخاص في تطبيقات أخرى.",
        "رسائل SMS" to "الوصول إلى الرسائل النصية مقيّد بشدة من أندرويد ومتجر Google Play. لن نطلب صلاحية قراءة الرسائل أو نسخها.",
        "العمل في الخلفية" to "تعمل المهام الضرورية وفق قيود أندرويد، مع إشعار ظاهر عند الحاجة. لا يوجد إذن عام لتجاوز قيود الخلفية."
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showHome()
        log("فتح التطبيق")
    }

    private fun showHome() {
        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 32)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(content)
        val title = TextView(this).apply {
            text = "منظّم الشبكات"
            textSize = 28f
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 8)
        }
        val intro = TextView(this).apply {
            text = "إدارة الأجهزة المصرّح بها. راجع كل ميزة على حدة؛ رفض أي إذن لا يمنعك من استخدام بقية التطبيق."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 20)
        }
        content.addView(title)
        content.addView(intro)
        val all = Button(this).apply {
            text = "مراجعة الميزات الثماني بالترتيب"
            setOnClickListener { showStep(0) }
        }
        content.addView(all)
        items.forEachIndexed { index, item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(14, 14, 14, 14)
                val params = LinearLayout.LayoutParams(-1, -2)
                params.setMargins(0, 12, 0, 0)
                layoutParams = params
                setBackgroundColor(0xFFF1F4F8.toInt())
            }
            val heading = TextView(this).apply { text = "${index + 1}. ${item.first}"; textSize = 19f }
            val description = TextView(this).apply { text = item.second; textSize = 14f; setPadding(0, 6, 0, 8) }
            val status = TextView(this).apply { text = statusFor(index); textSize = 14f }
            val action = Button(this).apply {
                text = actionFor(index)
                setOnClickListener { handleItem(index) }
            }
            card.addView(heading); card.addView(description); card.addView(status); card.addView(action)
            content.addView(card)
        }
        val logButton = Button(this).apply {
            text = "عرض سجل نشاط التطبيق"
            setOnClickListener { showLog() }
        }
        content.addView(logButton)
        setContentView(scroll)
    }

    private fun showStep(index: Int) {
        if (index >= items.size) {
            Toast.makeText(this, "انتهت مراجعة الميزات الثماني", Toast.LENGTH_LONG).show()
            showHome()
            return
        }
        val item = items[index]
        AlertDialog.Builder(this)
            .setTitle("${index + 1} من 8: ${item.first}")
            .setMessage(item.second + "\n\nيمكنك الرفض والمتابعة، ولن تتوقف بقية الميزات.")
            .setPositiveButton(buttonLabel(index)) { _, _ -> handleItem(index); showStep(index + 1) }
            .setNegativeButton("رفض / تخطي") { _, _ -> log("تخطي: ${item.first}"); showStep(index + 1) }
            .setNeutralButton("لاحقاً") { _, _ -> showHome() }
            .show()
    }

    private fun buttonLabel(index: Int): String = when (index) {
        3 -> "اختيار ملف"
        4 -> "عرض التطبيقات المتاحة"
        5 -> "عرض السجل المحلي"
        6 -> "فهم القيود"
        7 -> "متابعة"
        else -> "متابعة لطلب الإذن"
    }

    private fun handleItem(index: Int) {
        when (index) {
            0 -> requestLocation()
            1 -> requestNotifications()
            2 -> requestContacts()
            3 -> chooseFile()
            4 -> showVisibleApps()
            5 -> showLog()
            6 -> explainSmsRestriction()
            7 -> explainBackground()
        }
    }

    private fun requestLocation() {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine || coarse) { toast("إذن الموقع متاح بالفعل"); return }
        requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 101)
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT < 33) { toast("هذا الإصدار من أندرويد لا يحتاج إذن إشعارات وقت التشغيل"); return }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) { toast("إذن إشعارات التطبيق مسموح"); return }
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
    }

    private fun requestContacts() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) { toast("إذن جهات الاتصال مسموح"); return }
        requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 103)
    }

    private fun chooseFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, 104)
    }

    private fun showVisibleApps() {
        val intent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps = packageManager.queryIntentActivities(intent, 0)
        val names = apps.mapNotNull { it.loadLabel(packageManager)?.toString() }.distinct().sorted()
        AlertDialog.Builder(this).setTitle("التطبيقات الظاهرة (${names.size})")
            .setMessage(if (names.isEmpty()) "لا توجد تطبيقات ظاهرة أو أن النظام قيّد القائمة." else names.take(80).joinToString("\n") + if (names.size > 80) "\n..." else "")
            .setPositiveButton("حسناً", null).show()
        log("عرض قائمة التطبيقات التي يسمح النظام برؤيتها")
    }

    private fun explainSmsRestriction() {
        AlertDialog.Builder(this).setTitle("رسائل SMS")
            .setMessage("هذه النسخة لا تطلب READ_SMS أو RECEIVE_SMS ولا تقرأ الرسائل. أندرويد وGoogle Play يقيّدان هذه الصلاحيات لتطبيقات محددة وبشروط صارمة. يمكن إضافة ميزة قانونية فقط إذا استوفت شروط النظام والمتجر وبموافقة واضحة.")
            .setPositiveButton("فهمت", null).show()
    }

    private fun explainBackground() {
        AlertDialog.Builder(this).setTitle("العمل في الخلفية")
            .setMessage("سيستخدم التطبيق مهام أندرويد المجدولة عند الحاجة. بعض المهام قد تتوقف بسبب توفير البطارية، وأي خدمة مستمرة ستظهر بإشعار واضح. لا نحاول إخفاء التطبيق أو تجاوز قيود النظام.")
            .setPositiveButton("فهمت", null).show()
    }

    private fun statusFor(index: Int): String = when (index) {
        0 -> if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) "الحالة: مسموح" else "الحالة: لم يُمنح"
        1 -> if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) "الحالة: إشعارات التطبيق متاحة" else "الحالة: لم يُمنح"
        2 -> if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) "الحالة: مسموح" else "الحالة: لم يُمنح"
        3 -> "الحالة: يختار المستخدم الملفات عند الحاجة"
        4 -> "الحالة: قائمة محدودة حسب أندرويد"
        5 -> "الحالة: سجل محلي لهذا التطبيق فقط"
        6 -> "الحالة: غير مفعّل؛ صلاحيات SMS مقيّدة"
        else -> "الحالة: مهام وفق قيود أندرويد"
    }

    private fun actionFor(index: Int): String = when (index) {
        0 -> "طلب إذن الموقع"; 1 -> "طلب إذن الإشعارات"; 2 -> "طلب إذن جهات الاتصال"
        3 -> "اختيار صورة أو ملف"; 4 -> "عرض التطبيقات المتاحة"; 5 -> "عرض سجل النشاط"
        6 -> "تفاصيل قيود SMS"; else -> "تفاصيل العمل بالخلفية"
    }

    private fun log(message: String) {
        val prefs = getSharedPreferences("activity_log", MODE_PRIVATE)
        val old = prefs.getString("entries", "") ?: ""
        val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        prefs.edit().putString("entries", ("$time — $message\n" + old).take(5000)).apply()
    }

    private fun showLog() {
        val entries = getSharedPreferences("activity_log", MODE_PRIVATE).getString("entries", "لا يوجد نشاط بعد")
        AlertDialog.Builder(this).setTitle("سجل نشاط التطبيق").setMessage(entries)
            .setPositiveButton("إغلاق", null).setNegativeButton("مسح السجل") { _, _ ->
                getSharedPreferences("activity_log", MODE_PRIVATE).edit().clear().apply(); toast("تم مسح السجل المحلي")
            }.show()
    }

    @Deprecated("Android document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 104 && resultCode == RESULT_OK) {
            val uri: Uri? = data?.data
            if (uri != null) {
                val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && col >= 0) cursor.getString(col) else "ملف مختار"
                } ?: "ملف مختار"
                log("اختار المستخدم ملفاً: $name")
                toast("تم اختيار: $name")
            }
        }
    }

    @Deprecated("Deprecated by Android; retained for runtime permission callback")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults.any { it == PackageManager.PERMISSION_GRANTED }
        val label = when (requestCode) { 101 -> "الموقع"; 102 -> "الإشعارات"; 103 -> "جهات الاتصال"; else -> "الإذن" }
        log("نتيجة إذن $label: ${if (granted) "مسموح" else "مرفوض"}")
        toast(if (granted) "تم منح الإذن" else "تم الرفض؛ بقية التطبيق تعمل")
        showHome()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
