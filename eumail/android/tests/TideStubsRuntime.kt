// eumail: Compose's runtime and Material 3 names used by EuTide.kt / EumailTide.kt, as plain Kotlin (tide_test.sh).
// Only what a compile needs: nothing here is called by the checks but the state holder.

@file:Suppress("unused")

package androidx.compose.runtime

import kotlin.reflect.KProperty

annotation class Composable
annotation class Immutable

interface State<T> { val value: T }
interface MutableState<T> : State<T> { override var value: T }
interface ProduceStateScope<T> : MutableState<T>

private class Holder<T>(override var value: T) : ProduceStateScope<T>

fun <T> mutableStateOf(value: T): MutableState<T> = Holder(value)
operator fun <T> State<T>.getValue(thisRef: Any?, property: KProperty<*>): T = value
operator fun <T> MutableState<T>.setValue(thisRef: Any?, property: KProperty<*>, value: T) { this.value = value }
fun <T> produceState(initialValue: T, producer: suspend ProduceStateScope<T>.() -> Unit): State<T> = Holder(initialValue)
inline fun <T> remember(key1: Any?, key2: Any?, key3: Any?, calculation: () -> T): T = calculation()
