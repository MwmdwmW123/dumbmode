package app.dumbmode

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast

/** Setup. Only opens in smart mode, so it cannot be used to weaken dumb mode on impulse. */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())
    private val watch = object : Runnable {
        override fun run() {
            if (!Mode.isSmart(prefs)) {
                finish()
                return
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
    }

    override fun onResume() {
        super.onResume()
        if (!Mode.isSmart(prefs)) {
            finish()
            return
        }
        render()
        handler.removeCallbacks(watch)
        handler.postDelayed(watch, 1000)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(watch)
    }

    private fun render() {
        val page = column()
        page.add(text("Setup", 26f, bold = true))

        addStatus(page)
        addApps(page)
        addNever(page)
        addLearning(page)
        addHurdles(page)
        addSession(page)
        addLook(page)

        page.addDivider(28)
        val lockLabel = if (prefs.setupDone) "Back to dumb mode now" else "Lock into dumb mode"
        page.add(pill(lockLabel, Palette.ACCENT) { confirmLock() }, top = 20)

        setScreen(page)
    }

    // ---- Sections --------------------------------------------------------

    private fun addStatus(page: LinearLayout) {
        page.addDivider()
        page.add(heading("Phone setup"), top = 18)

        if (Guard.isDefaultHome(this)) {
            page.add(text("Home screen: Dumb Mode", 16f, Palette.ACCENT), top = 8)
        } else {
            page.add(text("Home screen: not Dumb Mode yet", 16f, Palette.WARN), top = 8)
            page.add(pill("Make it my home screen") {
                try {
                    startActivityForResult(Guard.homeRoleIntent(this), 1)
                } catch (e: Exception) {
                    openSettings(Settings.ACTION_HOME_SETTINGS)
                }
            }, top = 10)
        }

        if (Guard.blockerOn(this)) {
            page.add(text("Blocker: on", 16f, Palette.ACCENT), top = 12)
        } else {
            page.add(text("Blocker: off. Nothing is blocked without it.", 16f, Palette.WARN), top = 12)
            page.add(
                text("In the list that opens, tap \"Dumb Mode blocker\" and switch it on.", 14f, Palette.DIM),
                top = 4,
            )
            page.add(pill("Turn the blocker on") { openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }, top = 10)
        }
    }

    private fun addApps(page: LinearLayout) {
        page.addDivider()
        page.add(heading("Apps in dumb mode"), top = 18)
        val installed = Apps.launchable(this)
        val allowed = prefs.allowed
        val names = installed.filter { it.pkg in allowed }.map { it.label }
        val summary = if (names.isEmpty()) "None chosen." else names.joinToString(", ")
        page.add(text(summary, 15f, Palette.DIM), top = 8)
        page.add(
            text("Phone calls, the keyboard and system pop-ups always work. This list can only be changed from your computer.", 14f, Palette.DIM),
            top = 10,
        )
    }

    private fun addNever(page: LinearLayout) {
        page.addDivider()
        page.add(heading("Never, even in smart mode"), top = 18)

        val never = prefs.neverApps.map { Apps.nameOf(this, it) }.sortedBy { it.lowercase() }
        page.add(text("Apps: " + if (never.isEmpty()) "none" else never.joinToString(", "), 15f, Palette.DIM), top = 8)
        page.add(
            text("Web browsers: " + if (prefs.blockAllSites) "all blocked" else "allowed in smart mode", 15f, Palette.DIM),
            top = 8,
        )
        if (prefs.blockAllSites) {
            val names = Apps.browsers(this).map { Apps.nameOf(this, it) }.sortedBy { it.lowercase() }
            val list = if (names.isEmpty()) "No browsers found." else "Blocked: " + names.joinToString(", ") + "."
            page.add(text(list, 14f, Palette.DIM), top = 2)
        } else {
            val sites = prefs.blockedSites.sorted()
            page.add(
                text("Blocked websites: " + if (sites.isEmpty()) "none" else sites.joinToString(", "), 14f, Palette.DIM),
                top = 2,
            )
        }
        page.add(text("These can only be changed from your computer.", 14f, Palette.DIM), top = 8)
    }

    private fun addLearning(page: LinearLayout) {
        page.addDivider()
        page.add(heading("Learning"), top = 18)

        page.add(stepperRow("Daily cap on earned time", prefs.dailyCapMin, 15, 240, 15, { Rules.span(it) }) {
            prefs.dailyCapMin = it
            render()
        }, top = 6)

        page.add(text("Article topics: ${prefs.topics}", 15f, Palette.DIM), top = 10)
        page.add(link("Change topics", color = Palette.FG) {
            editText("Article topics", "Separate topics with commas, for example: genetics, ecology", prefs.topics, false) {
                prefs.topics = it.ifBlank { DEFAULT_TOPICS }
                render()
            }
        })
        page.add(switchRow("Only research journals in these fields", prefs.journalsOnly) {
            prefs.journalsOnly = it
            render()
        }, top = 4)
        page.add(
            text("Keeps out clinical and medical papers. Switch off to search every open-access journal.", 13f, Palette.DIM),
        )
        page.add(switchRow("Maths and physics news (Quanta Magazine)", prefs.newsEnabled) {
            prefs.newsEnabled = it
            render()
        }, top = 4)
        page.add(switchRow("Nature news", prefs.natureNewsEnabled) {
            prefs.natureNewsEnabled = it
            render()
        }, top = 4)

        val key = prefs.geminiKey
        val keyLine = if (key.isBlank()) "Gemini key: not set" else "Gemini key: set, ending ${key.takeLast(4)}"
        page.add(text(keyLine, 15f, if (key.isBlank()) Palette.WARN else Palette.DIM), top = 10)
        page.add(
            text("Free from Google AI Studio (aistudio.google.com). It stays on this phone and is only sent to Google's Gemini API.", 13f, Palette.DIM),
            top = 2,
        )
        page.add(link(if (key.isBlank()) "Add the key" else "Change the key", color = Palette.FG) {
            editText("Gemini key", "Paste or type your key", "", true) {
                prefs.geminiKey = it
                render()
            }
        })

        page.add(text("Gemini model: ${prefs.geminiModel}", 15f, Palette.DIM), top = 6)
        page.add(link("Change the model", color = Palette.FG) {
            editText("Gemini model", "For example ${Gemini.DEFAULT_MODEL}", prefs.geminiModel, false) {
                prefs.geminiModel = it.ifBlank { Gemini.DEFAULT_MODEL }
                render()
            }
        })

        if (key.isNotBlank()) {
            page.add(pill("Test the key") { testKey() }, top = 10)
        }

        page.addDivider()
        page.add(heading("PhD scouting"), top = 18)
        val gh = prefs.githubToken
        page.add(
            text(if (gh.isBlank()) "GitHub token: not set" else "GitHub token: set, ending ${gh.takeLast(4)}", 15f, if (gh.isBlank()) Palette.WARN else Palette.DIM),
            top = 10,
        )
        page.add(
            text("A fine-grained token with read-only Contents access to ${Scout.REPO}. It stays on this phone and is only sent to GitHub.", 13f, Palette.DIM),
            top = 2,
        )
        page.add(link(if (gh.isBlank()) "Add the token" else "Change the token", color = Palette.FG) {
            editText("GitHub token", "github_pat_…", "", true) {
                prefs.githubToken = it
                Scout.schedule(this)
                render()
            }
        })
    }

    private fun testKey() {
        toast("Checking with Google…")
        Net.bg({ Gemini.models(prefs) }) { r ->
            val msg = r.fold(
                onSuccess = { names ->
                    val model = prefs.geminiModel
                    if (model in names) "The key works and $model is available."
                    else {
                        val flash = names.filter { it.contains("flash") && !it.contains("image") }.take(5)
                        "The key works, but $model isn't in its list. Models with 'flash' in the name: " +
                            (if (flash.isEmpty()) "none" else flash.joinToString(", ")) + "."
                    }
                },
                onFailure = { Net.friendly(it) },
            )
            AlertDialog.Builder(this).setTitle("Gemini key").setMessage(msg).setPositiveButton("OK", null).show()
        }
    }

    private fun editText(title: String, hint: String, current: String, secret: Boolean, onSave: (String) -> Unit) {
        val input = EditText(this)
        input.setText(current)
        input.hint = hint
        input.setSingleLine(!title.contains("topics"))
        if (secret) {
            input.inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        input.setPadding(dp(24), dp(16), dp(24), dp(16))
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("Save") { _, _ -> onSave(input.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addHurdles(page: LinearLayout) {
        page.addDivider()
        page.add(heading("Hurdles to open smart mode"), top = 18)
        page.add(text("Switch on any mix. All of the ones that are on must be passed.", 14f, Palette.DIM), top = 6)

        // Wait
        page.add(switchRow("Wait", prefs.waitEnabled) { prefs.waitEnabled = it; render() }, top = 10)
        if (prefs.waitEnabled) {
            page.add(stepperRow("How long", prefs.waitMinutes, 1, 120, stepFor(prefs.waitMinutes), { Rules.span(it) }) {
                prefs.waitMinutes = it
                prefs.waitStartedAt = 0L
                render()
            })
        }

        // Phrase
        page.add(switchRow("Type a phrase", prefs.phraseEnabled) { prefs.phraseEnabled = it; render() }, top = 6)
        if (prefs.phraseEnabled) {
            page.add(text(prefs.phrase, 14f, Palette.DIM), top = 2)
            page.add(link("Change the phrase", color = Palette.FG) { editPhrase() })
        }

        // Hours
        page.add(switchRow("Set hours only", prefs.hoursEnabled) { prefs.hoursEnabled = it; render() }, top = 6)
        if (prefs.hoursEnabled) {
            val line = row()
            line.add(link("From ${Rules.hm(prefs.hoursStart)}", 16f, Palette.FG) {
                pickTime(prefs.hoursStart) { prefs.hoursStart = it; render() }
            }, width = WRAP)
            line.add(link("To ${Rules.hm(prefs.hoursEnd)}", 16f, Palette.FG) {
                pickTime(prefs.hoursEnd) { prefs.hoursEnd = it; render() }
            }, top = 20, width = WRAP)
            page.add(line)
            if (prefs.hoursStart == prefs.hoursEnd) {
                page.add(text("From and To are the same, so this is open all day.", 14f, Palette.WARN))
            }
        }

        // Daily limit
        page.add(switchRow("Daily limit", prefs.limitEnabled) { prefs.limitEnabled = it; render() }, top = 6)
        if (prefs.limitEnabled) {
            page.add(stepperRow("Times per day", prefs.dailyLimit, 1, 20, 1, { "$it" }) {
                prefs.dailyLimit = it
                render()
            })
        }

        val none = !prefs.waitEnabled && !prefs.phraseEnabled && !prefs.hoursEnabled && !prefs.limitEnabled
        if (none) {
            page.add(text("With every hurdle off, smart mode opens with one tap.", 14f, Palette.WARN), top = 8)
        }
    }

    private fun addSession(page: LinearLayout) {
        page.addDivider()
        page.add(heading("Smart mode"), top = 18)
        page.add(stepperRow("Closes itself after", prefs.sessionMinutes, 5, 240, stepFor(prefs.sessionMinutes), { Rules.span(it) }) {
            prefs.sessionMinutes = it
            render()
        }, top = 6)
    }

    private fun addLook(page: LinearLayout) {
        page.addDivider()
        page.add(heading("Look"), top = 18)
        page.add(switchRow("Black and white in dumb mode", prefs.grayscale) { prefs.grayscale = it; render() }, top = 6)
        if (prefs.grayscale && !Display.canControl(this)) {
            page.add(
                text("This needs a one-time permission granted from your PC. Run install.ps1 with the phone plugged in.", 14f, Palette.WARN),
                top = 2,
            )
        }
    }

    // ---- Actions ---------------------------------------------------------

    /** Small steps for short times, bigger steps for long ones. */
    private fun stepFor(minutes: Int): Int = when {
        minutes < 10 -> 1
        minutes < 60 -> 5
        else -> 15
    }

    private fun pickTime(current: Int, onPicked: (Int) -> Unit) {
        TimePickerDialog(this, { _, h, m -> onPicked(h * 60 + m) }, current / 60, current % 60, true).show()
    }

    private fun editPhrase() {
        val input = EditText(this)
        input.setText(prefs.phrase)
        input.setPadding(dp(24), dp(16), dp(24), dp(16))
        AlertDialog.Builder(this)
            .setTitle("Phrase to type")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val next = input.text.toString().trim().replace(Regex("\\s+"), " ")
                if (next.length < Rules.MIN_PHRASE_LENGTH) {
                    toast("Too short. Use at least ${Rules.MIN_PHRASE_LENGTH} characters.")
                } else {
                    prefs.phrase = next
                    render()
                }
            }
            .setNeutralButton("Reset") { _, _ ->
                prefs.phrase = Rules.DEFAULT_PHRASE
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmLock() {
        val problems = ArrayList<String>()
        if (!Guard.blockerOn(this)) problems.add("The blocker is off, so nothing will be blocked.")
        if (!Guard.isDefaultHome(this)) problems.add("Dumb Mode is not your home screen.")
        if (prefs.allowed.isEmpty()) problems.add("No apps are chosen.")
        if (problems.isEmpty()) {
            lock()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Not fully set up")
            .setMessage(problems.joinToString("\n"))
            .setPositiveButton("Lock anyway") { _, _ -> lock() }
            .setNegativeButton("Go back", null)
            .show()
    }

    private fun lock() {
        Mode.endSmart(this, prefs)
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("Could not open the phone's settings")
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
