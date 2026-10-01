package com.eumeter.ui.model

import org.json.JSONObject

/**
 * Parsed config blobs, shared and READ-ONLY.
 *
 * A panel's displayConfig and a metric's config are JSON strings that the
 * display rules ([isSpacer], [doorRoomId], …) and the value engine parse
 * again on every read — several parses per metric per panel per repaint,
 * on both platforms. The strings are small and the distinct set is tiny,
 * so a bounded cache of parsed objects turns those parses into map hits.
 *
 * Callers must not mutate what they get back. Everything that needs a
 * config it can edit builds its own copy (see effectivePeriodCfg).
 */
object ConfigCache {
    private const val MAX = 2048
    private val cache = object : LinkedHashMap<String, JSONObject>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JSONObject>?): Boolean = size > MAX
    }

    /** The parsed form of [config]; an empty object for null, blank or malformed input. */
    fun parse(config: String?): JSONObject {
        // Empty and malformed input get a fresh object each time: they are
        // cheap, and a shared empty instance would be one stray put() away
        // from every unconfigured panel changing at once.
        if (config.isNullOrBlank()) return JSONObject()
        synchronized(cache) { cache[config] }?.let { return it }
        val parsed = try { JSONObject(config) } catch (_: Exception) { return JSONObject() }
        synchronized(cache) { cache[config] = parsed }
        return parsed
    }
}
