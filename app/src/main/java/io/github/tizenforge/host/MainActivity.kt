package io.github.tizenforge.host

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private val CONSOLE_BG = Color.parseColor("#111827")
private val CONSOLE_FG = Color.parseColor("#E5E7EB")
private val STATUS_RUNNING = Color.parseColor("#1D4ED8")
private val STATUS_OK = Color.parseColor("#047857")
private val STATUS_ERROR = Color.parseColor("#B91C1C")
private val STATUS_RESTART = Color.parseColor("#B45309")

/**
 * Single-screen PoC host: runs the static TizenForge CLI from nativeLibraryDir.
 * No root is needed on the phone; TV scope is the no-root path (SDB on TCP 26101).
 */
class MainActivity : Activity() {

    private lateinit var hostInput: EditText
    private lateinit var console: TextView
    private lateinit var consoleScroll: ScrollView
    private lateinit var status: TextView
    private lateinit var buttons: List<Button>
    private lateinit var binary: File

    private val running = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var activeProcess: Process? = null

    private var lastArgs: List<String>? = null
    private var lastHost: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        goEdgeToEdge()
        binary = File(applicationInfo.nativeLibraryDir, "libtizenforge.so")
        buildUi()
        askLocalNetworkPermissionIfNeeded()

        hostInput.setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_HOST, ""))
        status.text = "Idle"
        status.setTextColor(Color.DKGRAY)

        appendOutput("TizenForge Android host (PoC)\n")
        appendOutput("Binary: ${binary.absolutePath}\n\n")
        if (!binary.isFile) {
            appendOutput("! libtizenforge.so is missing. Put the aarch64 static release binary into app/src/main/jniLibs/arm64-v8a/libtizenforge.so and rebuild.\n")
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        hostInput = EditText(this).apply {
            setHint("TV IP address")
            setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
            setSingleLine(true)
            setTextSize(16f)
            setTextColor(Color.BLACK)
            setHintTextColor(Color.GRAY)
        }

        val checkButton = Button(this).apply {
            text = "Check TV"
            setOnClickListener { startCheck() }
        }
        val installButton = Button(this).apply {
            text = "Install APK"
            setOnClickListener { pickApk() }
        }
        val setupButton = Button(this).apply {
            text = "Set up (no root)"
            setOnClickListener { startSetup() }
        }
        buttons = listOf(checkButton, installButton, setupButton)

        status = TextView(this).apply {
            setTextSize(14f)
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.DKGRAY)
        }

        console = TextView(this).apply {
            setTypeface(Typeface.MONOSPACE)
            setTextSize(12f)
            setTextColor(CONSOLE_FG)
            setBackgroundColor(CONSOLE_BG)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextIsSelectable(true)
        }

        consoleScroll = ScrollView(this).apply {
            setFillViewport(true)
            addView(
                console,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        fun rowParams(top: Int) = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(top) }

        root.addView(hostInput, rowParams(0))
        root.addView(checkButton, rowParams(12))
        root.addView(installButton, rowParams(4))
        root.addView(setupButton, rowParams(4))
        root.addView(status, rowParams(8))
        root.addView(
            consoleScroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        root.setOnApplyWindowInsetsListener { view, insets ->
            val values = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                intArrayOf(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                legacyInsets(insets)
            }
            view.setPadding(
                dp(16) + values[0],
                dp(16) + values[1],
                dp(16) + values[2],
                dp(16) + values[3]
            )
            insets
        }

        setContentView(root)
    }

    private fun goEdgeToEdge() {
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        } else {
            edgeToEdgeLegacy()
        }
    }

    @Suppress("DEPRECATION")
    private fun edgeToEdgeLegacy() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    @Suppress("DEPRECATION")
    private fun legacyInsets(insets: WindowInsets): IntArray = intArrayOf(
        insets.systemWindowInsetLeft,
        insets.systemWindowInsetTop,
        insets.systemWindowInsetRight,
        insets.systemWindowInsetBottom
    )

    private fun askLocalNetworkPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 37 &&
            checkSelfPermission(LOCAL_NETWORK_PERMISSION) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(LOCAL_NETWORK_PERMISSION), REQUEST_LOCAL_NETWORK)
        }
    }

    private fun appendOutput(text: String) {
        console.append(text)
        if (console.text.length > MAX_OUTPUT_CHARS) {
            console.text = console.text.takeLast(MAX_OUTPUT_CHARS)
        }
        consoleScroll.post { consoleScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun appendFromWorker(text: String) {
        runOnUiThread { appendOutput(text) }
    }

    private fun setBusy(busy: Boolean) {
        buttons.forEach { it.setEnabled(!busy) }
        hostInput.setEnabled(!busy)
    }

    private fun requireHost(): String? {
        val host = hostInput.text.toString().trim()
        if (host.isEmpty() || host.any { it.isWhitespace() }) {
            hostInput.setError("Enter the TV IP address")
            hostInput.requestFocus()
            return null
        }
        return host
    }

    private fun rememberHost(host: String) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_HOST, host).apply()
    }

    private fun startCheck() {
        val host = requireHost() ?: return
        rememberHost(host)
        runArgs(listOf("check", host), host)
    }

    private fun startSetup() {
        val host = requireHost() ?: return
        rememberHost(host)
        runArgs(
            listOf("setup", "--no-root", "--yes", "--on-failure", "stop", host),
            host
        )
    }

    private fun pickApk() {
        val host = requireHost() ?: return
        if (!binary.isFile) {
            missingBinary()
            return
        }
        rememberHost(host)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            setType("*/*")
        }
        startActivityForResult(intent, REQUEST_APK)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_APK || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        val host = requireHost() ?: return
        rememberHost(host)
        installPickedApk(uri, host)
    }

    private fun installPickedApk(uri: Uri, host: String) {
        val apk = File(cacheDir, APK_NAME)
        launch(listOf("install", apk.absolutePath), host) {
            appendFromWorker("\nCopying selected file to ${apk.absolutePath}...\n")
            val source = contentResolver.openInputStream(uri)
                ?: error("Cannot open the selected file")
            source.use { input ->
                apk.outputStream().use { output -> input.copyTo(output) }
            }
            appendFromWorker("Copied ${apk.length()} bytes.\n\n")
        }
    }

    private fun runArgs(args: List<String>, host: String) {
        launch(args, host) { }
    }

    private fun launch(args: List<String>, host: String, prepare: () -> Unit) {
        if (!binary.isFile) {
            missingBinary()
            return
        }
        if (!running.compareAndSet(false, true)) return

        lastArgs = args
        lastHost = host
        setBusy(true)
        status.text = "Running: ${args[0]}"
        status.setTextColor(STATUS_RUNNING)
        console.text = ""
        appendOutput("$ ${args.joinToString(" ")}\n")

        executor.execute {
            var exit: Int? = null
            var failure: String? = null
            var process: Process? = null
            try {
                prepare()
                val started = startProcess(args, host)
                process = started
                activeProcess = started
                streamOutput(started)
                exit = started.waitFor()
            } catch (e: Exception) {
                process?.destroy()
                failure = e.message ?: e.javaClass.simpleName
            } finally {
                activeProcess = null
            }
            finishRun(exit, failure)
        }
    }

    private fun startProcess(args: List<String>, host: String): Process {
        val home = filesDir
        val config = File(home, "config").apply { mkdirs() }
        val state = File(home, "state").apply { mkdirs() }
        val cache = File(home, "cache").apply { mkdirs() }
        val tmp = File(cache, "tmp").apply { mkdirs() }

        val builder = ProcessBuilder(listOf(binary.absolutePath) + args)
        builder.directory(home)
        builder.redirectErrorStream(true)
        val env = builder.environment()
        // tizenforge resolves config via XDG_CONFIG_HOME, cache via XDG_CACHE_HOME,
        // setup state via XDG_STATE_HOME, ~/.ssh via HOME, and the TV address via TV_HOST.
        env["HOME"] = home.absolutePath
        env["XDG_CONFIG_HOME"] = config.absolutePath
        env["XDG_STATE_HOME"] = state.absolutePath
        env["XDG_CACHE_HOME"] = cache.absolutePath
        env["TMPDIR"] = tmp.absolutePath
        env["TV_HOST"] = host
        return builder.start()
    }

    private fun streamOutput(process: Process) {
        InputStreamReader(process.inputStream, Charsets.UTF_8).use { reader ->
            val buffer = CharArray(4096)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                if (count > 0) {
                    val chunk = String(buffer, 0, count)
                    runOnUiThread { appendOutput(chunk) }
                }
            }
        }
    }

    private fun finishRun(exit: Int?, failure: String?) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            running.set(false)
            setBusy(false)
            if (failure != null) {
                appendOutput("\n[host error] $failure\n")
                status.text = "Host error"
                status.setTextColor(STATUS_ERROR)
            } else {
                val code = exit ?: -1
                appendOutput("\n[exit code $code]\n")
                when (code) {
                    0 -> {
                        status.text = "Exit code 0 - done"
                        status.setTextColor(STATUS_OK)
                    }
                    3 -> {
                        status.text = "Exit code 3 - TV restart needed"
                        status.setTextColor(STATUS_RESTART)
                        showRestartDialog()
                    }
                    else -> {
                        status.text = "Exit code $code"
                        status.setTextColor(STATUS_ERROR)
                    }
                }
            }
        }
    }

    private fun showRestartDialog() {
        AlertDialog.Builder(this)
            .setTitle("Restart the TV")
            .setMessage(
                "TizenForge needs the TV to restart before it can continue. " +
                    "Hold the remote's power button until the logo appears; standby is not a restart.\n\n" +
                    "When the TV is back, tap Re-run."
            )
            .setPositiveButton("Re-run") { _, _ ->
                val args = lastArgs
                val host = lastHost
                if (args != null && host != null) runArgs(args, host)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun missingBinary() {
        appendOutput("\n! Missing ${binary.absolutePath}. Put tizenforge-aarch64-linux at app/src/main/jniLibs/arm64-v8a/libtizenforge.so and rebuild.\n")
        status.text = "Binary missing"
        status.setTextColor(STATUS_ERROR)
        Toast.makeText(this, "libtizenforge.so is missing", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        activeProcess?.destroy()
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val PREFS = "host"
        private const val KEY_HOST = "tv_host"
        private const val REQUEST_APK = 1001
        private const val REQUEST_LOCAL_NETWORK = 1002
        private const val APK_NAME = "install.apk"
        private const val MAX_OUTPUT_CHARS = 200_000
        private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    }
}
