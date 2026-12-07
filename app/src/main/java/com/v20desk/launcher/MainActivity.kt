package com.v20desk.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val icon: Drawable
)

sealed class DesktopEntry {
    data class Builtin(val id: String, val title: String, val badge: String, val colorHex: String) : DesktopEntry()
    data class AndroidApp(val app: InstalledAppItem) : DesktopEntry()
}

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var metrics: V20Metrics

    private lateinit var rootContainer: FrameLayout
    private lateinit var desktopGrid: GridView
    private lateinit var clockCardTime: TextView
    private lateinit var clockCardMeta: TextView
    private lateinit var taskbarContainer: LinearLayout
    private lateinit var taskbarPinnedStrip: LinearLayout
    private lateinit var taskbarClockTime: TextView
    private lateinit var taskbarClockDate: TextView
    private lateinit var taskbarStatusText: TextView

    private lateinit var startMenuOverlay: FrameLayout
    private lateinit var startSearchInput: EditText
    private lateinit var startModeToggle: TextView
    private lateinit var startTilesGrid: GridLayout
    private lateinit var startAppsListView: ListView

    private lateinit var actionCenterOverlay: FrameLayout
    private lateinit var explorerContainer: FrameLayout
    private var fileExplorer: FileExplorerOverlay? = null

    private var allInstalledApps: List<InstalledAppItem> = emptyList()
    private var filteredApps: List<InstalledAppItem> = emptyList()
    private var desktopEntries: List<DesktopEntry> = emptyList()

    private val desktopPackages = linkedSetOf<String>()
    private val tilePackages = linkedSetOf<String>()
    private val taskbarPackages = linkedSetOf<String>()
    private var useFreeformMode = false
    private var searchKeyword = ""
    private var lastBackMs = 0L

    private lateinit var desktopAdapter: DesktopAdapter
    private lateinit var startListAdapter: StartListAdapter

    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val fullDateFmt = SimpleDateFormat("M월 d일 (E)", Locale.KOREAN)

    private var batteryLevel = -1
    private var batteryCharging = false

    private val clockTicker = object : Runnable {
        override fun run() {
            updateClockAndStatus()
            handler.postDelayed(this, 15_000L)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (level >= 0 && scale > 0) {
                batteryLevel = (level * 100) / scale
            }
            batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            updateClockAndStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("v20_win10_prefs", Context.MODE_PRIVATE)
        loadSavedPins()
        metrics = V20LayoutMetrics.inspect(this)

        // 기본 실행 모드: 시스템 프리폼이 실제로 켜져 있을 때만 사용자 설정 반영
        useFreeformMode = isFreeformEnabledInSystem() && prefs.getBoolean("use_freeform", true)

        buildWin10Ui()
        setContentView(rootContainer)

        loadInstalledAppsAsync()
        val batFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(batteryReceiver, batFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(batteryReceiver, batFilter)
        }
        handler.post(clockTicker)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(clockTicker)
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: Exception) {
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        metrics = V20LayoutMetrics.inspect(this)
        rebuildResponsiveLayout()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2001) {
            fileExplorer?.refresh()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            explorerContainer.visibility == View.VISIBLE -> {
                explorerContainer.visibility = View.GONE
            }
            actionCenterOverlay.visibility == View.VISIBLE -> {
                actionCenterOverlay.visibility = View.GONE
            }
            startMenuOverlay.visibility == View.VISIBLE -> {
                startMenuOverlay.visibility = View.GONE
            }
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackMs < 2000L) {
                    exitToLgHome()
                } else {
                    lastBackMs = now
                    Toast.makeText(this, "뒤로가기를 한 번 더 누르면 LG 기본 홈으로 나갑니다.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun buildWin10Ui() {
        rootContainer = FrameLayout(this)

        // 1. Native Windows 10 Hero Blue Wallpaper
        rootContainer.addView(
            Win10WallpaperView(this),
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        // 2. Main Vertical Workspace (Desktop Area + Bottom Taskbar)
        val mainColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val workspaceArea = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        // Top-right Windows 10 Clock & LG V20 Resolution Status Card
        val clockWidget = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            background = GradientDrawable().apply {
                setColor(Color.argb(165, 14, 19, 30))
                setStroke(1, Color.argb(45, 255, 255, 255))
                cornerRadius = dp(2f).toFloat()
            }
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            setOnClickListener { toggleActionCenter() }
        }
        clockCardTime = TextView(this).apply {
            textSize = if (metrics.isLargeDisplay) 22f else 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.END
        }
        clockCardMeta = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.END
        }
        clockWidget.addView(clockCardTime)
        clockWidget.addView(clockCardMeta)

        // Desktop Grid
        desktopAdapter = DesktopAdapter()
        desktopGrid = GridView(this).apply {
            numColumns = metrics.desktopColumns
            verticalSpacing = dp(8f)
            horizontalSpacing = dp(6f)
            setPadding(
                dp(10f),
                if (metrics.isLandscape) dp(12f) else dp(76f),
                dp(10f),
                dp(10f)
            )
            clipToPadding = false
            adapter = desktopAdapter
            setOnItemClickListener { _, _, position, _ ->
                handleDesktopTap(desktopEntries[position])
            }
            setOnItemLongClickListener { _, _, position, _ ->
                val item = desktopEntries[position]
                if (item is DesktopEntry.AndroidApp) {
                    showAppActionDialog(item.app)
                }
                true
            }
        }

        workspaceArea.addView(
            desktopGrid,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )
        val clockLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = dp(10f)
            rightMargin = dp(10f)
        }
        workspaceArea.addView(clockWidget, clockLp)

        // 3. Windows 10 Bottom Taskbar
        taskbarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(242, 14, 18, 26))
        }

        val startBtn = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { toggleStartMenu() }
            addView(
                Win10StartLogoView(this@MainActivity),
                FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER)
            )
        }
        taskbarContainer.addView(startBtn, LinearLayout.LayoutParams(dp(48f), FrameLayout.LayoutParams.MATCH_PARENT))

        val searchBtn = TextView(this).apply {
            text = if (metrics.isLargeDisplay) "검색하려면 여기에 입력" else "검색"
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundColor(Color.parseColor("#1D2432"))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), 0, dp(12f), 0)
            setOnClickListener {
                if (startMenuOverlay.visibility != View.VISIBLE) {
                    toggleStartMenu()
                }
                startSearchInput.requestFocus()
            }
        }
        taskbarContainer.addView(
            searchBtn,
            LinearLayout.LayoutParams(
                if (metrics.isLargeDisplay) dp(170f) else dp(56f),
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val pinnedScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        taskbarPinnedStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), 0, dp(4f), 0)
        }
        pinnedScroll.addView(taskbarPinnedStrip)
        taskbarContainer.addView(pinnedScroll)

        // Right System Tray + LG Home Safe Exit
        val homeExitBtn = TextView(this).apply {
            text = "LG홈"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#BE123C"))
            gravity = Gravity.CENTER
            setPadding(dp(8f), 0, dp(8f), 0)
            setOnClickListener { exitToLgHome() }
        }
        taskbarContainer.addView(homeExitBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT))

        taskbarStatusText = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(dp(8f), 0, dp(6f), 0)
            setOnClickListener { toggleActionCenter() }
        }
        taskbarContainer.addView(taskbarStatusText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val clockBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(8f), 0, dp(8f), 0)
            setOnClickListener { toggleActionCenter() }
        }
        taskbarClockTime = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.END
        }
        taskbarClockDate = TextView(this).apply {
            textSize = 10f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.END
        }
        clockBox.addView(taskbarClockTime)
        clockBox.addView(taskbarClockDate)
        taskbarContainer.addView(clockBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // Far-right Win10 Show Desktop sliver
        val showDesktopSliver = View(this).apply {
            setBackgroundColor(Color.argb(40, 255, 255, 255))
            setOnClickListener {
                startMenuOverlay.visibility = View.GONE
                actionCenterOverlay.visibility = View.GONE
                explorerContainer.visibility = View.GONE
            }
        }
        taskbarContainer.addView(showDesktopSliver, LinearLayout.LayoutParams(dp(8f), FrameLayout.LayoutParams.MATCH_PARENT))

        mainColumn.addView(workspaceArea)
        mainColumn.addView(
            taskbarContainer,
            LinearLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, metrics.taskbarHeightPx)
        )
        rootContainer.addView(
            mainColumn,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        // 4. Native File Explorer Overlay ("내 PC")
        explorerContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            setOnClickListener { visibility = View.GONE }
        }
        rootContainer.addView(
            explorerContainer,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                bottomMargin = metrics.taskbarHeightPx
            }
        )

        // 5. Windows 10 Start Menu Overlay
        buildStartMenuOverlay()
        rootContainer.addView(
            startMenuOverlay,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                bottomMargin = metrics.taskbarHeightPx
            }
        )

        // 6. Windows 10 Action Center Overlay
        buildActionCenterOverlay()
        rootContainer.addView(
            actionCenterOverlay,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                bottomMargin = metrics.taskbarHeightPx
            }
        )

        refreshDesktopEntries()
        updateClockAndStatus()
    }

    private fun buildStartMenuOverlay() {
        startMenuOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.argb(90, 0, 0, 0))
            setOnClickListener { visibility = View.GONE }
        }

        val cardWidth = if (metrics.isLargeDisplay) dp(680f) else FrameLayout.LayoutParams.MATCH_PARENT
        val cardHeight = if (metrics.isLargeDisplay) dp(520f) else (metrics.heightPx * 0.78f).toInt()

        val menuCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                setColor(Color.argb(246, 22, 27, 36))
                setStroke(1, Color.argb(55, 255, 255, 255))
            }
            isClickable = true
        }

        // Left Power/System Rail
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#10141C"))
            setPadding(0, dp(8f), 0, dp(8f))
        }
        fun addRailButton(label: String, bgHex: String, onClick: () -> Unit) {
            val btn = TextView(this).apply {
                text = label
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor(bgHex))
                setPadding(dp(2f), dp(10f), dp(2f), dp(10f))
                val lp = LinearLayout.LayoutParams(dp(42f), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(6f)
                }
                layoutParams = lp
                setOnClickListener { onClick() }
            }
            rail.addView(btn)
        }
        addRailButton("내PC", "#D97706") {
            startMenuOverlay.visibility = View.GONE
            openFileExplorer()
        }
        addRailButton("설정", "#334155") {
            startMenuOverlay.visibility = View.GONE
            openAndroidSettings(Settings.ACTION_SETTINGS)
        }
        addRailButton("홈선택", "#0078D7") {
            startMenuOverlay.visibility = View.GONE
            openAndroidSettings(Settings.ACTION_HOME_SETTINGS)
        }
        addRailButton("종료", "#BE123C") {
            startMenuOverlay.visibility = View.GONE
            exitToLgHome()
        }
        menuCard.addView(rail, LinearLayout.LayoutParams(dp(48f), LinearLayout.LayoutParams.MATCH_PARENT))

        // Main Content (Landscape: Side-by-side / Portrait: Stacked Tiles + Apps)
        val contentArea = LinearLayout(this).apply {
            orientation = if (metrics.isLargeDisplay) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }

        // Apps Column
        val appsColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (metrics.isLargeDisplay) {
                LinearLayout.LayoutParams(dp(270f), LinearLayout.LayoutParams.MATCH_PARENT)
            } else {
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            }
        }

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(8f), dp(8f), dp(6f))
        }
        startSearchInput = EditText(this).apply {
            hint = "V20 앱 검색..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 12f
            setSingleLine(true)
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    searchKeyword = s?.toString()?.trim()?.lowercase(Locale.getDefault()) ?: ""
                    applyAppFilter()
                }
            })
        }
        startModeToggle = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(7f), dp(8f), dp(7f))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(6f)
            }
            layoutParams = lp
            setOnClickListener {
                if (!isFreeformEnabledInSystem()) {
                    Toast.makeText(
                        this@MainActivity,
                        "프리폼 창 모드를 쓰려면 개발자/ADB 프리폼 활성화가 필요합니다. 현재 전체 화면으로 실행됩니다.",
                        Toast.LENGTH_LONG
                    ).show()
                    useFreeformMode = false
                } else {
                    useFreeformMode = !useFreeformMode
                    prefs.edit().putBoolean("use_freeform", useFreeformMode).apply()
                }
                updateModeToggleLabel()
            }
        }
        updateModeToggleLabel()

        searchRow.addView(startSearchInput)
        searchRow.addView(startModeToggle)
        appsColumn.addView(searchRow)

        startListAdapter = StartListAdapter()
        startAppsListView = ListView(this).apply {
            adapter = startListAdapter
            dividerHeight = 0
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setOnItemClickListener { _, _, position, _ ->
                val target = filteredApps.getOrNull(position) ?: return@setOnItemClickListener
                startMenuOverlay.visibility = View.GONE
                launchAndroidApp(target.packageName, useFreeformMode)
            }
            setOnItemLongClickListener { _, _, position, _ ->
                val target = filteredApps.getOrNull(position) ?: return@setOnItemLongClickListener false
                showAppActionDialog(target)
                true
            }
        }
        appsColumn.addView(startAppsListView)

        // Tiles Column
        val tilesScroll = ScrollView(this).apply {
            layoutParams = if (metrics.isLargeDisplay) {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            } else {
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(165f))
            }
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        }
        startTilesGrid = GridLayout(this).apply {
            columnCount = metrics.startTileColumns
        }
        tilesScroll.addView(startTilesGrid)

        if (metrics.isLargeDisplay) {
            contentArea.addView(appsColumn)
            contentArea.addView(tilesScroll)
        } else {
            contentArea.addView(tilesScroll)
            contentArea.addView(appsColumn)
        }

        menuCard.addView(contentArea)

        val cardLp = FrameLayout.LayoutParams(cardWidth, cardHeight, Gravity.BOTTOM or Gravity.START)
        startMenuOverlay.addView(menuCard, cardLp)
        rebuildStartTiles()
    }

    private fun buildActionCenterOverlay() {
        actionCenterOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.argb(90, 0, 0, 0))
            setOnClickListener { visibility = View.GONE }
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(246, 22, 27, 36))
                setStroke(1, Color.argb(55, 255, 255, 255))
            }
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
            isClickable = true
        }

        val header = TextView(this).apply {
            text = "LG V20 알림 센터 · 기기 설정"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        val infoTv = TextView(this).apply {
            text = "모델: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})\n" +
                "네이티브 해상도: ${metrics.widthPx}×${metrics.heightPx} (${metrics.densityDpi}dpi) · " +
                "프리폼: ${if (isFreeformEnabledInSystem()) "활성화됨" else "미활성(전체화면)"}"
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, dp(6f), 0, dp(12f))
        }
        panel.addView(header)
        panel.addView(infoTv)

        val grid = GridLayout(this).apply {
            columnCount = 2
        }
        val actions = listOf(
            "내 PC (파일 탐색)" to {
                actionCenterOverlay.visibility = View.GONE
                openFileExplorer()
            },
            "Wi-Fi 설정" to {
                actionCenterOverlay.visibility = View.GONE
                openAndroidSettings(Settings.ACTION_WIFI_SETTINGS)
            },
            "블루투스 설정" to {
                actionCenterOverlay.visibility = View.GONE
                openAndroidSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            },
            "디스플레이 설정" to {
                actionCenterOverlay.visibility = View.GONE
                openAndroidSettings(Settings.ACTION_DISPLAY_SETTINGS)
            },
            "소리 · Quad DAC" to {
                actionCenterOverlay.visibility = View.GONE
                openAndroidSettings(Settings.ACTION_SOUND_SETTINGS)
            },
            "개발자 옵션" to {
                actionCenterOverlay.visibility = View.GONE
                openAndroidSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            },
            "기본 홈 변경" to {
                actionCenterOverlay.visibility = View.GONE
                openAndroidSettings(Settings.ACTION_HOME_SETTINGS)
            },
            "LG 홈으로 나가기" to {
                actionCenterOverlay.visibility = View.GONE
                exitToLgHome()
            }
        )
        actions.forEach { (label, handlerFn) ->
            val tile = TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(
                    if (label.contains("LG 홈")) Color.parseColor("#BE123C") else Color.parseColor("#252E3E")
                )
                setPadding(dp(10f), dp(12f), dp(10f), dp(12f))
                val lp = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
                }
                layoutParams = lp
                setOnClickListener { handlerFn() }
            }
            grid.addView(tile)
        }
        panel.addView(grid)

        val panelW = if (metrics.isLargeDisplay) dp(320f) else minOf(metrics.widthPx - dp(16f), dp(330f))
        val panelLp = FrameLayout.LayoutParams(
            panelW,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.END
        )
        actionCenterOverlay.addView(panel, panelLp)
    }

    private fun rebuildResponsiveLayout() {
        desktopGrid.numColumns = metrics.desktopColumns
        desktopGrid.setPadding(
            dp(10f),
            if (metrics.isLandscape) dp(12f) else dp(76f),
            dp(10f),
            dp(10f)
        )
        taskbarContainer.layoutParams = LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            metrics.taskbarHeightPx
        )
        desktopAdapter.notifyDataSetChanged()
        rebuildStartTiles()
    }

    private fun loadInstalledAppsAsync() {
        Thread {
            val pm = packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
            }

            val collator = Collator.getInstance(Locale.KOREAN)
            val list = resolveInfos
                .filter { it.activityInfo.packageName != packageName }
                .distinctBy { it.activityInfo.packageName }
                .map { info ->
                    InstalledAppItem(
                        packageName = info.activityInfo.packageName,
                        label = info.loadLabel(pm).toString(),
                        icon = info.loadIcon(pm)
                    )
                }
                .sortedWith { a, b -> collator.compare(a.label, b.label) }

            handler.post {
                allInstalledApps = list
                seedInitialPinsIfEmpty(list)
                applyAppFilter()
                refreshDesktopEntries()
                rebuildTaskbarPins()
                rebuildStartTiles()
            }
        }.start()
    }

    private fun seedInitialPinsIfEmpty(apps: List<InstalledAppItem>) {
        if (prefs.getBoolean("seeded_v1", false)) return
        val preferredKeywords = listOf("chrome", "dialer", "phone", "messaging", "mms", "camera", "gallery", "youtube", "music", "settings")
        apps.forEach { app ->
            val lower = app.packageName.lowercase(Locale.US)
            if (preferredKeywords.any { lower.contains(it) }) {
                if (desktopPackages.size < 6) desktopPackages.add(app.packageName)
                if (tilePackages.size < 6) tilePackages.add(app.packageName)
                if (taskbarPackages.size < 4) taskbarPackages.add(app.packageName)
            }
        }
        savePins()
        prefs.edit().putBoolean("seeded_v1", true).apply()
    }

    private fun loadSavedPins() {
        desktopPackages.clear()
        desktopPackages.addAll(prefs.getStringSet("desktop_pkgs", emptySet()).orEmpty())
        tilePackages.clear()
        tilePackages.addAll(prefs.getStringSet("tile_pkgs", emptySet()).orEmpty())
        taskbarPackages.clear()
        taskbarPackages.addAll(prefs.getStringSet("taskbar_pkgs", emptySet()).orEmpty())
    }

    private fun savePins() {
        prefs.edit()
            .putStringSet("desktop_pkgs", desktopPackages.toSet())
            .putStringSet("tile_pkgs", tilePackages.toSet())
            .putStringSet("taskbar_pkgs", taskbarPackages.toSet())
            .apply()
    }

    private fun applyAppFilter() {
        filteredApps = if (searchKeyword.isEmpty()) {
            allInstalledApps
        } else {
            allInstalledApps.filter {
                it.label.lowercase(Locale.getDefault()).contains(searchKeyword) ||
                    it.packageName.lowercase(Locale.US).contains(searchKeyword)
            }
        }
        startListAdapter.notifyDataSetChanged()
    }

    private fun refreshDesktopEntries() {
        val list = mutableListOf<DesktopEntry>(
            DesktopEntry.Builtin("pc", "내 PC", "PC", "#D97706"),
            DesktopEntry.Builtin("settings", "Windows 설정", "SET", "#334155"),
            DesktopEntry.Builtin("home", "기본 홈 전환", "HOME", "#0078D7")
        )
        allInstalledApps
            .filter { desktopPackages.contains(it.packageName) }
            .forEach { list.add(DesktopEntry.AndroidApp(it)) }
        desktopEntries = list
        desktopAdapter.notifyDataSetChanged()
    }

    private fun rebuildTaskbarPins() {
        taskbarPinnedStrip.removeAllViews()
        allInstalledApps
            .filter { taskbarPackages.contains(it.packageName) }
            .forEach { app ->
                val iv = ImageView(this).apply {
                    setImageDrawable(app.icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
                    setOnClickListener { launchAndroidApp(app.packageName, useFreeformMode) }
                    setOnLongClickListener {
                        showAppActionDialog(app)
                        true
                    }
                }
                taskbarPinnedStrip.addView(
                    iv,
                    LinearLayout.LayoutParams(dp(42f), FrameLayout.LayoutParams.MATCH_PARENT)
                )
            }
    }

    private fun rebuildStartTiles() {
        if (!::startTilesGrid.isInitialized) return
        startTilesGrid.removeAllViews()
        startTilesGrid.columnCount = metrics.startTileColumns

        fun addMetroTile(title: String, sub: String, bgHex: String, icon: Drawable?, spanCols: Int, onClick: () -> Unit) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM
                setBackgroundColor(Color.parseColor(bgHex))
                setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
                setOnClickListener { onClick() }
            }
            if (icon != null) {
                val iv = ImageView(this).apply {
                    setImageDrawable(icon)
                    layoutParams = LinearLayout.LayoutParams(dp(28f), dp(28f)).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        bottomMargin = dp(6f)
                    }
                }
                tile.addView(iv)
            } else {
                val subTv = TextView(this).apply {
                    text = sub
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                }
                tile.addView(subTv)
            }
            val titleTv = TextView(this).apply {
                text = title
                textSize = 11f
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            tile.addView(titleTv)

            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = dp(74f)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, spanCols, spanCols.toFloat())
                setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
            }
            startTilesGrid.addView(tile, lp)
        }

        addMetroTile("내 PC (파일 탐색기)", "PC", "#D97706", null, 1) {
            startMenuOverlay.visibility = View.GONE
            openFileExplorer()
        }
        addMetroTile("Quad DAC · 사운드", "DAC", "#5C2D91", null, 1) {
            startMenuOverlay.visibility = View.GONE
            openAndroidSettings(Settings.ACTION_SOUND_SETTINGS)
        }
        if (metrics.startTileColumns >= 3) {
            addMetroTile("LG V20 해상도 유지", "${metrics.widthPx}×${metrics.heightPx}", "#0078D7", null, 1) {
                startMenuOverlay.visibility = View.GONE
                openAndroidSettings(Settings.ACTION_DISPLAY_SETTINGS)
            }
        }

        allInstalledApps
            .filter { tilePackages.contains(it.packageName) }
            .forEach { app ->
                addMetroTile(app.label, "", "#1E293B", app.icon, 1) {
                    startMenuOverlay.visibility = View.GONE
                    launchAndroidApp(app.packageName, useFreeformMode)
                }
            }
    }

    private fun handleDesktopTap(entry: DesktopEntry) {
        when (entry) {
            is DesktopEntry.Builtin -> {
                when (entry.id) {
                    "pc" -> openFileExplorer()
                    "settings" -> openAndroidSettings(Settings.ACTION_SETTINGS)
                    "home" -> openAndroidSettings(Settings.ACTION_HOME_SETTINGS)
                }
            }
            is DesktopEntry.AndroidApp -> {
                launchAndroidApp(entry.app.packageName, useFreeformMode)
            }
        }
    }

    private fun showAppActionDialog(app: InstalledAppItem) {
        val onDesk = desktopPackages.contains(app.packageName)
        val onTile = tilePackages.contains(app.packageName)
        val onBar = taskbarPackages.contains(app.packageName)

        val labels = arrayOf(
            "전체 화면으로 실행",
            "프리폼 창 모드로 실행",
            if (onDesk) "바탕화면에서 제거" else "바탕화면에 바로가기 추가",
            if (onTile) "시작 타일에서 제거" else "시작 타일에 고정",
            if (onBar) "작업 표시줄에서 제거" else "작업 표시줄에 고정",
            "안드로이드 앱 정보"
        )
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> launchAndroidApp(app.packageName, false)
                    1 -> launchAndroidApp(app.packageName, true)
                    2 -> {
                        if (onDesk) desktopPackages.remove(app.packageName) else desktopPackages.add(app.packageName)
                        savePins()
                        refreshDesktopEntries()
                    }
                    3 -> {
                        if (onTile) tilePackages.remove(app.packageName) else tilePackages.add(app.packageName)
                        savePins()
                        rebuildStartTiles()
                    }
                    4 -> {
                        if (onBar) taskbarPackages.remove(app.packageName) else taskbarPackages.add(app.packageName)
                        savePins()
                        rebuildTaskbarPins()
                    }
                    5 -> {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${app.packageName}")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(intent)
                    }
                }
            }
            .show()
    }

    private fun openFileExplorer() {
        explorerContainer.removeAllViews()
        val exp = FileExplorerOverlay(this, metrics) {
            explorerContainer.visibility = View.GONE
        }
        fileExplorer = exp
        val w = if (metrics.isLargeDisplay) minOf(metrics.widthPx - dp(40f), dp(780f)) else FrameLayout.LayoutParams.MATCH_PARENT
        val h = if (metrics.isLargeDisplay) minOf(metrics.heightPx - metrics.taskbarHeightPx - dp(32f), dp(520f)) else FrameLayout.LayoutParams.MATCH_PARENT
        explorerContainer.addView(exp, FrameLayout.LayoutParams(w, h, Gravity.CENTER))
        explorerContainer.visibility = View.VISIBLE
    }

    private fun toggleStartMenu() {
        actionCenterOverlay.visibility = View.GONE
        startMenuOverlay.visibility =
            if (startMenuOverlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun toggleActionCenter() {
        startMenuOverlay.visibility = View.GONE
        actionCenterOverlay.visibility =
            if (actionCenterOverlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun updateModeToggleLabel() {
        startModeToggle.text = if (useFreeformMode) "창모드" else "전체화면"
        startModeToggle.setBackgroundColor(
            if (useFreeformMode) Color.parseColor("#0078D7") else Color.parseColor("#334155")
        )
    }

    private fun updateClockAndStatus() {
        val now = Date()
        val t = timeFmt.format(now)
        val d = dateFmt.format(now)
        val fullD = fullDateFmt.format(now)

        val batStr = if (batteryLevel >= 0) {
            if (batteryCharging) "충전 ${batteryLevel}%" else "${batteryLevel}%"
        } else {
            ""
        }
        val netStr = if (isWifiConnected()) "Wi-Fi" else "오프라인"

        clockCardTime.text = t
        clockCardMeta.text = "$fullD · ${metrics.widthPx}×${metrics.heightPx} · $batStr"
        taskbarClockTime.text = t
        taskbarClockDate.text = d
        taskbarStatusText.text = if (batStr.isNotEmpty()) "$netStr $batStr" else netStr
    }

    private fun isWifiConnected(): Boolean {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun isFreeformEnabledInSystem(): Boolean {
        return try {
            Settings.Global.getInt(contentResolver, "enable_freeform_support", 0) == 1
        } catch (_: Exception) {
            false
        }
    }

    private fun launchAndroidApp(pkg: String, freeform: Boolean) {
        try {
            val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return
            if (freeform && isFreeformEnabledInSystem()) {
                intent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                        Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                )
                val opts = ActivityOptions.makeBasic()
                val w = (metrics.widthPx * 0.72f).toInt()
                val h = ((metrics.heightPx - metrics.taskbarHeightPx) * 0.72f).toInt()
                val x = (metrics.widthPx - w) / 2
                val y = ((metrics.heightPx - metrics.taskbarHeightPx) - h) / 2
                opts.setLaunchBounds(Rect(x, y, x + w, y + h))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    try {
                        ActivityOptions::class.java
                            .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                            .invoke(opts, 5)
                    } catch (_: Exception) {
                    }
                }
                startActivity(intent, opts.toBundle())
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "앱을 실행할 수 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAndroidSettings(action: String) {
        try {
            startActivity(Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }
    }

    private fun exitToLgHome() {
        try {
            val pm = packageManager
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
            }
            val homes = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            val otherHome = homes.firstOrNull { it.activityInfo.packageName != packageName }
            if (otherHome != null) {
                val launchOther = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    setClassName(otherHome.activityInfo.packageName, otherHome.activityInfo.name)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                startActivity(launchOther)
                finish()
                return
            }
        } catch (_: Exception) {
        }
        openAndroidSettings(Settings.ACTION_HOME_SETTINGS)
    }

    private fun dp(v: Float): Int = V20LayoutMetrics.dp(this, v)

    private inner class DesktopAdapter : BaseAdapter() {
        override fun getCount(): Int = desktopEntries.size
        override fun getItem(position: Int): DesktopEntry = desktopEntries[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val cell = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            }
            cell.removeAllViews()

            val entry = desktopEntries[position]
            val iconSize = metrics.desktopIconPx

            when (entry) {
                is DesktopEntry.Builtin -> {
                    val badgeView = TextView(this@MainActivity).apply {
                        text = entry.badge
                        textSize = 11f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        background = GradientDrawable().apply {
                            setColor(Color.parseColor(entry.colorHex))
                            cornerRadius = dp(4f).toFloat()
                        }
                    }
                    cell.addView(badgeView, LinearLayout.LayoutParams(iconSize, iconSize))
                    cell.addView(makeDesktopLabel(entry.title))
                }
                is DesktopEntry.AndroidApp -> {
                    val iv = ImageView(this@MainActivity).apply {
                        setImageDrawable(entry.app.icon)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    cell.addView(iv, LinearLayout.LayoutParams(iconSize, iconSize))
                    cell.addView(makeDesktopLabel(entry.app.label))
                }
            }
            return cell
        }

        private fun makeDesktopLabel(label: String): TextView {
            return TextView(this@MainActivity).apply {
                text = label
                textSize = 11f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setShadowLayer(4f, 0f, 1f, Color.BLACK)
                setPadding(0, dp(4f), 0, 0)
            }
        }
    }

    private inner class StartListAdapter : BaseAdapter() {
        override fun getCount(): Int = filteredApps.size
        override fun getItem(position: Int): InstalledAppItem = filteredApps[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
            }
            row.removeAllViews()
            val item = filteredApps[position]

            val iv = ImageView(this@MainActivity).apply {
                setImageDrawable(item.icon)
                layoutParams = LinearLayout.LayoutParams(dp(28f), dp(28f)).apply {
                    rightMargin = dp(10f)
                }
            }
            val tv = TextView(this@MainActivity).apply {
                text = item.label
                textSize = 12f
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(iv)
            row.addView(tv)
            return row
        }
    }

    private class Win10StartLogoView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val p = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val gap = w * 0.08f
            val midX = w * 0.45f
            val midY = h * 0.5f

            // Top-left pane
            drawQuad(canvas, 0f, h * 0.14f, midX - gap * 0.5f, h * 0.08f, midX - gap * 0.5f, midY - gap * 0.5f, 0f, midY - gap * 0.5f)
            // Top-right pane
            drawQuad(canvas, midX + gap * 0.5f, h * 0.07f, w, 0f, w, midY - gap * 0.5f, midX + gap * 0.5f, midY - gap * 0.5f)
            // Bottom-left pane
            drawQuad(canvas, 0f, midY + gap * 0.5f, midX - gap * 0.5f, midY + gap * 0.5f, midX - gap * 0.5f, h * 0.92f, 0f, h * 0.86f)
            // Bottom-right pane
            drawQuad(canvas, midX + gap * 0.5f, midY + gap * 0.5f, w, midY + gap * 0.5f, w, h, midX + gap * 0.5f, h * 0.93f)
        }

        private fun drawQuad(
            canvas: Canvas,
            x1: Float, y1: Float,
            x2: Float, y2: Float,
            x3: Float, y3: Float,
            x4: Float, y4: Float
        ) {
            p.reset()
            p.moveTo(x1, y1)
            p.lineTo(x2, y2)
            p.lineTo(x3, y3)
            p.lineTo(x4, y4)
            p.close()
            canvas.drawPath(p, paint)
        }
    }
}
