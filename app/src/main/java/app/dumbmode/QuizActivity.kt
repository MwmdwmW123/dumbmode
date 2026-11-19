package app.dumbmode

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/** Three questions about the article, written and marked by Gemini. Two right earns the reward. */
class QuizActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var article: Article
    private lateinit var body: LinearLayout
    private var articleText = ""
    private var questions: List<String> = emptyList()
    private val inputs = ArrayList<EditText>()
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        article = Article.fromJson(JSONObject(intent.getStringExtra(ReaderActivity.EXTRA_ARTICLE) ?: "{}"))
        body = column()
        setScreen(body)
    }

    override fun onResume() {
        super.onResume()
        if (!started) {
            started = true
            ask()
        }
    }

    private fun header() {
        body.removeAllViews()
        body.add(text("Questions", 26f, bold = true))
        body.add(text(article.title, 14f, Palette.DIM), top = 4)
        body.addDivider(16)
    }

    private fun message(msg: String, color: Int = Palette.FG, retry: (() -> Unit)? = null) {
        header()
        body.add(text(msg, 17f, color), top = 20)
        if (retry != null) body.add(pill("Try again") { retry() }, top = 20)
        body.add(pill("Back to the article") { finish() }, top = 12)
    }

    private fun ask() {
        if (prefs.geminiKey.isBlank()) {
            message("Add your free Gemini key in Setup first. Setup opens in smart mode.", Palette.WARN)
            return
        }
        articleText = Articles.cachedText(this, article.id) ?: ""
        if (articleText.isEmpty()) {
            message("The article text is missing. Go back and let it load.", Palette.WARN)
            return
        }
        message("Writing your questions…")
        Net.bg({
            val arr = Gemini.json(prefs, Gemini.questionsPrompt(articleText)).getJSONArray("questions")
            (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }.take(3)
        }) { r ->
            r.onSuccess {
                if (it.size < 2) message("Gemini didn't write usable questions.", Palette.WARN) { ask() }
                else {
                    questions = it
                    showQuestions()
                }
            }.onFailure { message(Net.friendly(it), Palette.WARN) { ask() } }
        }
    }

    private fun showQuestions() {
        header()
        inputs.clear()
        lateinit var submit: TextView
        questions.forEachIndexed { i, q ->
            body.add(text("${i + 1}. $q", 17f), top = if (i == 0) 8 else 24)
            val input = EditText(this)
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            input.minLines = 3
            input.textSize = 16f
            input.setTextColor(Palette.FG)
            input.setHintTextColor(Palette.DIM)
            input.hint = "Your answer, in your own words"
            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    submit.setPillEnabled(inputs.all { it.text.trim().length >= 8 })
                }
            })
            inputs.add(body.add(input, top = 8))
        }
        submit = body.add(pill("Submit answers", Palette.ACCENT) { grade() }, top = 24)
        submit.setPillEnabled(false)
        body.add(pill("Back to the article") { finish() }, top = 12)
    }

    private fun grade() {
        val answers = inputs.map { it.text.toString().trim() }
        message("Marking…")
        Net.bg({
            val arr = Gemini.json(prefs, Gemini.gradePrompt(articleText, questions, answers)).getJSONArray("results")
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                o.optBoolean("ok", false) to o.optString("comment")
            }
        }) { r ->
            r.onSuccess { showResult(answers, it) }
             .onFailure { e ->
                 message(Net.friendly(e), Palette.WARN) {
                     header()
                     showQuestions()
                     inputs.forEachIndexed { i, input -> input.setText(answers.getOrElse(i) { "" }) }
                 }
             }
        }
    }

    private fun showResult(answers: List<String>, results: List<Pair<Boolean, String>>) {
        header()
        val ok = results.take(questions.size).count { it.first }
        val passed = Rules.passed(ok, questions.size)

        questions.forEachIndexed { i, q ->
            val (right, comment) = results.getOrElse(i) { false to "" }
            body.add(text("${i + 1}. $q", 16f, Palette.DIM), top = if (i == 0) 8 else 20)
            body.add(text(answers.getOrElse(i) { "" }, 16f), top = 6)
            body.add(text((if (right) "✓ " else "✗ ") + comment, 15f, if (right) Palette.ACCENT else Palette.BAD), top = 6)
        }
        body.addDivider(24)

        if (passed) {
            val already = article.id in prefs.done
            val added = if (already) 0 else Bank.earn(prefs, Rules.REWARD_MINUTES)
            Articles.markDone(prefs, article, articleText)
            val line = when {
                already -> "Passed. This article was already rewarded."
                added > 0 -> "Passed. +$added minutes of smart time."
                else -> "Passed, but today's cap of ${prefs.dailyCapMin} minutes is already reached."
            }
            body.add(text(line, 20f, Palette.ACCENT, bold = true), top = 20)
            body.add(pill("Done", Palette.ACCENT) { finish() }, top = 20)
        } else {
            body.add(text("$ok of ${questions.size} right. You need ${(questions.size * 2 + 2) / 3}.", 18f, Palette.WARN), top = 20)
            body.add(pill("New questions") { ask() }, top = 20)
            body.add(pill("Back to the article") { finish() }, top = 12)
        }
    }
}
