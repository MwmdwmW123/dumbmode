package app.dumbmode

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import java.time.LocalDate
import java.time.LocalTime

/** Switching between dumb mode and smart mode. */
object Mode {

    fun isSmart(p: Prefs, now: Long = System.currentTimeMillis()): Boolean =
        Rules.isSmart(p.setupDone, p.smartUntil, now)

    fun remainingMs(p: Prefs, now: Long = System.currentTimeMillis()): Long =
        (p.smartUntil - now).coerceAtLeast(0)

    fun unlocksToday(p: Prefs): Int =
        if (p.unlocksDay == LocalDate.now().toString()) p.unlocksCount else 0

    fun minuteOfDay(): Int = LocalTime.now().let { it.hour * 60 + it.minute }

    /** Open smart mode for one session. Call only after every hurdle is passed. */
    fun startSmart(ctx: Context, p: Prefs) {
        val used = unlocksToday(p)
        p.unlocksDay = LocalDate.now().toString()
        p.unlocksCount = used + 1
        p.waitStartedAt = 0L
        p.smartOnBank = false
        p.smartUntil = System.currentTimeMillis() + p.sessionMinutes * 60_000L
        Display.setGrayscale(ctx, false)
        Notifier.show(ctx, p.smartUntil)
        BlockerService.instance?.onModeChanged()
    }

    /**
     * Open smart mode on earned time, skipping every hurdle. The session lasts
     * as long as the bank holds. Returns false if the bank is empty.
     */
    fun startSmartFromBank(ctx: Context, p: Prefs): Boolean {
        val ms = Bank.balanceMs(p)
        if (ms < 1000) return false
        p.bankMs = 0L
        p.smartOnBank = true
        p.waitStartedAt = 0L
        p.smartUntil = System.currentTimeMillis() + ms
        Display.setGrayscale(ctx, false)
        Notifier.show(ctx, p.smartUntil)
        BlockerService.instance?.onModeChanged()
        return true
    }

    /** Go back to dumb mode now. Also ends first-time setup. */
    fun endSmart(ctx: Context, p: Prefs) {
        if (p.smartOnBank) {
            // Unused banked time goes back, as long as it is still the same day.
            val left = (p.smartUntil - System.currentTimeMillis()).coerceAtLeast(0)
            if (left > 0 && p.bankDay == LocalDate.now().toString()) p.bankMs += left
            p.smartOnBank = false
        }
        p.setupDone = true
        p.smartUntil = 0L
        p.settingsPassUntil = 0L
        Notifier.cancel(ctx)
        Display.setGrayscale(ctx, p.grayscale)
        BlockerService.instance?.onModeChanged()
    }
}

/** Black-and-white screen. Needs a permission granted once over USB. */
object Display {

    fun canControl(ctx: Context): Boolean =
        ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") ==
            PackageManager.PERMISSION_GRANTED

    fun setGrayscale(ctx: Context, on: Boolean) {
        if (!canControl(ctx)) return
        try {
            val cr = ctx.contentResolver
            if (on) Settings.Secure.putInt(cr, "accessibility_display_daltonizer", 0)
            Settings.Secure.putInt(cr, "accessibility_display_daltonizer_enabled", if (on) 1 else 0)
        } catch (e: Exception) {
            // Without the permission the screen just stays in colour.
        }
    }
}

/** Checks that the two things dumb mode depends on are switched on. */
object Guard {

    private fun component(ctx: Context) = ComponentName(ctx, BlockerService::class.java)

    fun blockerOn(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(
            ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val mine = component(ctx)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    /** Turn the blocker back on if it was switched off. Only works with the USB-granted permission. */
    fun ensureBlocker(ctx: Context) {
        if (blockerOn(ctx) || !Display.canControl(ctx)) return
        try {
            val cr = ctx.contentResolver
            val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val mine = component(ctx).flattenToString()
            val next = if (current.isNullOrEmpty()) mine else "$current:$mine"
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next)
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        } catch (e: Exception) {
            // The home screen shows a warning and a button instead.
        }
    }

    fun isDefaultHome(ctx: Context): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val res = ctx.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return res?.activityInfo?.packageName == ctx.packageName
    }

    /** The screen that asks "use Dumb Mode as your home app?". */
    fun homeRoleIntent(ctx: Context): Intent {
        val rm = ctx.getSystemService(RoleManager::class.java)
        return if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
            rm.createRequestRoleIntent(RoleManager.ROLE_HOME)
        } else {
            Intent(Settings.ACTION_HOME_SETTINGS)
        }
    }
}
