package app.dumbmode

import org.json.JSONArray
import org.json.JSONObject

/** Google's Gemini API, used to write and mark the questions about an article. */
object Gemini {
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta"

    /** Google's name that always points at its current Flash model. */
    const val DEFAULT_MODEL = "gemini-flash-latest"

    /** How much of the article is sent. Less text uses less of the free token allowance. */
    const val MAX_ARTICLE_CHARS = 14_000

    private fun headers(p: Prefs) = mapOf("x-goog-api-key" to p.geminiKey)

    /**
     * Lighter models to fall back to when the chosen one is out of free quota.
     * Each has its own free allowance, so one running out doesn't stop the questions.
     */
    val FALLBACK_MODELS = listOf("gemini-flash-lite-latest", "gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-2.0-flash")

    /** True when Google refused because the free quota (per minute or per day) is used up. */
    fun isQuota(e: Throwable): Boolean {
        val m = e.message.orEmpty()
        return m.startsWith("HTTP 429") || m.contains("RESOURCE_EXHAUSTED") || m.contains("quota", ignoreCase = true)
    }

    private fun isRetired(e: Throwable): Boolean {
        val m = e.message.orEmpty()
        return m.startsWith("HTTP 404") || m.contains("no longer available")
    }

    /**
     * Ask for a JSON answer to [prompt]. If the chosen model is out of quota or
     * retired, try the lighter fallback models in turn, and remember the one that worked.
     */
    fun json(p: Prefs, prompt: String): JSONObject {
        val order = (listOf(p.geminiModel) + FALLBACK_MODELS).distinct()
        var last: Throwable? = null
        for (model in order) {
            try {
                val out = jsonOnce(p, model, prompt)
                if (model != p.geminiModel) {
                    android.util.Log.w("DumbModeGemini", "used fallback model $model")
                }
                return out
            } catch (e: java.io.IOException) {
                if (!isQuota(e) && !isRetired(e)) throw e
                android.util.Log.w("DumbModeGemini", "model $model unavailable: ${e.message?.take(80)}")
                last = e
            }
        }
        throw last ?: IllegalStateException("No Gemini model answered.")
    }

    private fun jsonOnce(p: Prefs, model: String, prompt: String): JSONObject {
        val body = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                ),
            )
            .put(
                "generationConfig",
                JSONObject().put("responseMimeType", "application/json").put("temperature", 0.3),
            )
        val resp = Net.post("$BASE/models/$model:generateContent", body.toString(), headers(p))
        val text = JSONObject(resp)
            .getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
            .getString("text")
        return parse(text)
    }

    /** Pulls the JSON object out of a reply, even if it is wrapped in a code fence. */
    fun parse(text: String): JSONObject {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw IllegalStateException("Gemini did not answer in the expected form.")
        return JSONObject(text.substring(start, end + 1))
    }

    /** Names of the models this key can use, without the "models/" prefix. */
    fun models(p: Prefs): List<String> {
        val arr = JSONObject(Net.get("$BASE/models?pageSize=200", headers(p))).optJSONArray("models")
            ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it).getString("name").removePrefix("models/") }
    }

    fun questionsPrompt(text: String) = """
        You are checking whether a reader understood a scientific article.
        Write exactly 3 short open questions that can be answered from the article text below.
        Ask about the main question or aim, how it was studied, and what was found or what it means.
        Do not ask about author names, journals, dates or numbers that need memorising.
        Reply only with JSON in this form: {"questions":["...","...","..."]}

        ARTICLE:
        ${text.take(MAX_ARTICLE_CHARS)}
    """.trimIndent()

    fun gradePrompt(text: String, questions: List<String>, answers: List<String>): String {
        val qa = questions.indices.joinToString("\n\n") { i ->
            "Question ${i + 1}: ${questions[i]}\nReader's answer ${i + 1}: ${answers.getOrElse(i) { "" }}"
        }
        return """
            You are marking a reader's answers about a scientific article. Mark generously:
            an answer is ok if it captures the main idea in the reader's own words, even if it is brief or
            imperfect. It is not ok if it is blank, off-topic, guesses without basis in the article, or
            contradicts the article. Give each answer one short, kind sentence of feedback.
            Reply only with JSON in this form:
            {"results":[{"ok":true,"comment":"..."},{"ok":false,"comment":"..."},{"ok":true,"comment":"..."}]}
            with one entry per question, in order.

            ARTICLE:
            ${text.take(MAX_ARTICLE_CHARS)}

            $qa
        """.trimIndent()
    }

    /** Questions about a passage from a Spanish book, asked in English. */
    fun storyQuestionsPrompt(text: String) = """
        You are checking whether a learner understood a passage they read in Spanish.
        Write exactly 3 short open questions, in English, that can be answered from the passage below.
        Ask about what happens, who is involved and what they want or feel, and why something happens.
        Ask about the most recent part of the passage as much as the start. Do not ask about exact wording or numbers.
        Reply only with JSON in this form: {"questions":["...","...","..."]}

        PASSAGE (Spanish):
        ${text.takeLast(MAX_ARTICLE_CHARS)}
    """.trimIndent()

    fun storyGradePrompt(text: String, questions: List<String>, answers: List<String>): String {
        val qa = questions.indices.joinToString("\n\n") { i ->
            "Question ${i + 1}: ${questions[i]}\nReader's answer ${i + 1}: ${answers.getOrElse(i) { "" }}"
        }
        return """
            You are marking a language learner's answers about a passage they read in Spanish. They may answer
            in English or Spanish. Mark generously: an answer is ok if it shows they understood what happens,
            even if brief or imperfect, and spelling and grammar do not matter. It is not ok if it is blank,
            off-topic, or contradicts the passage. Give each answer one short, kind sentence of feedback in English.
            Reply only with JSON in this form:
            {"results":[{"ok":true,"comment":"..."},{"ok":false,"comment":"..."},{"ok":true,"comment":"..."}]}
            with one entry per question, in order.

            PASSAGE (Spanish):
            ${text.takeLast(MAX_ARTICLE_CHARS)}

            $qa
        """.trimIndent()
    }
}
