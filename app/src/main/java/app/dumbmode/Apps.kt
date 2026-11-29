package app.dumbmode

import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

data class AppEntry(val label: String, val pkg: String)

object Apps {

    const val SETTINGS_PKG = "com.android.settings"
    const val ANKI_PKG = "com.ichi2.anki"

    /** Every app on the phone that has an icon, A to Z. Leaves out this app. */
    fun launchable(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .asSequence()
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.pkg != ctx.packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun label(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    fun launch(ctx: Context, pkg: String): Boolean {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return try {
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Apps ticked for you the first time, if they are installed. You can change the list in setup. */
    private val suggested = setOf(
        "com.google.android.gm",                 // Gmail
        "org.thoughtcrime.securesms",            // Signal
        "com.whatsapp",                          // WhatsApp
        "com.spotify.music",                     // Spotify
        "de.danoeh.antennapod",                  // AntennaPod
        "au.com.shiftyjelly.pocketcasts",        // Pocket Casts
        "com.bambuna.podcastaddict",             // Podcast Addict
        "ak.alizandro.smartaudiobookplayer",     // Smart AudioBook Player
        "de.ph1b.audiobook",                     // Voice
        "com.audible.application",               // Audible
        "com.google.android.dialer",             // Phone
        "com.google.android.apps.messaging",     // Messages
        "com.google.android.contacts",           // Contacts
        "com.google.android.GoogleCamera",       // Camera
        "com.google.android.apps.photos",        // Photos
        "com.google.android.deskclock",          // Clock
        "com.google.android.calculator",         // Calculator
        "com.google.android.calendar",           // Calendar
        "com.google.android.apps.maps",          // Maps
        "com.grofsoft.tripview",                 // TripView
    )

    fun suggestedDefaults(installed: List<AppEntry>): Set<String> =
        installed.map { it.pkg }.filter { it in suggested }.toSet()

    /**
     * Parts of the phone that are never blocked: the system itself, phone calls
     * (so emergency calls always work), permission pop-ups, the share sheet,
     * file and photo pickers, Bluetooth pairing, and your keyboards.
     */
    private val systemAlways = setOf(
        "android",
        "com.android.systemui",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.google.android.gms",
        "com.android.phone",
        "com.android.server.telecom",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.android.emergency",
        "com.google.android.apps.safetyhub",
        "com.android.intentresolver",
        "com.google.android.documentsui",
        "com.android.documentsui",
        "com.google.android.providers.media.module",
        "com.android.providers.media.module",
        "com.google.android.photopicker",
        "com.google.android.cellbroadcastreceiver",
        "com.android.cellbroadcastreceiver",
        "com.google.android.bluetooth",
        "com.android.bluetooth",
        "com.android.companiondevicemanager",
        "com.google.android.captiveportallogin",
        "com.android.captiveportallogin",
        "com.android.vpndialogs",
        "com.google.android.as",
        // The Pixel's own launcher draws the recent-apps screen even when it
        // is not the home screen.
        "com.google.android.apps.nexuslauncher",
        "com.android.launcher3",
    )

    /** The phone's own home screens (the Pixel launcher), not this app. The Pixel one comes first. */
    fun normalLaunchers(ctx: Context): List<ComponentName> = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        ctx.packageManager.queryIntentActivities(intent, 0)
            .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
            .filter { it.packageName != ctx.packageName }
            .sortedBy { if (it.packageName == "com.google.android.apps.nexuslauncher") 0 else 1 }
    } catch (e: Exception) {
        emptyList()
    }

    /** On the "never" list from the start, installed or not. */
    val defaultNever = setOf("com.reddit.frontpage")

    private val knownNames = mapOf(
        "com.reddit.frontpage" to "Reddit",
        "com.instagram.android" to "Instagram",
        "com.facebook.katana" to "Facebook",
    )

    /** A name for an app that may not be installed. */
    fun nameOf(ctx: Context, pkg: String): String {
        val label = label(ctx, pkg)
        return if (label == pkg) knownNames[pkg] ?: pkg else label
    }

    /** Every app that can open a web address: the browsers. */
    fun browsers(ctx: Context): Set<String> = try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        ctx.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }
            .filter { it != ctx.packageName }
            .toSet()
    } catch (e: Exception) {
        emptySet()
    }

    /** Is this app blocked in both modes? */
    fun isNever(p: Prefs, browsers: Set<String>, pkg: String): Boolean =
        pkg in p.neverApps || (p.blockAllSites && pkg in browsers)

    /**
     * Blocked in dumb mode even though they have no icon of their own: the
     * phone's Settings, the screens that install or remove apps, and apps
     * that run without being installed.
     */
    val alwaysBlocked = setOf(
        SETTINGS_PKG,
        "com.google.android.settings.intelligence",
        "com.android.settings.intelligence",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.google.android.instantapps.supervisor",
    )

    fun alwaysAllowed(ctx: Context): Set<String> {
        val out = HashSet(systemAlways)
        out.add(ctx.packageName)
        try {
            val imm = ctx.getSystemService(InputMethodManager::class.java)
            imm?.enabledInputMethodList?.forEach { out.add(it.packageName) }
        } catch (e: Exception) {
            // Keyboards are also covered by the fixed list on most phones.
        }
        out.add("com.google.android.inputmethod.latin")
        try {
            ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { out.add(it) }
        } catch (e: Exception) {
            // The fixed list already has the usual phone apps.
        }
        return out
    }
}
