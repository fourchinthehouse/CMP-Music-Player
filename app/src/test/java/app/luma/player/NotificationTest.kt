package app.luma.player

object NotificationTest {
    fun run() {
        val cover=Any()
        val value=NotificationPresentation("track","Title","Artist",false,cover,123,true,true,false,false)
        val updates=NotificationUpdates()
        check(updates.needsPost(value)); updates.posted(value)
        repeat(10000) { check(!updates.needsPost(value.copy())) }
        println("PASS notification: identical state never reposts the card")
        val changed=listOf(value.copy(track="other"),value.copy(title="New title"),value.copy(subtitle="Error"),
            value.copy(paused=true),value.copy(artwork=Any()),value.copy(artwork=null),value.copy(accent=456),
            value.copy(themed=false),value.copy(extra=false),value.copy(shuffle=true),value.copy(repeat=true))
        changed.forEach { check(updates.needsPost(it)) }
        check(!updates.needsPost(value)); println("PASS notification: track controls artwork and appearance invalidate the card")
        updates.clear(); check(updates.needsPost(value)); updates.posted(value); check(!updates.needsPost(value))
        println("PASS notification: foreground restart resets deduplication")
    }
}
