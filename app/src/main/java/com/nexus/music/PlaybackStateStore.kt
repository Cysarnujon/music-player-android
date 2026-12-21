package com.nexus.music

import android.content.Context

/**
 * Persists the pure [PlaybackQueueSnapshot] in its own preferences file
 * (`nexus_music_playback_state`), deliberately outside the backup: it is
 * session state, not user data. An invalid stored snapshot is cleared on
 * load instead of ever throwing.
 */
internal object PlaybackStateStore {
    private const val PREFS = "nexus_music_playback_state"
    private const val KEY_SNAPSHOT = "snapshot_v1"
    private const val KEY_POSITION_MS = "pos_ms"
    private const val KEY_POSITION_ID = "pos_id"

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(context: Context, snapshot: PlaybackQueueSnapshot) {
        preferences(context).edit()
            .putString(KEY_SNAPSHOT, PlaybackSnapshotCodec.encode(snapshot))
            .apply()
    }

    fun load(context: Context): PlaybackQueueSnapshot? {
        val prefs = preferences(context)
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return null
        val decoded = PlaybackSnapshotCodec.decode(raw)
        if (decoded == null) {
            prefs.edit().remove(KEY_SNAPSHOT).apply()
        }
        return decoded
    }

    fun clear(context: Context) {
        preferences(context).edit()
            .remove(KEY_SNAPSHOT)
            .remove(KEY_POSITION_ID)
            .remove(KEY_POSITION_MS)
            .apply()
    }

    fun savePosition(context: Context, trackId: Long, positionMs: Long) {
        preferences(context).edit()
            .putLong(KEY_POSITION_ID, trackId)
            .putLong(KEY_POSITION_MS, positionMs.coerceAtLeast(0L))
            .apply()
    }

    fun loadPositionId(context: Context): Long? {
        val prefs = preferences(context)
        return if (prefs.contains(KEY_POSITION_ID)) prefs.getLong(KEY_POSITION_ID, 0L) else null
    }

    fun loadPositionMs(context: Context): Long? {
        val prefs = preferences(context)
        return if (prefs.contains(KEY_POSITION_MS)) prefs.getLong(KEY_POSITION_MS, 0L) else null
    }
}
