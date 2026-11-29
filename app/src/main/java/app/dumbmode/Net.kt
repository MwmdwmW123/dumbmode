package app.dumbmode

import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Plain web requests, run off the main thread. */
object Net {
    private val main = Handler(Looper.getMainLooper())

    /** Run [work] in the background and hand the result to [done] on the main thread. */
    fun <T> bg(work: () -> T, done: (Result<T>) -> Unit) {
        Thread {
            val r = runCatching(work)
            main.post { done(r) }
        }.start()
    }

    fun get(url: String, headers: Map<String, String> = emptyMap()): String =
        request("GET", url, null, headers)

    fun post(url: String, json: String, headers: Map<String, String> = emptyMap()): String =
        request("POST", url, json, headers)

    private fun request(method: String, url: String, body: String?, headers: Map<String, String>): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 60_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "DumbMode/1.0 (personal reading app)")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IOException("HTTP $code: ${text.take(300)}")
            return text
        } finally {
            c.disconnect()
        }
    }

    /** A short sentence for a failed request, for showing to the user. */
    fun friendly(e: Throwable): String {
        val m = e.message ?: e.javaClass.simpleName
        return when {
            m.startsWith("HTTP 429") || m.contains("RESOURCE_EXHAUSTED") ->
                "Gemini's free limit is used up on every model tried. A per-minute limit clears in a minute; a daily one resets at midnight US Pacific time (early evening in Australia)."
            m.startsWith("HTTP 400") && m.contains("API key", ignoreCase = true) -> "Gemini rejected the key. Check it in Setup."
            m.startsWith("HTTP 403") || m.startsWith("HTTP 401") -> "Gemini refused the key. Check it in Setup."
            m.startsWith("HTTP 404") -> "That Gemini model name was not found. Check it in Setup."
            e is java.net.UnknownHostException || e is java.net.SocketTimeoutException ->
                "No internet connection, or the site is not answering."
            else -> m.take(200)
        }
    }
}
