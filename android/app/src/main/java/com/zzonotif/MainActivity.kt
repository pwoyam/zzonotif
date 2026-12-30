package com.zzonotif

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.zzonotif.data.ActivityLog
import com.zzonotif.data.AppSettings
import com.zzonotif.data.Prefs
import com.zzonotif.data.QueueStore
import com.zzonotif.relay.RelayDispatcher
import com.zzonotif.relay.RelayWorker
import com.zzonotif.util.AppLabelCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var rootLayout: View

    private lateinit var tvListenerStatus: TextView
    private lateinit var tvSmsStatus: TextView
    private lateinit var tvBatteryStatus: TextView
    private lateinit var btnListenerAccess: MaterialButton
    private lateinit var btnSmsAccess: MaterialButton
    private lateinit var btnBatteryAccess: MaterialButton

    private lateinit var swBaleEnabled: MaterialSwitch
    private lateinit var etBaleToken: TextInputEditText
    private lateinit var etBaleChatId: TextInputEditText
    private lateinit var btnTestBale: MaterialButton
    private lateinit var tvBaleTest: TextView

    private lateinit var swTelegramEnabled: MaterialSwitch
    private lateinit var etWorkerUrl: TextInputEditText
    private lateinit var etRelaySecret: TextInputEditText
    private lateinit var swFallbackToBale: MaterialSwitch
    private lateinit var btnTestTelegram: MaterialButton
    private lateinit var tvTelegramTest: TextView

    private lateinit var swIgnoreOngoing: MaterialSwitch
    private lateinit var rbAll: RadioButton
    private lateinit var rbSmsOnly: RadioButton
    private lateinit var swOtpOnlySms: MaterialSwitch
    private lateinit var swRedactHistory: MaterialSwitch
    private lateinit var rbBlocklist: RadioButton
    private lateinit var rbAllowlist: RadioButton
    private lateinit var etAppSearch: TextInputEditText
    private lateinit var tvFilterSummary: TextView
    private lateinit var llAppList: LinearLayout
    private lateinit var btnSave: MaterialButton

    private lateinit var btnClearLog: MaterialButton
    private lateinit var llActivityLog: LinearLayout

    private val allApps = ArrayList<Pair<String, String>>()
    private val selectedFilter = HashSet<String>()
    private var allowlistMode = false

    private val smsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            updateAllStatus()
            snack(if (granted) "دسترسی پیامک داده شد ✓" else "دسترسی پیامک داده نشد")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        loadIntoUi()
        setupListeners()
        loadInstalledApps()
    }

    override fun onResume() {
        super.onResume()
        updateAllStatus()
        refreshLog()
        renderAppList(etAppSearch.text?.toString().orEmpty())
    }

    private fun bindViews() {
        rootLayout = findViewById(R.id.rootLayout)

        tvListenerStatus = findViewById(R.id.tvListenerStatus)
        tvSmsStatus = findViewById(R.id.tvSmsStatus)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        btnListenerAccess = findViewById(R.id.btnListenerAccess)
        btnSmsAccess = findViewById(R.id.btnSmsAccess)
        btnBatteryAccess = findViewById(R.id.btnBatteryAccess)

        swBaleEnabled = findViewById(R.id.swBaleEnabled)
        etBaleToken = findViewById(R.id.etBaleToken)
        etBaleChatId = findViewById(R.id.etBaleChatId)
        btnTestBale = findViewById(R.id.btnTestBale)
        tvBaleTest = findViewById(R.id.tvBaleTest)

        swTelegramEnabled = findViewById(R.id.swTelegramEnabled)
        etWorkerUrl = findViewById(R.id.etWorkerUrl)
        etRelaySecret = findViewById(R.id.etRelaySecret)
        swFallbackToBale = findViewById(R.id.swFallbackToBale)
        btnTestTelegram = findViewById(R.id.btnTestTelegram)
        tvTelegramTest = findViewById(R.id.tvTelegramTest)

        swIgnoreOngoing = findViewById(R.id.swIgnoreOngoing)
        rbAll = findViewById(R.id.rbAll)
        rbSmsOnly = findViewById(R.id.rbSmsOnly)
        swOtpOnlySms = findViewById(R.id.swOtpOnlySms)
        swRedactHistory = findViewById(R.id.swRedactHistory)
        rbBlocklist = findViewById(R.id.rbBlocklist)
        rbAllowlist = findViewById(R.id.rbAllowlist)
        etAppSearch = findViewById(R.id.etAppSearch)
        tvFilterSummary = findViewById(R.id.tvFilterSummary)
        llAppList = findViewById(R.id.llAppList)
        btnSave = findViewById(R.id.btnSave)

        btnClearLog = findViewById(R.id.btnClearLog)
        llActivityLog = findViewById(R.id.llActivityLog)
    }

    private fun loadIntoUi() {
        val s = Prefs.load(this)
        swBaleEnabled.isChecked = s.baleEnabled
        etBaleToken.setText(s.baleToken)
        etBaleChatId.setText(s.baleChatId)
        swTelegramEnabled.isChecked = s.telegramEnabled
        etWorkerUrl.setText(s.workerUrl)
        etRelaySecret.setText(s.relaySecret)
        swFallbackToBale.isChecked = s.fallbackToBale
        swIgnoreOngoing.isChecked = s.ignoreOngoingSilent
        if (s.smsOnly) rbSmsOnly.isChecked = true else rbAll.isChecked = true
        swOtpOnlySms.isChecked = s.otpOnlySms
        swRedactHistory.isChecked = s.redactHistory
        allowlistMode = s.allowlistMode
        if (s.allowlistMode) rbAllowlist.isChecked = true else rbBlocklist.isChecked = true
        selectedFilter.clear()
        selectedFilter.addAll(s.filterApps)
        updateFilterSummary()
    }

    private fun setupListeners() {
        btnListenerAccess.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                } catch (_: Exception) {
                }
            }
        }

        btnSmsAccess.setOnClickListener {
            if (hasSmsPermission()) {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {
                }
            } else {
                smsPermissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
            }
        }

        btnBatteryAccess.setOnClickListener { requestBatteryExemption() }
        btnTestBale.setOnClickListener { runBaleTest() }
        btnTestTelegram.setOnClickListener { runTelegramTest() }
        btnSave.setOnClickListener { saveForm() }

        btnClearLog.setOnClickListener {
            ActivityLog.clear(this)
            refreshLog()
            snack("تاریخچه پاک شد")
        }

        val appModeListener = RadioGroup.OnCheckedChangeListener { _, checkedId ->
            allowlistMode = checkedId == R.id.rbAllowlist
            updateFilterSummary()
        }
        (findViewById<RadioGroup>(R.id.rgAppMode)).setOnCheckedChangeListener(appModeListener)

        etAppSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                renderAppList(s?.toString().orEmpty())
            }
        })
    }

    // ------------------------------------------------------------------ status

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

    private fun hasSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED

    private fun isNotificationAccessGranted(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?: return false
        return flat.split(':').any { it.contains(packageName) }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun updateAllStatus() {
        val listener = isNotificationAccessGranted()
        tvListenerStatus.text =
            if (listener) "دسترسی خواندن اعلان‌ها: فعال ✅" else "دسترسی خواندن اعلان‌ها: غیرفعال ❌"
        tvListenerStatus.setTextColor(color(if (listener) R.color.ok else R.color.err))
        btnListenerAccess.text = if (listener) "تنظیمات" else "فعال‌سازی"

        val sms = hasSmsPermission()
        tvSmsStatus.text =
            if (sms) "دسترسی پیامک: فعال ✅" else "دسترسی پیامک: غیرفعال ❌"
        tvSmsStatus.setTextColor(color(if (sms) R.color.ok else R.color.err))
        btnSmsAccess.text = if (sms) "تنظیمات" else "فعال‌سازی"

        val battery = isIgnoringBatteryOptimizations()
        tvBatteryStatus.text =
            if (battery) "معافیت از بهینه‌سازی باتری: فعال ✅" else "معافیت از بهینه‌سازی باتری: غیرفعال ❌"
        tvBatteryStatus.setTextColor(color(if (battery) R.color.ok else R.color.err))
        btnBatteryAccess.text = if (battery) "تنظیمات" else "فعال‌سازی"
    }

    private fun requestBatteryExemption() {
        if (isIgnoringBatteryOptimizations()) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
            return
        }
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    // ------------------------------------------------------------------ settings

    private fun readForm(): AppSettings = AppSettings(
        baleEnabled = swBaleEnabled.isChecked,
        baleToken = etBaleToken.text?.toString()?.trim().orEmpty(),
        baleChatId = etBaleChatId.text?.toString()?.trim().orEmpty(),
        telegramEnabled = swTelegramEnabled.isChecked,
        workerUrl = etWorkerUrl.text?.toString()?.trim().orEmpty().trimEnd('/'),
        relaySecret = etRelaySecret.text?.toString()?.trim().orEmpty(),
        fallbackToBale = swFallbackToBale.isChecked,
        ignoreOngoingSilent = swIgnoreOngoing.isChecked,
        smsOnly = rbSmsOnly.isChecked,
        otpOnlySms = swOtpOnlySms.isChecked,
        redactHistory = swRedactHistory.isChecked,
        allowlistMode = allowlistMode,
        filterApps = selectedFilter.toSet()
    )

    private fun saveForm(): Boolean {
        val s = readForm()
        if (s.telegramEnabled) {
            if (!s.workerUrl.startsWith("https://")) {
                snack("آدرس Worker باید با https:// شروع شود")
                return false
            }
            if (s.relaySecret.length < 8) {
                snack("کلید مشترک RELAY_SECRET باید حداقل ۸ کاراکتر باشد")
                return false
            }
        }
        if (s.baleEnabled) {
            if (s.baleToken.isBlank() || s.baleChatId.isBlank()) {
                snack("برای بله، توکن ربات و Chat ID را وارد کن")
                return false
            }
        }
        Prefs.save(this, s)
        if (QueueStore.count(this) > 0) RelayWorker.runNow(this)
        snack("تنظیمات ذخیره شد ✓")
        return true
    }

    private fun runBaleTest() {
        val s = readForm()
        tvBaleTest.text = "در حال تست…"
        tvBaleTest.setTextColor(color(R.color.muted))
        lifecycleScope.launch {
            val (ok, msg) = RelayDispatcher.testBale(s)
            tvBaleTest.text = if (ok) "✅ اتصال بله برقرار است" else "❌ $msg"
            tvBaleTest.setTextColor(color(if (ok) R.color.ok else R.color.err))
        }
    }

    private fun runTelegramTest() {
        val s = readForm()
        tvTelegramTest.text = "در حال تست…"
        tvTelegramTest.setTextColor(color(R.color.muted))
        lifecycleScope.launch {
            val (ok, msg) = RelayDispatcher.testTelegram(s)
            tvTelegramTest.text = if (ok) "✅ اتصال تلگرام برقرار است" else "❌ $msg"
            tvTelegramTest.setTextColor(color(if (ok) R.color.ok else R.color.err))
        }
    }

    // ------------------------------------------------------------------ app filter

    private fun loadInstalledApps() {
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) {
                try {
                    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    val resolves = packageManager.queryIntentActivities(intent, 0)
                    val seen = HashSet<String>()
                    val out = ArrayList<Pair<String, String>>()
                    for (ri in resolves) {
                        val pkg = ri.activityInfo?.packageName ?: continue
                        if (pkg == packageName) continue
                        if (!seen.add(pkg)) continue
                        out.add(pkg to AppLabelCache.label(applicationContext, pkg))
                    }
                    out.sortedBy { it.second.lowercase() }
                } catch (_: Exception) {
                    emptyList()
                }
            }
            allApps.clear()
            allApps.addAll(list)
            renderAppList(etAppSearch.text?.toString().orEmpty())
        }
    }

    private fun renderAppList(query: String) {
        llAppList.removeAllViews()
        if (allApps.isEmpty()) {
            llAppList.addView(hintView("در حال خواندن اپ‌های نصب‌شده…"))
            return
        }
        val q = query.trim().lowercase()
        val matches = allApps.filter {
            q.isEmpty() || it.second.lowercase().contains(q) || it.first.lowercase().contains(q)
        }
        if (matches.isEmpty()) {
            llAppList.addView(hintView("اپی پیدا نشد"))
            return
        }
        val dp = resources.displayMetrics.density
        val limit = 40
        for ((pkg, label) in matches.take(limit)) {
            val cb = CheckBox(this)
            cb.text = label
            cb.textSize = 14f
            cb.isChecked = selectedFilter.contains(pkg)
            cb.layoutDirection = View.LAYOUT_DIRECTION_RTL
            cb.setPadding(0, (2 * dp).toInt(), 0, (2 * dp).toInt())
            cb.setOnCheckedChangeListener { _, checked ->
                if (checked) selectedFilter.add(pkg) else selectedFilter.remove(pkg)
                updateFilterSummary()
            }
            llAppList.addView(cb)
        }
        if (matches.size > limit) {
            llAppList.addView(hintView("و ${matches.size - limit} اپ دیگر — برای دیدنشان جست‌وجو کن"))
        }
    }

    private fun updateFilterSummary() {
        val mode = if (allowlistMode) "لیست مجاز" else "لیست مسدود"
        tvFilterSummary.text = "${selectedFilter.size} اپ در $mode"
    }

    // ------------------------------------------------------------------ activity log

    private fun refreshLog() {
        llActivityLog.removeAllViews()
        val entries = ActivityLog.all(this)
        if (entries.isEmpty()) {
            llActivityLog.addView(hintView("هنوز فعالیتی ثبت نشده است"))
            return
        }
        val fmt = SimpleDateFormat("HH:mm", Locale("fa", "IR"))
        val dp = resources.displayMetrics.density
        for (e in entries) {
            val tv = TextView(this)
            val time = try {
                fmt.format(Date(e.ts))
            } catch (_: Exception) {
                ""
            }
            tv.text = "$time • ${e.label}\n${e.status}\n${e.preview}"
            tv.textSize = 13f
            tv.setTextColor(color(R.color.muted))
            tv.setLineSpacing(0f, 1.15f)
            tv.setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt())
            llActivityLog.addView(tv)
        }
    }

    private fun hintView(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 13f
        tv.setTextColor(color(R.color.muted))
        tv.setPadding(0, (8 * resources.displayMetrics.density).toInt(), 0, 0)
        return tv
    }

    private fun snack(message: String) {
        Snackbar.make(rootLayout, message, Snackbar.LENGTH_SHORT).show()
    }
}
