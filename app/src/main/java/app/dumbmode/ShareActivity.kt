package app.dumbmode

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Appears in the phone's Share menu. Share an article from the Google app (or
 * any app) and it goes on your read-later list.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val type = intent?.type.orEmpty()
        if (type.startsWith("image/")) {
            // Photos of pages: read them into an article on the "Read this" screen.
            val uris = ArrayList<android.net.Uri>()
            @Suppress("DEPRECATION")
            if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
                intent.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
            } else {
                (intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))?.let { uris += it }
            }
            if (uris.isNotEmpty()) {
                startActivity(
                    Intent(this, ReadThisActivity::class.java)
                        .putParcelableArrayListExtra(ReadThisActivity.EXTRA_IMAGES, uris)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
            }
            finish()
            return
        }

        val shared = intent?.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        val url = Rules.firstUrl(shared)
        if (url == null) {
            // No link: long text becomes an article, a short line is searched for as a title.
            if (shared.isNotBlank()) {
                val extra = if (shared.length >= ReadThisActivity.MIN_CHARS) ReadThisActivity.EXTRA_TEXT else ReadThisActivity.EXTRA_QUERY
                startActivity(
                    Intent(this, ReadThisActivity::class.java)
                        .putExtra(extra, shared.trim())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } else {
                Toast.makeText(this, "Nothing to add in what was shared", Toast.LENGTH_LONG).show()
            }
        } else {
            val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT) ?: ""
            val title = subject.ifBlank { shared.replace(url, "").trim() }
                .lines().firstOrNull { it.isNotBlank() }?.trim()
                ?.take(160)
                ?: Rules.hostOf(url)
            Articles.addToQueue(
                Prefs(this),
                Article(Article.idForUrl(url), title, Rules.hostOf(url), url),
            )
            Toast.makeText(this, "Added to Dumb Mode read later", Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}
