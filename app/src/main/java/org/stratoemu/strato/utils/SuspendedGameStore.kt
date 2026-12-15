package org.stratoemu.strato.utils

import org.stratoemu.strato.data.AppItem

/**
 * Tracks a suspended in-game session so pressing Home returns to MainActivity without closing the game.
 */
object SuspendedGameStore {
    @Volatile
    var activeItem : AppItem? = null

    @Volatile
    var onCloseRequested : (() -> Unit)? = null

    fun isPlaying(item : AppItem?) : Boolean {
        val active = activeItem ?: return false
        if (item == null) return false
        return (active.titleId != null && active.titleId == item.titleId) || active.uri == item.uri
    }

    fun requestCloseActive() {
        val cb = onCloseRequested
        activeItem = null
        onCloseRequested = null
        cb?.invoke()
    }

    fun clear() {
        activeItem = null
        onCloseRequested = null
    }
}
