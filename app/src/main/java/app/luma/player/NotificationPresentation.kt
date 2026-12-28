package app.luma.player

/** Position belongs to MediaSession's clock, never to the notification's layout identity. */
data class NotificationPresentation(val track: String,val title: String,val subtitle: String,val paused: Boolean,
    val artwork: Any?,val accent: Int,val themed: Boolean,val extra: Boolean,val shuffle: Boolean,val repeat: Boolean)

class NotificationUpdates {
    private var posted: NotificationPresentation?=null
    fun needsPost(value: NotificationPresentation)=posted!=value
    fun posted(value: NotificationPresentation) { posted=value }
    fun clear() { posted=null }
}
