// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the last calls to the monitor, with the route and how long each took, for the connection details of the settings.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
//
// Only the route of the monitor (without its query), the status, the kind of failure and the time are kept, in memory: never an address, a token or a body.
package es.electrohobby3d.ghamonitor.core

/** One call: [status] is 0 when there was no answer; [key] is null for a call that succeeded. */
data class CallEntry(val path: String, val status: Int, val key: ErrorKey?, val elapsedMs: Long)

class CallLog(private val maxEntries: Int) {
    private val items = ArrayDeque<CallEntry>()

    @Synchronized
    fun add(entry: CallEntry) {
        items.addFirst(entry)
        while (items.size > maxEntries) items.removeLast()
    }

    /** The calls, the newest first. */
    @Synchronized
    fun snapshot(): List<CallEntry> = items.toList()

    @Synchronized
    fun clear() = items.clear()
}

object Elapsed {
    /** "0.4 s", "15.0 s", "2 min 5 s": the wait as a person reads it. */
    fun text(ms: Long): String {
        if (ms < 0) return "0.0 s"
        if (ms < 60_000) return "%d.%d s".format(ms / 1000, (ms % 1000) / 100)
        val seconds = ms / 1000
        return "%d min %d s".format(seconds / 60, seconds % 60)
    }
}
