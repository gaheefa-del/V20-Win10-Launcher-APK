package com.v20desk.launcher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StrictMode
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FileExplorerOverlay(
    private val activity: Activity,
    private val metrics: V20Metrics,
    private val onClose: () -> Unit
) : LinearLayout(activity) {

    @Suppress("DEPRECATION")
    private val rootDir: File = Environment.getExternalStorageDirectory()
    private var currentDir: File = rootDir
    private var items: List<File> = emptyList()

    private val pathView: TextView
    private val listView: ListView
    private val permissionBanner: LinearLayout
    private val adapter: FileListAdapter
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    init {
        orientation = VERTICAL
        val frameBg = GradientDrawable().apply {
            setColor(Color.parseColor("#161B24"))
            setStroke(dp(1f), Color.parseColor("#0078D7"))
        }
        background = frameBg

        // Windows 10 Window Title Bar
        val titleBar = LinearLayout(activity).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#10141C"))
            setPadding(dp(12f), 0, 0, 0)
        }
        val titleLabel = TextView(activity).apply {
            text = "내 PC - V20 내부 저장소"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        val upBtn = TextView(activity).apply {
            text = "상위"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            setOnClickListener {
                val parent = currentDir.parentFile
                if (parent != null && currentDir.absolutePath != rootDir.absolutePath) {
                    loadDir(parent)
                }
            }
        }
        val closeBtn = TextView(activity).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#C42B1C"))
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            setOnClickListener { onClose() }
        }
        titleBar.addView(titleLabel)
        titleBar.addView(upBtn)
        titleBar.addView(closeBtn)
        addView(titleBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(40f)))

        // Quick Drive / Folder Shortcuts
        val quickScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.parseColor("#1C222D"))
        }
        val quickRow = LinearLayout(activity).apply {
            orientation = HORIZONTAL
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
        }
        val quickTargets = listOf(
            "내부 저장소" to rootDir,
            "Download" to File(rootDir, "Download"),
            "DCIM" to File(rootDir, "DCIM"),
            "Documents" to File(rootDir, "Documents"),
            "Music" to File(rootDir, "Music")
        )
        quickTargets.forEach { (label, dir) ->
            val btn = TextView(activity).apply {
                text = label
                textSize = 11f
                setTextColor(Color.parseColor("#E2E8F0"))
                setBackgroundColor(Color.parseColor("#283142"))
                setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
                val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(6f)
                }
                layoutParams = lp
                setOnClickListener { loadDir(dir) }
            }
            quickRow.addView(btn)
        }
        quickScroll.addView(quickRow)
        addView(quickScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Path Bar
        pathView = TextView(activity).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            setBackgroundColor(Color.parseColor("#121720"))
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
        }
        addView(pathView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Permission Prompt Banner (if READ_EXTERNAL_STORAGE missing)
        permissionBanner = LinearLayout(activity).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#7C2D12"))
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            visibility = View.GONE
        }
        val permText = TextView(activity).apply {
            text = "저장소 권한을 허용하면 V20 내부 파일을 탐색할 수 있습니다."
            setTextColor(Color.WHITE)
            textSize = 11f
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        val permBtn = Button(activity).apply {
            text = "권한 허용"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#0078D7"))
            setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
            setOnClickListener {
                activity.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 2001)
            }
        }
        permissionBanner.addView(permText)
        permissionBanner.addView(permBtn)
        addView(permissionBanner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // File List
        adapter = FileListAdapter()
        listView = ListView(activity).apply {
            this.adapter = this@FileExplorerOverlay.adapter
            divider = GradientDrawable().apply {
                setColor(Color.parseColor("#222A38"))
                setSize(1, 1)
            }
            dividerHeight = 1
            setOnItemClickListener { _, _, position, _ ->
                val target = items.getOrNull(position) ?: return@setOnItemClickListener
                if (target.isDirectory) {
                    loadDir(target)
                } else {
                    openFileExternal(target)
                }
            }
        }
        addView(listView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        refresh()
    }

    fun refresh() {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager() ||
                activity.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        } else {
            activity.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
        permissionBanner.visibility = if (granted) View.GONE else View.VISIBLE
        loadDir(currentDir)
    }

    private fun loadDir(dir: File) {
        currentDir = if (dir.exists() && dir.isDirectory) dir else rootDir
        pathView.text = currentDir.absolutePath
        val raw = currentDir.listFiles()?.toList().orEmpty()
        items = raw.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase(Locale.getDefault()) }))
        adapter.notifyDataSetChanged()
    }

    private fun openFileExternal(file: File) {
        try {
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
            val ext = MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(file).toString())
                ?.lowercase(Locale.getDefault()) ?: ""
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.fromFile(file), mime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(activity, "이 파일을 열 수 있는 앱이 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun formatSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "${bytes} B"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }

    private fun dp(v: Float): Int = V20LayoutMetrics.dp(activity, v)

    private inner class FileListAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): File = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView as? LinearLayout) ?: LinearLayout(activity).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            }
            row.removeAllViews()
            val file = items[position]

            val badge = TextView(activity).apply {
                text = if (file.isDirectory) "DIR" else "FILE"
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setBackgroundColor(
                    if (file.isDirectory) Color.parseColor("#D97706") else Color.parseColor("#334155")
                )
                setPadding(dp(6f), dp(3f), dp(6f), dp(3f))
                val lp = LayoutParams(dp(42f), LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(10f)
                }
                layoutParams = lp
            }

            val infoCol = LinearLayout(activity).apply {
                orientation = VERTICAL
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            }
            val nameTv = TextView(activity).apply {
                text = file.name
                textSize = if (metrics.isLargeDisplay) 13f else 12f
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val metaTv = TextView(activity).apply {
                val timeStr = dateFmt.format(Date(file.lastModified()))
                text = if (file.isDirectory) {
                    val count = file.list()?.size ?: 0
                    "폴더 · 항목 ${count}개 · $timeStr"
                } else {
                    "${formatSize(file.length())} · $timeStr"
                }
                textSize = 10f
                setTextColor(Color.parseColor("#94A3B8"))
                maxLines = 1
            }
            infoCol.addView(nameTv)
            infoCol.addView(metaTv)

            row.addView(badge)
            row.addView(infoCol)
            return row
        }
    }
}
