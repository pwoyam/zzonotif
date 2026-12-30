package com.zzonotif

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.zzonotif.data.ActivityLog
import com.zzonotif.data.AppSettings
import com.zzonotif.data.LogEntry
import com.zzonotif.data.Prefs
import com.zzonotif.data.QueueStore
import com.zzonotif.relay.RelayDispatcher
import com.zzonotif.relay.RelayWorker
import com.zzonotif.util.AppLabelCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var rootLayout: View
    private lateinit var scrollView: androidx.core.widget.NestedScrollView

    private lateinit var statusDot: View
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvHeroStatus: TextView
    private lateinit var tvHeroSummary: TextView

    private lateinit var pageHome: View
    private lateinit var pageFilters: View
    private lateinit var pageActivity: View

    private lateinit var tabHome: View
    private lateinit var tabFilters: View
    private lateinit var tabActivity: View
    private lateinit var iconTabHome: ImageView
    private lateinit var iconTabFilters: ImageView
    private lateinit var iconTabActivity: ImageView
    private lateinit var labelTabHome: TextView
    private lateinit var labelTabFilters: TextView
    private lateinit var labelTabActivity: TextView

    private lateinit var tvListenerStatus: TextView
    private lateinit var tvSmsStatus: TextView
    private lateinit var tvBatteryStatus: TextView
    private lateinit var btnListenerAccess: MaterialButton
    private lateinit var btnSmsAccess: MaterialButton
    private lateinit var btnBatteryAccess: MaterialButton

    private lateinit var etBaleToken: TextInputEditText
    private lateinit var etBaleChatId: TextInputEditText
    private lateinit var btnTestBale: MaterialButton
    private lateinit var tvBaleTest: TextView
    private lateinit var btnSave: MaterialButton

    private lateinit var swBaleEnabled: MaterialSwitch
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

    private lateinit var btnClearLog: MaterialButton
    private lateinit var llActivityLog: LinearLayout

    private val allApps = ArrayList<Pair<String, String>>()
    private val selectedFilter = HashSet<String>()
    private var allowlistMode = false
    private var currentTab = 0
    private var appsLoadStarted = false
    private var appsLoaded = false
    private var lastRenderKey: String? = null
    private var searchJob: Job? = null
    private val dateTimeFormat by lazy { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("fa", "IR")) }

    private val smsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            updateAllStatus()
            snack(if (granted) "دسترسی پیامک داده شد ✓" else "دسترسی پیامک داده نشد")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applyInsets()
        applySystemBarStyle()
        bindViews()
        loadIntoUi()
        setupListeners()
        switchTab(savedInstanceState?.getInt(KEY_TAB, 0) ?: 0)
        // Warm the queue-count cache off the main thread; the header reads it
        // from memory afterwards instead of querying SQLite on every resume.
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                QueueStore.count(applicationContext)
            } catch (_: Exception) {
            }
            withContext(Dispatchers.Main) { updateHeaderStatus() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, currentTab)
    }

    override fun onResume() {
        super.onResume()
        updateAllStatus()
        refreshLog()
        if (appsLoadStarted) renderAppList(etAppSearch.text?.toString().orEmpty())
    }

    private fun applyInsets() {
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
    }

    private fun applySystemBarStyle() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }

    private fun bindViews() {
        rootLayout = findViewById(R.id.rootLayout)
        scrollView = findViewById(R.id.scrollView)

        statusDot = findViewById(R.id.statusDot)
        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvHeroStatus = findViewById(R.id.tvHeroStatus)
        tvHeroSummary = findViewById(R.id.tvHeroSummary)

        pageHome = findViewById(R.id.pageHome)
        pageFilters = findViewById(R.id.pageFilters)
        pageActivity = findViewById(R.id.pageActivity)

        tabHome = findViewById(R.id.tabHome)
        tabFilters = findViewById(R.id.tabFilters)
        tabActivity = findViewById(R.id.tabActivity)
        iconTabHome = findViewById(R.id.iconTabHome)
        iconTabFilters = findViewById(R.id.iconTabFilters)
        iconTabActivity = findViewById(R.id.iconTabActivity)
        labelTabHome = findViewById(R.id.labelTabHome)
        labelTabFilters = findViewById(R.id.labelTabFilters)
        labelTabActivity = findViewById(R.id.labelTabActivity)

        tvListenerStatus = findViewById(R.id.tvListenerStatus)
        tvSmsStatus = findViewById(R.id.tvSmsStatus)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        btnListenerAccess = findViewById(R.id.btnListenerAccess)
        btnSmsAccess = findViewById(R.id.btnSmsAccess)
        btnBatteryAccess = findViewById(R.id.btnBatteryAccess)

        etBaleToken = findViewById(R.id.etBaleToken)
        etBaleChatId = findViewById(R.id.etBaleChatId)
        btnTestBale = findViewById(R.id.btnTestBale)
        tvBaleTest = findViewById(R.id.tvBaleTest)
        btnSave = findViewById(R.id.btnSave)

        swBaleEnabled = findViewById(R.id.swBaleEnabled)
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

        btnClearLog = findViewById(R.id.btnClearLog)
        llActivityLog = findViewById(R.id.llActivityLog)
    }

    private fun loadIntoUi() {
        val s = Prefs.load(this)
        swBaleEnabled.isChecked = s.baleEnabled
        etBaleToken.setText(s.baleToken)
        etBaleChatId.setText(s.baleChatId)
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
        tabHome.setOnClickListener { switchTab(0) }
        tabFilters.setOnClickListener { switchTab(1) }
        tabActivity.setOnClickListener { switchTab(2) }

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
        btnSave.setOnClickListener { saveForm() }

        btnClearLog.setOnClickListener {
            ActivityLog.clear(this)
            refreshLog()
            snack("تاریخچه پاک شد")
        }

        // Filter toggles persist quietly (the Save button on Home covers credentials).
        swBaleEnabled.setOnCheckedChangeListener { _, _ ->
            persistQuietly()
            updateHeaderStatus()
        }
        swIgnoreOngoing.setOnCheckedChangeListener { _, _ -> persistQuietly() }
        swOtpOnlySms.setOnCheckedChangeListener { _, _ -> persistQuietly() }
        swRedactHistory.setOnCheckedChangeListener { _, _ -> persistQuietly() }

        (findViewById<RadioGroup>(R.id.rgMode)).setOnCheckedChangeListener { _, _ ->
            persistQuietly()
            updateHeaderStatus()
        }

        val appModeListener = RadioGroup.OnCheckedChangeListener { _, checkedId ->
            allowlistMode = checkedId == R.id.rbAllowlist
            updateFilterSummary()
            persistQuietly()
        }
        (findViewById<RadioGroup>(R.id.rgAppMode)).setOnCheckedChangeListener(appModeListener)

        etAppSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                // Debounce: rebuilding 40 checkboxes per keystroke is wasteful.
                searchJob?.cancel()
                val query = s?.toString().orEmpty()
                searchJob = lifecycleScope.launch {
                    delay(180)
                    renderAppList(query)
                }
            }
        })
    }

    // ------------------------------------------------------------------ tabs

    private fun switchTab(index: Int) {
        currentTab = index
        pageHome.visibility = if (index == 0) View.VISIBLE else View.GONE
        pageFilters.visibility = if (index == 1) View.VISIBLE else View.GONE
        pageActivity.visibility = if (index == 2) View.VISIBLE else View.GONE
        styleTab(tabHome, iconTabHome, labelTabHome, index == 0)
        styleTab(tabFilters, iconTabFilters, labelTabFilters, index == 1)
        styleTab(tabActivity, iconTabActivity, labelTabActivity, index == 2)
        scrollView.scrollTo(0, 0)
        // The installed-apps scan (PackageManager IPC per launcher app) only
        // runs when the Filters tab is first opened, not on every cold start.
        if (index == 1 && !appsLoadStarted) loadInstalledApps()
        if (index == 2) refreshLog()
        if (index == 0) updateHeaderStatus()
    }

    private fun styleTab(tab: View, icon: ImageView, label: TextView, active: Boolean) {
        val c = color(if (active) R.color.brand else R.color.muted)
        tab.isSelected = active
        tab.setBackgroundResource(if (active) R.drawable.bg_nav_active else 0)
        icon.setColorFilter(c)
        label.setTextColor(c)
        label.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
    }

    // ------------------------------------------------------------------ status

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

    private fun hasSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED

    private fun isNotificationAccessGranted(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?: return false
        // Parse components properly: a substring check matches other packages
        // that merely contain our package name.
        return flat.split(':').any {
            ComponentName.unflattenFromString(it)?.packageName == packageName
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun updateAllStatus() {
        val listener = isNotificationAccessGranted()
        tvListenerStatus.text = if (listener) "فعال" else "غیرفعال — برای فعال‌سازی بزن"
        tvListenerStatus.setTextColor(color(if (listener) R.color.tx else R.color.err))
        btnListenerAccess.text = if (listener) "تنظیمات" else "فعال‌سازی"

        val sms = hasSmsPermission()
        tvSmsStatus.text = if (sms) "فعال" else "غیرفعال — برای فعال‌سازی بزن"
        tvSmsStatus.setTextColor(color(if (sms) R.color.tx else R.color.err))
        btnSmsAccess.text = if (sms) "تنظیمات" else "فعال‌سازی"

        val battery = isIgnoringBatteryOptimizations()
        tvBatteryStatus.text = if (battery) "فعال" else "غیرفعال — برای فعال‌سازی بزن"
        tvBatteryStatus.setTextColor(color(if (battery) R.color.tx else R.color.err))
        btnBatteryAccess.text = if (battery) "تنظیمات" else "فعال‌سازی"

        updateHeaderStatus()
    }

    private fun updateHeaderStatus() {
        if (!::tvHeroStatus.isInitialized) return
        val s = Prefs.load(this)
        val listener = isNotificationAccessGranted()
        val sms = hasSmsPermission()
        val battery = isIgnoringBatteryOptimizations()
        val queued = try {
            QueueStore.countCached(this)
        } catch (_: Exception) {
            0
        }
        // Listener access is irrelevant in SMS-only mode, and the battery
        // exemption is a reliability hint, not a hard requirement: neither
        // should keep the badge from ever saying "آماده".
        val accessOk = sms && (s.smsOnly || listener)

        when {
            !s.baleEnabled -> {
                setBadge("خاموش", R.color.muted)
                tvHeroStatus.text = "ارسال به بله خاموش است"
                tvHeroSummary.text = "در تب «فیلترها» گزینهٔ «ارسال به بله» را روشن کن."
            }
            !RelayDispatcher.canBale(s) -> {
                setBadge("تنظیم نشده", R.color.warn)
                tvHeroStatus.text = "هنوز به بله وصل نیستی"
                tvHeroSummary.text = "توکن ربات و Chat ID بله را در کارت پایین وارد و ذخیره کن."
            }
            !accessOk -> {
                setBadge("نیاز به دسترسی", R.color.warn)
                val missing = ArrayList<String>()
                if (!s.smsOnly && !listener) missing.add("خواندن اعلان‌ها")
                if (!sms) missing.add("پیامک")
                tvHeroStatus.text = "به بله وصل است، ولی دسترسی‌ها کامل نیست"
                tvHeroSummary.text = "هنوز فعال نشده: ${missing.joinToString("، ")}"
            }
            else -> {
                setBadge("آماده", R.color.ok)
                tvHeroStatus.text = "ارسال به بله فعال است"
                val scope = if (s.smsOnly) "فقط پیامک" else "همه (پیامک + اعلان‌ها)"
                val queueText = if (queued > 0) "$queued مورد در صف ارسال" else "صف ارسال خالی است"
                val batteryText = if (battery) "" else " • معافیت باتری فعال نیست"
                tvHeroSummary.text = "$scope • $queueText$batteryText"
            }
        }
    }

    private fun setBadge(text: String, dotColorRes: Int) {
        tvStatusBadge.text = text
        statusDot.backgroundTintList = ColorStateList.valueOf(color(dotColorRes))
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
        ignoreOngoingSilent = swIgnoreOngoing.isChecked,
        smsOnly = rbSmsOnly.isChecked,
        otpOnlySms = swOtpOnlySms.isChecked,
        redactHistory = swRedactHistory.isChecked,
        allowlistMode = allowlistMode,
        filterApps = selectedFilter.toSet()
    )

    private fun persistQuietly() {
        // Persist filter changes only, on top of the saved settings. Reading the
        // whole form here used to silently save a half-typed token/chat ID from
        // the Home tab over the working credentials.
        val saved = Prefs.load(this)
        Prefs.save(
            this,
            saved.copy(
                baleEnabled = swBaleEnabled.isChecked,
                ignoreOngoingSilent = swIgnoreOngoing.isChecked,
                smsOnly = rbSmsOnly.isChecked,
                otpOnlySms = swOtpOnlySms.isChecked,
                redactHistory = swRedactHistory.isChecked,
                allowlistMode = allowlistMode,
                filterApps = selectedFilter.toSet()
            )
        )
    }

    private fun saveForm(): Boolean {
        val s = readForm()
        if (s.baleEnabled) {
            if (s.baleToken.isBlank() || s.baleChatId.isBlank()) {
                snack("برای بله، توکن ربات و Chat ID را وارد کن")
                return false
            }
        }
        if (!Prefs.save(this, s, commit = true)) {
            snack("ذخیره ناموفق بود — دوباره تلاش کن")
            return false
        }
        if (QueueStore.count(this) > 0) RelayWorker.runNow(this)
        updateHeaderStatus()
        val tokenLooksOff = s.baleEnabled &&
            !Regex("^\\d{5,}:[A-Za-z0-9_-]{20,}$").matches(s.baleToken)
        val chatLooksOff = s.baleEnabled &&
            !Regex("^-?\\d+$").matches(s.baleChatId) &&
            !Regex("^@[A-Za-z0-9_]{4,}$").matches(s.baleChatId)
        snack(
            when {
                tokenLooksOff -> "ذخیره شد، ولی قالب توکن مشکوک است — بررسی کن"
                chatLooksOff -> "ذخیره شد، ولی قالب Chat ID مشکوک است — بررسی کن"
                else -> "تنظیمات ذخیره شد ✓"
            }
        )
        return true
    }

    private fun runBaleTest() {
        val s = readForm()
        tvBaleTest.visibility = View.VISIBLE
        tvBaleTest.text = "در حال تست…"
        tvBaleTest.setTextColor(color(R.color.muted))
        btnTestBale.isEnabled = false
        lifecycleScope.launch {
            try {
                val (ok, msg) = RelayDispatcher.testBale(s)
                val saved = Prefs.load(this@MainActivity)
                val unsaved = ok && (saved.baleToken != s.baleToken || saved.baleChatId != s.baleChatId)
                tvBaleTest.text = when {
                    ok && unsaved -> "✅ اتصال برقرار است — برای فعال‌شدن «ذخیره» را بزن"
                    ok -> "✅ اتصال بله برقرار است"
                    else -> "❌ $msg"
                }
                tvBaleTest.setTextColor(color(if (ok) R.color.brand else R.color.err))
            } finally {
                btnTestBale.isEnabled = true
            }
        }
    }

    // ------------------------------------------------------------------ app filter

    private fun loadInstalledApps() {
        appsLoadStarted = true
        renderAppList(etAppSearch.text?.toString().orEmpty())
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
            appsLoaded = true
            lastRenderKey = null
            renderAppList(etAppSearch.text?.toString().orEmpty())
        }
    }

    private fun renderAppList(query: String) {
        // Skip identical re-renders (every onResume used to rebuild the list).
        val renderKey = "$query|${allApps.size}|$appsLoaded"
        if (renderKey == lastRenderKey && llAppList.childCount > 0) return
        lastRenderKey = renderKey
        llAppList.removeAllViews()
        if (!appsLoaded) {
            llAppList.addView(hintView("در حال خواندن اپ‌های نصب‌شده…"))
            return
        }
        if (allApps.isEmpty()) {
            llAppList.addView(hintView("خواندن اپ‌های نصب‌شده ناموفق بود"))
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
            cb.setTextColor(color(R.color.tx))
            cb.minHeight = (48 * dp).toInt()
            cb.setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt())
            cb.setOnCheckedChangeListener { _, checked ->
                if (checked) selectedFilter.add(pkg) else selectedFilter.remove(pkg)
                updateFilterSummary()
                persistQuietly()
            }
            llAppList.addView(cb)
        }
        if (matches.size > limit) {
            llAppList.addView(hintView("و ${matches.size - limit} اپ دیگر — برای دیدنشان جست‌وجو کن"))
        }
    }

    private fun updateFilterSummary() {
        val mode = if (allowlistMode) "لیست مجاز" else "لیست مسدود"
        if (allowlistMode && selectedFilter.isEmpty()) {
            // Silent footgun: an empty allowlist blocks every notification.
            tvFilterSummary.text = "⚠️ لیست مجاز خالی است — هیچ اعلانی ارسال نمی‌شود"
            tvFilterSummary.setTextColor(color(R.color.err))
        } else {
            tvFilterSummary.text = "${selectedFilter.size} اپ در $mode"
            tvFilterSummary.setTextColor(color(R.color.muted))
        }
    }

    // ------------------------------------------------------------------ activity log

    private fun refreshLog() {
        llActivityLog.removeAllViews()
        val entries = ActivityLog.all(this)
        if (entries.isEmpty()) {
            llActivityLog.addView(emptyState())
            return
        }
        val dp = resources.displayMetrics.density
        for ((i, e) in entries.withIndex()) {
            if (i > 0) {
                val divider = View(this)
                divider.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (1 * dp).toInt().coerceAtLeast(1)
                )
                divider.setBackgroundColor(color(R.color.divider))
                llActivityLog.addView(divider)
            }
            llActivityLog.addView(logRow(e, dp))
        }
    }

    private fun logRow(e: LogEntry, dp: Float): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.layoutDirection = View.LAYOUT_DIRECTION_RTL
        row.setPadding(0, (11 * dp).toInt(), 0, (11 * dp).toInt())

        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        texts.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        val label = TextView(this)
        label.text = e.label
        label.textSize = 14f
        label.setTextColor(color(R.color.tx))
        label.maxLines = 2
        label.ellipsize = TextUtils.TruncateAt.END
        texts.addView(label)

        if (e.preview.isNotBlank() && !e.preview.startsWith("••••")) {
            val prev = TextView(this)
            prev.text = e.preview
            prev.textSize = 12f
            prev.setTextColor(color(R.color.muted))
            prev.maxLines = 1
            prev.ellipsize = TextUtils.TruncateAt.END
            texts.addView(prev)
        }

        val meta = TextView(this)
        meta.text = relativeTime(e.ts)
        meta.textSize = 11f
        meta.setTextColor(color(R.color.muted))
        texts.addView(meta)

        row.addView(texts)

        val badges = LinearLayout(this)
        badges.orientation = LinearLayout.HORIZONTAL
        badges.gravity = Gravity.CENTER_VERTICAL
        badges.layoutDirection = View.LAYOUT_DIRECTION_RTL

        if (e.otp) {
            badges.addView(badge("کد تأیید", R.color.brand, dp))
        }
        val (statusText, statusColor) = when {
            e.status.contains("✅") -> "✅" to R.color.brand
            e.status.contains("❌") && e.status.contains("صف") -> "⏳" to R.color.warn
            e.status.contains("❌") -> "❌" to R.color.err
            else -> "•" to R.color.muted
        }
        badges.addView(badge(statusText, statusColor, dp))

        row.addView(badges)
        return row
    }

    private fun badge(text: String, colorRes: Int, dp: Float): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 11f
        tv.setTextColor(color(colorRes))
        tv.setPadding((8 * dp).toInt(), (3 * dp).toInt(), (8 * dp).toInt(), (3 * dp).toInt())
        val bg = GradientDrawable().apply {
            cornerRadius = 100 * dp
            setColor(ColorUtils.setAlphaComponent(color(colorRes), 0x26))
        }
        tv.background = bg
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.marginStart = (4 * dp).toInt()
        tv.layoutParams = lp
        return tv
    }

    private fun relativeTime(ts: Long): String {
        val diff = System.currentTimeMillis() - ts
        return when {
            diff in 0..59_999 -> "همین حالا"
            diff in 60_000..3_599_999 -> "${diff / 60_000} دقیقه پیش"
            diff in 3_600_000..86_399_999 -> "${diff / 3_600_000} ساعت پیش"
            else -> try {
                dateTimeFormat.format(Date(ts))
            } catch (_: Exception) {
                ""
            }
        }
    }

    private fun emptyState(): View {
        val dp = resources.displayMetrics.density
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.gravity = Gravity.CENTER_HORIZONTAL
        wrap.setPadding(0, (32 * dp).toInt(), 0, (26 * dp).toInt())

        val icon = ImageView(this)
        icon.setImageResource(R.drawable.ic_clock)
        icon.setColorFilter(color(R.color.muted))
        val lp = LinearLayout.LayoutParams((40 * dp).toInt(), (40 * dp).toInt())
        icon.layoutParams = lp
        wrap.addView(icon)

        val title = TextView(this)
        title.text = "هنوز فعالیتی ثبت نشده است"
        title.textSize = 14f
        title.setTextColor(color(R.color.tx))
        title.gravity = Gravity.CENTER
        title.setPadding(0, (10 * dp).toInt(), 0, 0)
        wrap.addView(title)

        val sub = TextView(this)
        sub.text = "اعلان‌ها و پیامک‌ها به محض ارسال اینجا نمایش داده می‌شوند."
        sub.textSize = 12f
        sub.setTextColor(color(R.color.muted))
        sub.gravity = Gravity.CENTER
        sub.setPadding(0, (4 * dp).toInt(), 0, 0)
        wrap.addView(sub)
        return wrap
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
        // Anchor above the floating dock instead of behind it.
        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_SHORT)
            .setAnchorView(findViewById<View>(R.id.bottomDock))
            .show()
    }

    private companion object {
        const val KEY_TAB = "tab"
    }
}
