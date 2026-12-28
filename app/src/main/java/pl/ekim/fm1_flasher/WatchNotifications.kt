package pl.ekim.fm1_flasher

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

internal const val OPEN_WATCHES = "pl.ekim.fm1_flasher.OPEN_WATCHES"

/** Called after commit. A denied permission never changes the inbox or source status. */
internal fun Context.notifyWatches(watch: FirmwareWatch) {
    if (!watch.notify || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return
    val localized = AppLanguage.wrap(this)
    val title = localized.s(R.string.fw_title)
    manager.createNotificationChannel(NotificationChannel("firmware-watch", title, NotificationManager.IMPORTANCE_DEFAULT))
    val open = PendingIntent.getActivity(this, 25, Intent(this, ComposeActivity::class.java)
        .setAction(OPEN_WATCHES).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val blocked = watch.events.any { !it.read && it.change == WatchChange.BLOCKED }
    manager.notify(25, Notification.Builder(this, "firmware-watch").setSmallIcon(R.drawable.ic_app)
        .setContentTitle(title).setContentIntent(open).setAutoCancel(true)
        .setContentText(localized.s(if (blocked) R.string.fw_blocked else R.string.fw_unread) + " · " + watch.unread)
        .build())
}
