package app.dumbmode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.time.LocalDate

/** The weekly feed as read from scout/feed.json. */
data class ScoutFeed(
    val week: String,
    val generated: String,
    val summary: String,
    val items: List<ScoutItem>,
    val deadlines: List<ScoutDeadline>,
)

/**
 * The PhD scout feed. A weekly run writes scout/feed.json to the private GitHub
 * repo; the phone reads it with a read-only token kept in Prefs (githubToken).
 */
object Scout {
    const val REPO = "MwmdwmW123/dumbmode"
    const val PATH = "scout/feed.json"
    private const val CHANNEL = "scout"
    private const val JOB_ID = 4201
    private const val NOTIFY_BASE = 100
    private const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L

    fun parse(json: String): ScoutFeed {
        val o = JSONObject(json)
        val items = o.optJSONArray("items")
        val dls = o.optJSONArray("deadlines")
        return ScoutFeed(
            week = o.optString("week"),
            generated = o.optString("generated"),
            summary = o.optString("summary"),
            items = (0 until (items?.length() ?: 0)).map {
                val i = items!!.getJSONObject(it)
                ScoutItem(
                    id = i.optString("id"),
                    section = i.optString("section", "top"),
                    title = i.optString("title"),
                    pi = i.optString("pi"),
                    institution = i.optString("institution"),
                    country = i.optString("country"),
                    deadline = i.optString("deadline"),
                    start = i.optString("start"),
                    funding = i.optString("funding"),
                    eligibility = i.optString("eligibility"),
                    eligibilityNote = i.optString("eligibility_note"),
                    fit = i.optString("fit"),
                    url = i.optString("url"),
                    pressing = i.optBoolean("pressing", false),
                )
            },
            deadlines = (0 until (dls?.length() ?: 0)).map {
                val d = dls!!.getJSONObject(it)
                ScoutDeadline(d.optString("date"), d.optString("name"), d.optString("url"))
            },
        )
    }

    /** The last feed fetched, or null. */
    fun cached(p: Prefs): ScoutFeed? = try {
        if (p.scoutFeedJson.isBlank()) null else parse(p.scoutFeedJson)
    } catch (e: Exception) {
        null
    }

    /** Fetch the feed from GitHub (network, so off the main thread) and keep it. */
    fun fetch(p: Prefs): ScoutFeed {
        val token = p.githubToken
        if (token.isBlank()) throw IllegalStateException("Add a GitHub token in Setup to load the PhD feed.")
        val json = try {
            Net.get(
                "https://api.github.com/repos/$REPO/contents/$PATH",
                mapOf(
                    "Authorization" to "Bearer $token",
                    "Accept" to "application/vnd.github.raw+json",
                    "X-GitHub-Api-Version" to "2022-11-28",
                ),
            )
        } catch (e: java.io.IOException) {
            val m = e.message.orEmpty()
            throw when {
                m.startsWith("HTTP 401") -> IllegalStateException("GitHub refused the token. Check it in Setup.")
                m.startsWith("HTTP 403") || m.startsWith("HTTP 404") ->
                    IllegalStateException("The token can't read $REPO. It needs read access to Contents on that repo.")
                else -> e
            }
        }
        val feed = parse(json)
        p.scoutFeedJson = json
        p.scoutFetchedAt = System.currentTimeMillis()
        return feed
    }

    /** Fetch, then post a notification for each pressing thing not sent before. */
    fun sync(ctx: Context) {
        val p = Prefs(ctx)
        val feed = fetch(p)
        val alerts = ScoutRules.alerts(feed.items, LocalDate.now(), p.scoutAlerted, p.scoutInterested, p.scoutHidden)
        alerts.forEachIndexed { n, a -> notify(ctx, n, a) }
        if (alerts.isNotEmpty()) p.scoutAlerted = p.scoutAlerted + alerts.map { it.key }
    }

    private fun notify(ctx: Context, n: Int, a: ScoutAlert) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "PhD scouting", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Strong PhD matches and deadlines within a week"
                }
            )
            val open = PendingIntent.getActivity(
                ctx, 40 + n,
                Intent(ctx, ScoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val note = Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(a.title)
                .setContentText(a.body)
                .setStyle(Notification.BigTextStyle().bigText(a.body))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIFY_BASE + (a.key.hashCode() and 0xFFFF), note)
        } catch (e: Exception) {
            // Notifications are switched off; the screen still shows everything.
        }
    }

    /** Check the feed about twice a day while there is a token. Safe to call often. */
    fun schedule(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (Prefs(ctx).githubToken.isBlank()) {
            js.cancel(JOB_ID)
            return
        }
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(ctx, ScoutJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(CHECK_EVERY_MS)
            .setPersisted(true)
            .build()
        js.schedule(job)
    }
}

/** The background check behind the PhD notifications. */
class ScoutJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        Thread {
            val ok = try {
                Scout.sync(this)
                true
            } catch (e: Exception) {
                android.util.Log.w("DumbModeScout", "feed check failed: ${e.message}")
                false
            }
            jobFinished(params, !ok)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}
