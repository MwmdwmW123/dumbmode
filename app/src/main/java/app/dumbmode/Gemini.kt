package app.dumbmode

import org.json.JSONArray
import org.json.JSONObject

/** Google's Gemini API, used to write and mark the questions about an article. */
object Gemini {
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta"

    /** Google's name that always points at its current Flash model. */
    const val DEFAULT_MODEL = "gemini-flash-latest"

    private fun headers(p: Prefs) = mapOf("x-goog-api-key" to p.geminiKey)

    /**
     * Ask for a JSON answer to [prompt]. If Google has retired the chosen
     * model, switch to the current Flash model and try once more.
     */
    fun json(p: Prefs, prompt: String): JSONObject = try {
        jsonOnce(p, prompt)
    } catch (e: java.io.IOException) {
        val msg = e.message.orEmpty()
        val retired = msg.startsWith("HTTP 404") || msg.contains("no longer available")
        if (!retired || p.geminiModel == DEFAULT_MODEL) throw e
        android.util.Log.w("DumbModeGemini", "model ${p.geminiModel} unavailable, switching to $DEFAULT_MODEL")
        p.geminiModel = DEFAULT_MODEL
        jsonOnce(p, prompt)
    }

    private fun jsonOnce(p: Prefs, prompt: String): JSONObject {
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
        val resp = Net.post("$BASE/models/${p.geminiModel}:generateContent", body.toString(), headers(p))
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
        ${text.take(24_000)}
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
            ${text.take(24_000)}

            $qa
        """.trimIndent()
    }
}
