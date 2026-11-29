package app.dumbmode

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast

/** The home screen: a clock and a plain list of the apps you allow. */
class HomeActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var banner: LinearLayout
    private lateinit var appList: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var scroll: ScrollView
    private var countdown: TextView? = null
    private var shownState = ""

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh(force = false)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        if (!prefs.seeded) {
            prefs.allowed = Apps.suggestedDefaults(Apps.launchable(this))
            prefs.seeded = true
        }

        val root = FrameLayout(this)
        root.setBackgroundColor(Palette.BG)
        root.fitsSystemWindows = true

        val page = column()
        page.setPadding(dp(28), dp(36), dp(28), dp(12))

        page.add(TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "h:mm"
            textSize = 60f
            setTextColor(Palette.FG)
        })
        page.add(TextClock(this).apply {
            format24Hour = "EEEE d MMMM"
            format12Hour = "EEEE d MMMM"
            textSize = 16f
            setTextColor(Palette.DIM)
        })

        banner = page.add(column(), top = 16)

        scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        appList = column()
        scroll.addView(appList, FrameLayout.LayoutParams(MATCH, WRAP))
        page.add(scroll, top = 20, height = 0, weight = 1f)

        val connections = row()
        connections.add(link("Hotspot") { openSystemPage("hotspot") }, width = WRAP)
        connections.add(link("Bluetooth") { openSystemPage("bluetooth") }, top = 14, width = WRAP)
        connections.add(link("Wi-Fi") { openSystemPage("wifi") }, top = 14, width = WRAP)
        page.add(connections, top = 8)

        footer = page.add(row())

        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
    }

    /**
     * In smart mode this app steps out of the way: the Home button shows the
     * phone's normal home screen. Opening the Dumb Mode icon from that home
     * screen opens setup instead. Returns true if it handed over.
     */
    private fun handOver(): Boolean {
        if (!prefs.setupDone || !Mode.isSmart(prefs)) return false

        val fromIcon = intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true &&
            intent?.hasCategory(Intent.CATEGORY_HOME) != true
        if (fromIcon) {
            startActivity(Intent(this, SettingsActivity::class.java))
            finish()
            return true
        }

        val launcher = Apps.normalLaunchers(this).firstOrNull() ?: return false
        return try {
            startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .setComponent(launcher)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            finish()
            true
        } catch (e: Exception) {
            false
        }
    }

    override fun onResume() {
        super.onResume()
        if (handOver()) return
        Guard.ensureBlocker(this)
        Scout.schedule(this)
        refresh(force = true)
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 1000)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) setIntent(intent)
        scroll.scrollTo(0, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // The home screen is the bottom of the stack. Back does nothing here.
    }

    private fun refresh(force: Boolean) {
        val smart = Mode.isSmart(prefs)
        val blockerOn = Guard.blockerOn(this)
        val isHome = Guard.isDefaultHome(this)
        val state = "$smart|${prefs.setupDone}|$blockerOn|$isHome"
        if (force || state != shownState) {
            shownState = state
            buildBanner(smart, blockerOn, isHome)
            buildAppList()
            buildFooter(smart)
        }
        countdown?.text = "Smart mode · ${Rules.clock(Mode.remainingMs(prefs))} left"
    }

    private fun buildBanner(smart: Boolean, blockerOn: Boolean, isHome: Boolean) {
        banner.removeAllViews()
        countdown = null

        if (!prefs.setupDone) {
            banner.add(text("Setup. Nothing is blocked yet.", 15f, Palette.ACCENT))
            banner.add(pill("Open setup", Palette.ACCENT) {
                startActivity(Intent(this, SettingsActivity::class.java))
            }, top = 10)
        } else if (smart) {
            countdown = banner.add(text("", 15f, Palette.ACCENT))
            banner.add(pill("Back to dumb mode", Palette.ACCENT) {
                Mode.endSmart(this, prefs)
                refresh(force = true)
            }, top = 10)
        }

        if (!blockerOn) {
            banner.add(text("The blocker is off, so no app is being blocked.", 15f, Palette.WARN), top = 14)
            banner.add(pill("Turn the blocker on", Palette.WARN) {
                open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }, top = 10)
        }
        if (!isHome) {
            banner.add(text("Dumb Mode is not your home screen yet.", 15f, Palette.WARN), top = 14)
            banner.add(pill("Make it my home screen", Palette.WARN) {
                try {
                    startActivityForResult(Guard.homeRoleIntent(this), 1)
                } catch (e: Exception) {
                    open(Intent(Settings.ACTION_HOME_SETTINGS))
                }
            }, top = 10)
        }
    }

    private fun buildAppList() {
        appList.removeAllViews()
        val allowed = prefs.allowed
        val browsers = Apps.browsers(this)
        val apps = Apps.launchable(this).filter { it.pkg in allowed && !Apps.isNever(prefs, browsers, it.pkg) }
        if (apps.isEmpty()) {
            appList.add(text("No apps chosen yet. Pick them in setup.", 16f, Palette.DIM))
            return
        }
        for (app in apps) {
            val item = text(app.label, 24f)
            item.setPadding(0, dp(11), 0, dp(11))
            item.isClickable = true
            item.isFocusable = true
            item.setOnClickListener {
                if (!Apps.launch(this, app.pkg)) toast("Could not open ${app.label}")
            }
            appList.add(item)
        }
    }

    private fun buildFooter(smart: Boolean) {
        footer.removeAllViews()
        footer.gravity = Gravity.CENTER_VERTICAL
        if (smart) {
            footer.add(link("All apps") {
                startActivity(Intent(this, AppListActivity::class.java))
            }, width = WRAP)
            footer.add(link("Setup") {
                startActivity(Intent(this, SettingsActivity::class.java))
            }, top = 14, width = WRAP)
        } else {
            footer.add(link("Unlock smart mode") {
                startActivity(Intent(this, UnlockActivity::class.java))
            }, width = WRAP)
            val bank = Bank.balanceMs(prefs)
            val learnLabel = if (bank >= 1000) "Learn · ${Rules.clock(bank)} earned" else "Learn"
            footer.add(link(learnLabel, color = Palette.ACCENT) {
                startActivity(Intent(this, LearnActivity::class.java))
            }, top = 14, width = WRAP)
        }
        footer.add(link("PhD scouting") {
            startActivity(Intent(this, ScoutActivity::class.java))
        }, top = 14, width = WRAP)
    }

    /**
     * Opens one page of the phone's Settings app and lets Settings through for
     * three minutes, so hotspot, Bluetooth and Wi-Fi still work in dumb mode.
     */
    private fun openSystemPage(which: String) {
        prefs.settingsPassUntil = System.currentTimeMillis() + SETTINGS_PASS_MS
        val candidates = when (which) {
            "hotspot" -> listOf(
                Intent().setClassName(Apps.SETTINGS_PKG, "com.android.settings.TetherSettings"),
                Intent(Settings.ACTION_WIRELESS_SETTINGS),
            )
            "bluetooth" -> listOf(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            else -> listOf(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        for (intent in candidates) {
            if (open(intent)) return
        }
        toast("Could not open that page")
    }

    private fun open(intent: Intent): Boolean = try {
        // CLEAR_TASK so Settings always starts on the page asked for, not
        // wherever it was left last time.
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        true
    } catch (e: Exception) {
        false
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        const val SETTINGS_PASS_MS = 3 * 60_000L
    }
}
