package app.luma.player

/** Animate a real effects change once, when the player next becomes visible. */
class BadgeMotion {
    private var presentedEffects: String?=null
    fun update(effects: String,visible: Boolean,animationsAllowed: Boolean): Boolean {
        if(presentedEffects==null) { presentedEffects=effects; return false }
        if(!visible) return false
        val changed=presentedEffects!=effects
        presentedEffects=effects
        return changed && animationsAllowed
    }
}
