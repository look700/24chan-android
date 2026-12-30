package app.chan24.android.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Opt-in notifications about new posts in bookmarked threads (Android only; off by default).
 * Nothing runs in paranoia mode or on "slow connection". Notification content is hidden on a locked screen.
 */
object BookmarkNotifier {
    const val KEY_ENABLED = "bookmarkNotifications"
    private const val CHANNEL_ID = "bookmark-activity"
    private const val WORK_NAME = "bookmark-activity-check"

    fun isEnabled(context: Context): Boolean {
        val prefs = SecurePrefs.open(context, "app-settings")
        return prefs.getBoolean(KEY_ENABLED, false) && !prefs.getBoolean("paranoia", false)
    }

    fun canPost(context: Context): Boolean {
        val permitted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun needsPermissionRequest(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /** Schedules or cancels the background check according to the current settings. */
    fun sync(context: Context) {
        val app = context.applicationContext
        val manager = WorkManager.getInstance(app)
        if (!isEnabled(app)) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<BookmarkCheckWorker>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Новые посты в закладках", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Сообщает, когда в закладках появляются новые посты"
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
                }
            )
        }
    }

    internal fun threadUri(boardId: String, number: Int): Uri =
        if (boardId.startsWith("4:")) Uri.parse("https://boards.4chan.org/${boardId.removePrefix("4:")}/thread/$number")
        else Uri.parse("https://2ch.su/$boardId/res/$number.html")

    @android.annotation.SuppressLint("MissingPermission") // canPost() checks POST_NOTIFICATIONS and the global switch right below
    internal fun notify(context: Context, bookmark: ThreadBookmark, newPosts: Int) {
        if (!canPost(context)) return
        ensureChannel(context)
        val open = Intent(Intent.ACTION_VIEW, threadUri(bookmark.boardId, bookmark.number)).setPackage(context.packageName)
        val pending = PendingIntent.getActivity(
            context, bookmark.id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle("24chan").setContentText("Новые посты в закладках").build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(bookmark.title.take(60).ifBlank { "Тред ${bookmark.number}" })
            .setContentText("Новых постов: $newPosts")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setOnlyAlertOnce(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(bookmark.id.hashCode(), notification) }
    }
}

class BookmarkCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val settings = SecurePrefs.open(app, "app-settings")
        if (!BookmarkNotifier.isEnabled(app) || settings.getBoolean("slowConnection", false) || !BookmarkNotifier.canPost(app)) {
            return Result.success()
        }
        val store = ThreadLibraryStore.getInstance(app)
        val repository = DefaultThreadRepository(app, ThreadRemoteDataSource(HttpClient()))
        for (bookmark in store.state.value.bookmarks.take(30)) {
            try {
                val snapshot = repository.loadThread(bookmark.boardId, bookmark.number)
                val previousLast = bookmark.lastPostNumber
                store.updateBookmarkActivity(bookmark.boardId, bookmark.number, snapshot.posts)
                if (previousLast != null) {
                    val fresh = snapshot.posts.count { it.number > previousLast }
                    if (fresh > 0) BookmarkNotifier.notify(app, bookmark, fresh)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Dead or unreachable thread: stay silent, the next run retries.
            }
        }
        return Result.success()
    }
}
