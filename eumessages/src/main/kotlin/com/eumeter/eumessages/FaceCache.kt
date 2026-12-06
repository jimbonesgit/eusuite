package com.eumeter.eumessages

/**
 * FACES KEPT, BUT NOT FOR EVER (docs/MEMORY_2026-12.md §5): the new-message
 * picker kept every contact's face it had ever decoded in a map that only
 * grew. This keeps the ones used lately, up to [maxCount] of them and
 * [maxBytes] in all ([sizeOf] says what each weighs); the one unused
 * longest goes first. A face that went is simply decoded again when its row
 * comes back, so nothing on screen changes.
 *
 * Plain Kotlin (Android's own LruCache is a stub in JVM tests), safe from
 * any thread: faces are decoded off the main thread and read on it.
 */
class FaceCache<K : Any, V : Any>(private val maxCount: Int, private val maxBytes: Long, private val sizeOf: (V) -> Long) {
    // access order: reading a face makes it the newest
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var bytes = 0L

    @Synchronized operator fun get(key: K): V? = map[key]

    @Synchronized operator fun set(key: K, value: V) {
        map.put(key, value)?.let { bytes -= weigh(it) }
        bytes += weigh(value)
        val it = map.entries.iterator()
        // the newest always stays, even when it alone is over the bound: a face just decoded is shown
        while ((map.size > maxCount || bytes > maxBytes) && map.size > 1 && it.hasNext()) {
            val oldest = it.next()
            if (oldest.key == key) continue
            bytes -= weigh(oldest.value); it.remove()
        }
    }

    private fun weigh(v: V): Long = sizeOf(v).coerceAtLeast(0L)

    val size: Int @Synchronized get() = map.size
    val heldBytes: Long @Synchronized get() = bytes
}
