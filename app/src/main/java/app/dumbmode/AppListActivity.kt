package app.dumbmode

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast

/**
 * Every app on the phone, with a search box. Opens only in smart mode.
 * Normally a tap opens the app. With EXTRA_PICK it shows tick boxes for
 * choosing which apps dumb mode allows.
 */
class AppListActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private var apps: List<AppEntry> = emptyList()
    private var pick = false
    private var never = false
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        never = intent.getBooleanExtra(EXTRA_NEVER, false)
        pick = never || intent.getBooleanExtra(EXTRA_PICK, false)

        val page = column()
        val title = when {
            never -> "Always blocked"
            pick -> "Apps in dumb mode"
            else -> "All apps"
        }
        page.add(text(title, 26f, bold = true))
        if (never) {
            page.add(text("Ticked apps are blocked in both modes.", 15f, Palette.DIM), top = 6)
        }

        val search = EditText(this)
        search.hint = "Search"
        search.setSingleLine(true)
        search.setTextColor(Palette.FG)
        search.setHintTextColor(Palette.DIM)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim() ?: ""
                buildList()
            }
        })
        page.add(search, top = 12)

        list = page.add(column(), top = 8)
        setScreen(page)
    }

    override fun onResume() {
        super.onResume()
        if (!Mode.isSmart(prefs)) {
            finish()
            return
        }
        val installed = Apps.launchable(this)
        apps = when {
            never -> {
                // Also list apps on the never list that are not installed, such as Reddit.
                val have = installed.map { it.pkg }.toSet()
                val missing = prefs.neverApps.filter { it !in have }
                    .map { AppEntry(Apps.nameOf(this, it) + " (not installed)", it) }
                (missing + installed).sortedBy { it.label.lowercase() }
            }
            pick -> installed
            else -> {
                val browsers = Apps.browsers(this)
                installed.filter { !Apps.isNever(prefs, browsers, it.pkg) }
            }
        }
        buildList()
    }

    private fun chosen(): Set<String> = if (never) prefs.neverApps else prefs.allowed

    private fun setChosen(v: Set<String>) {
        if (never) prefs.neverApps = v else prefs.allowed = v
    }

    private fun buildList() {
        list.removeAllViews()
        val shown = if (query.isEmpty()) apps else apps.filter { it.label.contains(query, ignoreCase = true) }
        if (shown.isEmpty()) {
            list.add(text("No apps match.", 16f, Palette.DIM), top = 12)
            return
        }
        val allowed = chosen()
        for (app in shown) {
            if (pick) {
                val box = CheckBox(this)
                box.text = app.label
                box.textSize = 18f
                box.setTextColor(Palette.FG)
                box.isChecked = app.pkg in allowed
                box.setPadding(dp(8), dp(12), 0, dp(12))
                box.setOnCheckedChangeListener { _, checked ->
                    val next = chosen().toMutableSet()
                    if (checked) next.add(app.pkg) else next.remove(app.pkg)
                    setChosen(next)
                }
                list.add(box)
            } else {
                val item = text(app.label, 20f)
                item.setPadding(0, dp(12), 0, dp(12))
                item.isClickable = true
                item.isFocusable = true
                item.setOnClickListener {
                    if (!Apps.launch(this, app.pkg)) {
                        Toast.makeText(this, "Could not open ${app.label}", Toast.LENGTH_SHORT).show()
                    }
                }
                list.add(item)
            }
        }
    }

    companion object {
        const val EXTRA_PICK = "pick"
        const val EXTRA_NEVER = "never"
    }
}
