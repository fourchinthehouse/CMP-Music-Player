package app.luma.player

object SetupPolicy {
    fun needed(completed: Boolean,existingSettings: Boolean,unfinishedFirstRun: Boolean)=
        !completed && (unfinishedFirstRun || !existingSettings)
    fun step(value: Int)=value.coerceIn(0,4)
}
