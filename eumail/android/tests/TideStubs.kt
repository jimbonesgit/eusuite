// eumail: the few Compose names EuTide.kt and the layer's EumailTide.kt use, as plain Kotlin, so tide_test.sh can
// compile both on this computer without Android or Gradle. Color keeps Compose's own sRGB rule: each channel is held
// as 8 bits, rounded the way androidx.compose.ui.graphics.Color(red, green, blue, alpha) rounds.

package androidx.compose.ui.graphics

class Color internal constructor(val argb: Int) {
    val alpha: Float get() = ((argb ushr 24) and 0xff) / 255f
    val red: Float get() = ((argb ushr 16) and 0xff) / 255f
    val green: Float get() = ((argb ushr 8) and 0xff) / 255f
    val blue: Float get() = (argb and 0xff) / 255f
    override fun equals(other: Any?) = other is Color && other.argb == argb
    override fun hashCode() = argb
    override fun toString() = "#%06X".format(argb and 0xffffff)

    companion object {
        val Black = Color(0xFF000000.toInt())
        val White = Color(0xFFFFFFFF.toInt())
    }
}

fun Color(red: Float, green: Float, blue: Float, alpha: Float = 1f): Color {
    require(red in 0f..1f && green in 0f..1f && blue in 0f..1f && alpha in 0f..1f) { "out of range" }
    fun q(v: Float) = (v * 255.0f + 0.5f).toInt()
    return Color((q(alpha) shl 24) or (q(red) shl 16) or (q(green) shl 8) or q(blue))
}

fun Color(color: Long): Color = Color(color.toInt())
