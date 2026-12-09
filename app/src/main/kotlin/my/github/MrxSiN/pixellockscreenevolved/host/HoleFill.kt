package my.github.MrxSiN.pixellockscreenevolved.host

/**
 * The photo with its nearer layers taken out and the gaps filled from what is around them, for what shows
 * where a layer has moved off its place ([ParallaxWallpaper]). Push-pull: the known pixels are averaged
 * into ever coarser levels, then each level's gaps are filled from the one above it, so a gap takes on
 * the colours at its edge, softly, however wide it is. Kept free of Android so it can be unit tested.
 */
internal object HoleFill {

    /**
     * [pixels], `ARGB` [width] by [height], where [known] (0 to 255 per pixel) says how much each one is
     * the background's own, with the rest filled in; opaque. [pixels] is left as it was.
     */
    fun fill(pixels: IntArray, known: IntArray, width: Int, height: Int): IntArray {
        require(pixels.size == width * height && known.size == pixels.size) { "pixels and known must be width × height" }
        val levels = ArrayList<Level>()
        var level = Level(width, height).apply {
            for (i in pixels.indices) {
                val w = known[i] / 255f
                weight[i] = w
                r[i] = ((pixels[i] shr 16) and 0xff) * w
                g[i] = ((pixels[i] shr 8) and 0xff) * w
                b[i] = (pixels[i] and 0xff) * w
            }
        }
        levels += level
        while (level.width > 1 || level.height > 1) {
            level = level.down()
            levels += level
        }
        // Weighted sums become colours, each level at most fully known.
        levels.forEach(Level::normalise)
        for (l in levels.size - 2 downTo 0) levels[l].pullFrom(levels[l + 1])
        val top = levels[0]
        return IntArray(pixels.size) { i ->
            (0xff shl 24) or (channel(top.r[i]) shl 16) or (channel(top.g[i]) shl 8) or channel(top.b[i])
        }
    }

    private fun channel(value: Float): Int = (value + 0.5f).toInt().coerceIn(0, 255)

    private class Level(val width: Int, val height: Int) {
        val r = FloatArray(width * height)
        val g = FloatArray(width * height)
        val b = FloatArray(width * height)
        val weight = FloatArray(width * height)

        /** The next level, half as wide and high, each cell the sum of the up to four under it. */
        fun down(): Level {
            val next = Level((width + 1) / 2, (height + 1) / 2)
            for (y in 0 until height) for (x in 0 until width) {
                val from = y * width + x
                val to = (y / 2) * next.width + x / 2
                next.r[to] += r[from]
                next.g[to] += g[from]
                next.b[to] += b[from]
                next.weight[to] += weight[from]
            }
            return next
        }

        /** Weighted sums to colours, weights capped at fully known; a level that is still sums only knows its sums. */
        fun normalise() {
            for (i in weight.indices) {
                val w = weight[i]
                if (w > 0f) {
                    r[i] /= w
                    g[i] /= w
                    b[i] /= w
                }
                weight[i] = minOf(1f, w)
            }
        }

        /** Fills what this level does not know from [coarser], as far as it does not. */
        fun pullFrom(coarser: Level) {
            for (y in 0 until height) for (x in 0 until width) {
                val i = y * width + x
                val c = (y / 2) * coarser.width + x / 2
                val w = weight[i]
                r[i] = r[i] * w + coarser.r[c] * (1f - w)
                g[i] = g[i] * w + coarser.g[c] * (1f - w)
                b[i] = b[i] * w + coarser.b[c] * (1f - w)
                weight[i] = 1f
            }
        }
    }
}
