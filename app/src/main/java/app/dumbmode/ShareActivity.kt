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
        val shared = intent?.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        val url = Rules.firstUrl(shared)
        if (url == null) {
            Toast.makeText(this, "No link found in what was shared", Toast.LENGTH_LONG).show()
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
