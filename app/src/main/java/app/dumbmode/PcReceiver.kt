package app.dumbmode

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The only way to change modes from outside the phone, and the only way to
 * change what is blocked. Only adb on a USB-connected PC can send these: the
 * receiver needs the DUMP permission, which apps on the phone cannot get.
 * Use pc.ps1 in the project folder rather than typing these by hand.
 *
 *   SMART / DUMB                     switch mode
 *   ALLOW / DISALLOW   --es pkg X    app list for dumb mode
 *   NEVER / UNNEVER    --es pkg X    apps blocked in both modes
 *   BLOCK_SITE / UNBLOCK_SITE --es site X
 *   BROWSERS           --ez on true|false   block every browser in both modes
 */
class PcReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val p = Prefs(context)
        val pkg = intent?.getStringExtra("pkg")?.trim().orEmpty()
        val site = Rules.hostOf(intent?.getStringExtra("site").orEmpty())
        val result = when (intent?.action?.removePrefix("app.dumbmode.")) {
            "SMART" -> { Mode.startSmart(context, p); "smart mode" }
            "DUMB" -> { Mode.endSmart(context, p); "dumb mode" }
            "ALLOW" -> if (pkg.isEmpty()) null else { p.allowed = p.allowed + pkg; "allowed $pkg" }
            "DISALLOW" -> if (pkg.isEmpty()) null else { p.allowed = p.allowed - pkg; "disallowed $pkg" }
            "NEVER" -> if (pkg.isEmpty()) null else { p.neverApps = p.neverApps + pkg; "never $pkg" }
            "UNNEVER" -> if (pkg.isEmpty()) null else { p.neverApps = p.neverApps - pkg; "un-never $pkg" }
            "BLOCK_SITE" -> if (!site.contains('.')) null else { p.blockedSites = p.blockedSites + site; "blocked $site" }
            "UNBLOCK_SITE" -> if (site.isEmpty()) null else { p.blockedSites = p.blockedSites - site; "unblocked $site" }
            "GITHUB_TOKEN" -> {
                // Sent from the PC (pc.ps1 github-token) so the token never has to be typed on the phone.
                val token = intent?.getStringExtra("token")?.trim().orEmpty()
                if (token.isEmpty()) null else {
                    p.githubToken = token
                    Scout.schedule(context)
                    "github token saved (ending ${token.takeLast(4)})"
                }
            }
            "TEST_GEMINI" -> {
                // Runs on the phone with the phone's saved key; only Google's reply is logged, never the key.
                val pending = goAsync()
                Thread {
                    val log = { s: String -> android.util.Log.i("DumbModeGemini", s) }
                    try {
                        val names = Gemini.models(p)
                        log("models ok: ${names.size} models; '${p.geminiModel}' available=${p.geminiModel in names}")
                        log("flash models: " + names.filter { "flash" in it }.joinToString(", "))
                    } catch (e: Exception) {
                        log("models FAILED: ${e.message?.take(400)}")
                    }
                    try {
                        val r = Gemini.json(p, "Reply only with this JSON: {\"ok\":true}")
                        log("generate ok: $r")
                    } catch (e: Exception) {
                        log("generate FAILED: ${e.javaClass.simpleName}: ${e.message?.take(400)}")
                    }
                    pending.finish()
                }.start()
                return // a reply can't be set once the work has moved to the background
            }
            "BROWSERS" -> {
                val on = intent!!.getBooleanExtra("on", p.blockAllSites)
                p.blockAllSites = on
                "browsers " + if (on) "blocked" else "allowed in smart mode"
            }
            else -> null
        }
        resultData = result ?: "nothing changed (missing or wrong value)"
        resultCode = if (result != null) 1 else 0
    }
}
