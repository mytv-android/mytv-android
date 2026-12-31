package com.github.mytv.android

/** Used on the activity main thread only. One decision per player instance. */
internal class StandbyPolicy {
    enum class Action { IGNORE, EXIT, REBUILD }
    private var handled = false

    fun decide(screenOff: Boolean, interactive: Boolean): Action {
        if (handled || (interactive && !screenOff)) return Action.IGNORE
        handled = true
        return if (interactive) Action.REBUILD else Action.EXIT
    }
}
