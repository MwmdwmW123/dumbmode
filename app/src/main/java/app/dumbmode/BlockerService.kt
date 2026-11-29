package app.dumbmode

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * The blocker. Android tells it whenever a new window comes to the front. In
 * dumb mode, if that window belongs to an app that is not allowed, it presses
 * Home. It never reads what is inside a window.
 */
class BlockerService : AccessibilityService() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private var always: Set<String> = emptySet()
    private var launchablePkgs: Set<String> = emptySet()
    private var homePkgs: Set<String> = emptySet()
    private var browserPkgs: Set<String> = emptySet()
    private var lastSiteCheckAt = 0L
    private var lastAnkiCheckAt = 0L
    private var alwaysLoadedAt = 0L

    /** The last real app seen in front (not the system, keyboard or this app). */
    private var lastAppPkg: String? = null
    private var wasSmart = false
    private var lastToastAt = 0L

    private val expiryCheck = Runnable { syncMode() }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            syncMode()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        instance = this
        wasSmart = Mode.isSmart(prefs)
        if (wasSmart && prefs.setupDone) Notifier.show(this, prefs.smartUntil)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(screenReceiver, filter)
        scheduleExpiry()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        val always = alwaysAllowed() // also refreshes the browser list

        if (pkg == Apps.ANKI_PKG && prefs.setupDone) checkAnki()

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            // The page inside a browser changed. Nothing else is looked at.
            if (pkg in browserPkgs && prefs.setupDone) checkSite(pkg)
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val cls = event.className?.toString() ?: ""

        syncMode()

        // The "never" list applies in both modes, once setup is finished.
        if (prefs.setupDone && pkg !in always && Apps.isNever(prefs, browserPkgs, pkg)) {
            Log.i(TAG, "BLOCKED (never) $pkg $cls")
            block(pkg, "is blocked")
            return
        }

        if (Mode.isSmart(prefs)) {
            if (pkg !in always || pkg in homePkgs) lastAppPkg = pkg
            if (pkg in browserPkgs && prefs.setupDone) checkSite(pkg)
            return
        }
        if (isAllowed(pkg, cls)) {
            Log.d(TAG, "allowed $pkg $cls")
            if (pkg !in always || pkg in homePkgs) lastAppPkg = pkg
            if (pkg in browserPkgs) checkSite(pkg)
            return
        }
        Log.i(TAG, "BLOCKED $pkg $cls")
        block(pkg, "is blocked in dumb mode")
    }

    /**
     * Looks for AnkiDroid's "Studied N cards in M minutes today" line (shown on
     * its deck list) and turns new reviews into earned time. Nothing else in
     * AnkiDroid is read.
     */
    private fun checkAnki() {
        val now = System.currentTimeMillis()
        if (now - lastAnkiCheckAt < 1000) return
        lastAnkiCheckAt = now
        try {
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != Apps.ANKI_PKG) return
            val studied = findStudied(root, 0) ?: return
            Log.d(TAG, "Anki studied today: $studied")
            val blocksBefore = prefs.ankiBlocks
            val earned = Bank.ankiSeen(prefs, studied)
            if (earned > 0) {
                toast("+$earned minutes of smart time from Anki")
            } else if (prefs.ankiBlocks > blocksBefore) {
                toast("Anki reward reached, but today's ${prefs.dailyCapMin}-minute cap is already full")
            }
        } catch (e: Exception) {
            // AnkiDroid's screen could not be read this time.
        }
    }

    private fun findStudied(node: AccessibilityNodeInfo?, depth: Int): Int? {
        if (node == null || depth > 40) return null
        node.text?.toString()?.let { t -> Rules.studiedToday(t)?.let { return it } }
        node.contentDescription?.toString()?.let { t -> Rules.studiedToday(t)?.let { return it } }
        for (i in 0 until node.childCount) {
            findStudied(node.getChild(i), depth + 1)?.let { return it }
        }
        return null
    }

    /**
     * Reads the browser's address bar and goes back if it shows a blocked
     * website. Only the address bar is read, never the page.
     */
    private fun checkSite(pkg: String) {
        val sites = prefs.blockedSites
        if (sites.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastSiteCheckAt < 400) return
        lastSiteCheckAt = now
        try {
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != pkg) return
            for (id in ADDRESS_BAR_IDS) {
                val nodes = root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                val address = nodes.firstOrNull()?.text?.toString() ?: continue
                if (Rules.siteBlocked(address, sites)) {
                    Log.i(TAG, "BLOCKED site ${Rules.hostOf(address)} in $pkg")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    showBlockedToast("${Rules.hostOf(address)} is blocked")
                }
                return
            }
        } catch (e: Exception) {
            // A browser that cannot be read is simply not checked.
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        handler.removeCallbacks(expiryCheck)
        try {
            unregisterReceiver(screenReceiver)
        } catch (e: Exception) {
            // It was never registered.
        }
        super.onDestroy()
    }

    /** Called by the app whenever it switches mode. */
    fun onModeChanged() {
        syncMode()
        scheduleExpiry()
    }

    /** Notices the moment smart mode runs out and sends you home if needed. */
    private fun syncMode() {
        val smart = Mode.isSmart(prefs)
        if (smart == wasSmart) return
        wasSmart = smart
        if (smart) {
            scheduleExpiry()
            return
        }
        // Smart mode has just ended.
        Display.setGrayscale(this, prefs.grayscale)
        // Go home if you are on the normal home screen (so the dumb one takes
        // over) or in an app that dumb mode does not allow. An allowed app
        // such as Spotify is left alone.
        val front = lastAppPkg
        alwaysAllowed()
        if (front == null || front in homePkgs || !isAllowed(front, "")) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            toast("Smart mode has ended")
        }
    }

    private fun scheduleExpiry() {
        handler.removeCallbacks(expiryCheck)
        if (!prefs.setupDone) return
        val left = Mode.remainingMs(prefs)
        if (left > 0) handler.postDelayed(expiryCheck, left + 500)
    }

    private fun alwaysAllowed(): Set<String> {
        val now = System.currentTimeMillis()
        if (always.isEmpty() || now - alwaysLoadedAt > 60_000) {
            always = Apps.alwaysAllowed(this)
            launchablePkgs = Apps.launchable(this).map { it.pkg }.toSet()
            homePkgs = Apps.normalLaunchers(this).map { it.packageName }.toSet()
            browserPkgs = Apps.browsers(this) - always
            alwaysLoadedAt = now
        }
        return always
    }

    private fun isAllowed(pkg: String, cls: String): Boolean {
        if (pkg in alwaysAllowed()) return true
        if (pkg in prefs.allowed) return true
        // AnkiDroid is a learning app, so it always opens in dumb mode.
        if (pkg == Apps.ANKI_PKG) return true
        if (pkg == Apps.SETTINGS_PKG) {
            // Bluetooth pairing pop-ups live inside the Settings app.
            if (cls.contains("Bluetooth", ignoreCase = true)) return true
            if (System.currentTimeMillis() < prefs.settingsPassUntil) return true
        }
        if (pkg in Apps.alwaysBlocked) return false
        // Only block things you could actually open and use: apps with an
        // icon. Hidden Android components (keyboard helpers, autofill, text
        // suggestions and so on) are let through, or typing breaks.
        return pkg !in launchablePkgs
    }

    private fun block(pkg: String, why: String) {
        performGlobalAction(GLOBAL_ACTION_HOME)
        showBlockedToast("${Apps.nameOf(this, pkg)} $why")
    }

    private fun showBlockedToast(s: String) {
        val now = System.currentTimeMillis()
        if (now - lastToastAt > 2000) {
            lastToastAt = now
            toast(s)
        }
    }

    private fun toast(s: String) {
        try {
            Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            // A missing toast must never stop the block itself.
        }
    }

    companion object {
        private const val TAG = "DumbMode"

        /** What the address bar is called inside Chrome, Brave, Edge, Firefox, Samsung Internet and DuckDuckGo. */
        private val ADDRESS_BAR_IDS = listOf(
            "url_bar",
            "mozac_browser_toolbar_url_view",
            "location_bar_edit_text",
            "omnibarTextInput",
        )

        @Volatile
        var instance: BlockerService? = null
    }
}
