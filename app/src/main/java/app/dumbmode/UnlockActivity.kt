package app.dumbmode

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

/** The hurdles between dumb mode and smart mode. Every hurdle switched on in setup must be passed. */
class UnlockActivity : Activity() {

    private lateinit var prefs: Prefs
    private var hoursStatus: TextView? = null
    private var limitStatus: TextView? = null
    private var waitStatus: TextView? = null
    private var waitButton: TextView? = null
    private var phraseStatus: TextView? = null
    private var phraseInput: EditText? = null
    private lateinit var openButton: TextView
    private lateinit var bankBox: android.widget.LinearLayout
    private lateinit var bankButton: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val page = column()
        page.add(text("Open smart mode", 26f, bold = true))
        page.add(
            text("Smart mode lets every app through for ${Rules.span(prefs.sessionMinutes)}, then closes itself.", 15f, Palette.DIM),
            top = 6,
        )

        bankBox = page.add(column(), top = 18)
        bankBox.add(heading("Earned time"))
        bankButton = bankBox.add(pill("", Palette.ACCENT) { openFromBank() }, top = 10)
        bankBox.add(text("Skips every hurdle below. You can hand back what you don't use.", 14f, Palette.DIM), top = 6)

        if (prefs.hoursEnabled) {
            page.addDivider()
            page.add(heading("Set hours"), top = 18)
            hoursStatus = page.add(text("", 16f), top = 6)
        }

        if (prefs.limitEnabled) {
            page.addDivider()
            page.add(heading("Daily limit"), top = 18)
            limitStatus = page.add(text("", 16f), top = 6)
        }

        if (prefs.waitEnabled) {
            page.addDivider()
            page.add(heading("Wait"), top = 18)
            waitStatus = page.add(text("", 16f), top = 6)
            waitButton = page.add(pill("Start the ${Rules.span(prefs.waitMinutes)} wait") {
                prefs.waitStartedAt = System.currentTimeMillis()
                update()
            }, top = 12)
        }

        if (prefs.phraseEnabled) {
            page.addDivider()
            page.add(heading("Type this exactly"), top = 18)
            page.add(text(prefs.phrase, 16f), top = 6)
            phraseInput = page.add(buildPhraseInput(), top = 12)
            phraseStatus = page.add(text("", 14f, Palette.DIM), top = 4)
        }

        page.addDivider()
        openButton = page.add(pill("Open smart mode", Palette.ACCENT) { tryOpen() }, top = 20)
        page.add(pill("Stay in dumb mode") { finish() }, top = 12)

        setScreen(page)
    }

    override fun onResume() {
        super.onResume()
        if (Mode.isSmart(prefs)) {
            finish()
            return
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    /** A text box that refuses paste and word suggestions, so the phrase has to be typed. */
    private fun buildPhraseInput(): EditText {
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.setSingleLine(false)
        input.setHorizontallyScrolling(false)
        input.maxLines = 6
        input.textSize = 16f
        input.setTextColor(Palette.FG)
        input.setHintTextColor(Palette.DIM)
        input.hint = "Type here"
        // Do not call setTextIsSelectable(false) here: it also makes the box
        // impossible to focus, so the keyboard never opens.
        input.isLongClickable = false
        input.isFocusable = true
        input.isFocusableInTouchMode = true
        val noMenu = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode?, menu: Menu?) = false
            override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?) = false
            override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?) = false
            override fun onDestroyActionMode(mode: ActionMode?) {}
        }
        input.customSelectionActionModeCallback = noMenu
        input.customInsertionActionModeCallback = noMenu

        input.addTextChangedListener(object : TextWatcher {
            private var previous = ""
            private var reverting = false

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (reverting) return
                val now = s?.toString() ?: ""
                if (now.length - previous.length > 2) {
                    // More than a couple of characters at once means paste.
                    reverting = true
                    input.setText(previous)
                    input.setSelection(previous.length)
                    reverting = false
                    Toast.makeText(this@UnlockActivity, "Type it out, no pasting", Toast.LENGTH_SHORT).show()
                    return
                }
                previous = now
                update()
            }
        })
        return input
    }

    /** Refreshes every status line and returns true when all hurdles are passed. */
    private fun update(): Boolean {
        val now = System.currentTimeMillis()
        var allPassed = true

        val bank = Bank.balanceMs(prefs)
        bankBox.visibility = if (bank >= 1000) android.view.View.VISIBLE else android.view.View.GONE
        bankButton.text = "Use earned time (${Rules.clock(bank)})"

        hoursStatus?.let { view ->
            val minute = Mode.minuteOfDay()
            val window = "${Rules.hm(prefs.hoursStart)} to ${Rules.hm(prefs.hoursEnd)}"
            if (Rules.inWindow(minute, prefs.hoursStart, prefs.hoursEnd)) {
                view.text = "Open now ($window)."
                view.setTextColor(Palette.ACCENT)
            } else {
                val wait = Rules.minutesUntilWindow(minute, prefs.hoursStart)
                view.text = "Closed. Smart mode only opens $window. That is in ${Rules.span(wait)}."
                view.setTextColor(Palette.BAD)
                allPassed = false
            }
        }

        limitStatus?.let { view ->
            val used = Mode.unlocksToday(prefs)
            if (Rules.underLimit(used, prefs.dailyLimit)) {
                view.text = "$used of ${prefs.dailyLimit} used today."
                view.setTextColor(Palette.ACCENT)
            } else {
                view.text = "All ${prefs.dailyLimit} used today. Try again tomorrow."
                view.setTextColor(Palette.BAD)
                allPassed = false
            }
        }

        waitStatus?.let { view ->
            var state = Rules.waitState(prefs.waitStartedAt, now, prefs.waitMinutes)
            if (state is Rules.Wait.Expired) {
                prefs.waitStartedAt = 0L
                state = Rules.Wait.NotStarted
            }
            when (state) {
                is Rules.Wait.Running -> {
                    view.text = "${Rules.clock(state.remainingMs)} to go. You can leave this screen and come back."
                    view.setTextColor(Palette.WARN)
                    waitButton?.visibility = android.view.View.GONE
                    allPassed = false
                }
                is Rules.Wait.Ready -> {
                    view.text = "Wait finished. Use it within ${Rules.clock(state.expiresInMs)} or it starts over."
                    view.setTextColor(Palette.ACCENT)
                    waitButton?.visibility = android.view.View.GONE
                }
                else -> {
                    view.text = "Wait ${Rules.span(prefs.waitMinutes)} before smart mode opens."
                    view.setTextColor(Palette.FG)
                    waitButton?.visibility = android.view.View.VISIBLE
                    allPassed = false
                }
            }
        }

        phraseInput?.let { input ->
            val typed = input.text.toString()
            val status = phraseStatus
            when {
                Rules.phraseMatches(typed, prefs.phrase) -> {
                    status?.text = "Matches."
                    status?.setTextColor(Palette.ACCENT)
                }
                typed.isEmpty() -> {
                    status?.text = "Capital letters and full stops count."
                    status?.setTextColor(Palette.DIM)
                    allPassed = false
                }
                Rules.phraseOnTrack(typed, prefs.phrase) -> {
                    status?.text = "${typed.trimStart().length} of ${prefs.phrase.trim().length} characters."
                    status?.setTextColor(Palette.DIM)
                    allPassed = false
                }
                else -> {
                    status?.text = "There is a mistake. Go back and fix it."
                    status?.setTextColor(Palette.BAD)
                    allPassed = false
                }
            }
        }

        openButton.setPillEnabled(allPassed)
        return allPassed
    }

    private fun openFromBank() {
        if (!Mode.startSmartFromBank(this, prefs)) return
        Toast.makeText(this, "Smart mode on earned time", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun tryOpen() {
        if (!update()) return
        Mode.startSmart(this, prefs)
        Toast.makeText(this, "Smart mode for ${Rules.span(prefs.sessionMinutes)}", Toast.LENGTH_SHORT).show()
        finish()
    }
}
