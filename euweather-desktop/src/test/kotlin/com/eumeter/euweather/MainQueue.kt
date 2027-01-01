package com.eumeter.euweather

import kotlinx.coroutines.CoroutineDispatcher
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext

/**
 * A main thread for a drawn scene, as the apps have one. Without it a scene takes up its coroutines on whatever thread
 * they ended on, and a value worked out beside the screen ("Reading the years…") could be set in the middle of a frame
 * and never be drawn: half the pictures of Explore came out without the place's year. Call [turn] before each frame.
 */
internal class MainQueue : CoroutineDispatcher() {
    private val waiting = ConcurrentLinkedQueue<Runnable>()
    override fun dispatch(context: CoroutineContext, block: Runnable) { waiting.add(block) }
    fun turn() { while (true) (waiting.poll() ?: return).run() }
}
