package com.example.networkorganizer

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : android.app.Activity() {
    private lateinit var content: LinearLayout
    private lateinit var networkInfo: TextView
    private lateinit var scanStatus: TextView
    private lateinit var devicesList: TextView
    private val executor = Executors.newFixedThreadPool(24)
    private val main = android.os.Handler(mainLooper)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildHome()
    }

    private fun buildHome() {
        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 30, 24, 36)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(content)

        val title = TextView(this).apply {
            text = "منظّم الشبكات"
            textSize = 29f
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 6)
        }
        val intro = TextView(this).apply {
            text = "أداة عملية لمعرفة اتصال جهازك وفحص الأجهزة الظاهرة على الشبكة المحلية."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 5, 0, 22)
        }
        content.addView(title)
        content.addView(intro)

        addSectionTitle("حالة الاتصال")
        networkInfo = makeCard("جارٍ قراءة معلومات الشبكة…")
        content.addView(networkInfo)

        val refresh = Button(this).apply {
            text = "تحديث معلومات الشبكة"
            setOnClickListener { showNetworkInfo() }
        }
        content.addView(refresh)

        addSectionTitle("فحص الأجهزة")
        val scanHelp = TextView(this).apply {
            text = "يفحص العناوين داخل نفس نطاق الشبكة. قد لا تظهر الأجهزة التي تمنع الاستجابة أو تكون في وضع توفير الطاقة."
            textSize = 14f
            setPadding(4, 4, 4, 10)
        }
        content.addView(scanHelp)
        val scanButton = Button(this).apply {
            text = "بدء فحص الشبكة"
            setOnClickListener { scanNetwork(this) }
        }
        content.addView(scanButton)
        scanStatus = makeCard("لم يبدأ الفحص بعد")
        content.addView(scanStatus)
        devicesList = makeCard("لا توجد نتائج بعد")
        content.addView(devicesList)

        val privacy = TextView(this).apply {
            text = "الخصوصية: الفحص يتم من هاتفك داخل الشبكة المحلية فقط، ولا يرسل النتائج إلى خادم خارجي."
            textSize = 13f
            setTextColor(0xFF52606D.toInt())
            setPadding(4, 22, 4, 0)
        }
        content.addView(privacy)
        setContentView(scroll)
        showNetworkInfo()
    }

    private fun addSectionTitle(text: String) {
        val view = TextView(this).apply {
            this.text = text
            textSize = 21f
            setPadding(0, 22, 0, 8)
        }
        content.addView(view)
    }

    private fun makeCard(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setPadding(18, 18, 18, 18)
        setBackgroundColor(0xFFF1F4F8.toInt())
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 6, 0, 10) }
    }

    private fun showNetworkInfo() {
        val info = readNetworkInfo()
        networkInfo.text = info
    }

    private fun readNetworkInfo(): String {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork
        val props: LinkProperties? = network?.let { cm.getLinkProperties(it) }
        val addresses = props?.linkAddresses.orEmpty().mapNotNull { it.address as? Inet4Address }
        val local = addresses.firstOrNull()?.hostAddress ?: findLocalIpv4() ?: "غير متاح"
        val prefix = props?.linkAddresses?.firstOrNull { it.address is Inet4Address }?.prefixLength
        val gateway = props?.routes?.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress ?: "غير متاح"
        val transport = if (network == null) "غير متصل" else "متصل بالشبكة"
        return "الحالة: $transport\nعنوان الهاتف: $local\nالبوابة: $gateway\nبادئة الشبكة: ${prefix ?: "غير متاحة"}"
    }

    private fun findLocalIpv4(): String? = try {
        Collections.list(NetworkInterface.getNetworkInterfaces()).asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { Collections.list(it.inetAddresses).asSequence() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .firstOrNull()
    } catch (_: Exception) { null }

    private fun scanNetwork(button: Button) {
        val local = findLocalIpv4()
        if (local == null) {
            Toast.makeText(this, "تعذر معرفة عنوان الشبكة", Toast.LENGTH_LONG).show()
            return
        }
        val base = local.substringBeforeLast('.')
        button.isEnabled = false
        scanStatus.text = "جارٍ فحص $base.0/24…"
        devicesList.text = "يتم البحث عن الأجهزة، انتظر قليلًا…"
        val found = Collections.synchronizedList(mutableListOf<String>())
        for (i in 1..254) {
            val address = "$base.$i"
            executor.submit {
                try {
                    val reachable = InetAddress.getByName(address).isReachable(450)
                    if (reachable) found.add(address)
                } catch (_: Exception) { }
            }
        }
        executor.submit {
            executor.shutdown()
            executor.awaitTermination(45, TimeUnit.SECONDS)
            val sorted = found.distinct().sortedWith(compareBy { ip -> ip.substringAfterLast('.').toIntOrNull() ?: 999 })
            main.post {
                button.isEnabled = true
                scanStatus.text = "اكتمل الفحص — تم العثور على ${sorted.size} جهازًا مستجيبًا"
                devicesList.text = if (sorted.isEmpty()) "لم يتم العثور على أجهزة مستجيبة. تأكد من اتصالك بالواي فاي." else sorted.joinToString("\n") { "• $it" }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
