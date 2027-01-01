@file:OptIn(InternalCoroutinesApi::class)

package kotlinx.coroutines.test.internal

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.internal.MainDispatcherFactory
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext

/** One thread stands in for Android's main thread. The name is the one kotlinx.coroutines looks for where there is an android.jar and no phone. */
@Suppress("unused")
class TestMainDispatcherFactory : MainDispatcherFactory {
    override val loadPriority: Int get() = Int.MAX_VALUE
    override fun createDispatcher(allFactories: List<MainDispatcherFactory>): MainCoroutineDispatcher = OneThread(false)
}

private val thread = Executors.newSingleThreadExecutor { Thread(it, "test-main").apply { isDaemon = true } }

private class OneThread(private val now: Boolean) : MainCoroutineDispatcher() {
    override val immediate: MainCoroutineDispatcher = if (now) this else OneThread(true)
    override fun isDispatchNeeded(context: CoroutineContext) = !now || Thread.currentThread().name != "test-main"
    override fun dispatch(context: CoroutineContext, block: Runnable) = thread.execute(block)
    override fun limitedParallelism(parallelism: Int, name: String?): CoroutineDispatcher = this
}
