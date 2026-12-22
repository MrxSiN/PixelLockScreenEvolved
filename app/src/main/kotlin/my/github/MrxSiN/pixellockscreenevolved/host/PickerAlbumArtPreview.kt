package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewOutlineProvider

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.core.AndroidLogger

/**
 * The Album art page's preview: SystemUI's own lock screen preview over the lock screen's own [NowPlayingBackdrop],
 * drawn at the screen's size and scaled into the card, so the full screen art looks as it will. SystemUI's preview
 * draws no media player, so the large player is drawn here in its likeness ([Player]). Wallpaper & style cannot read
 * what plays: the art is a made-up cover in the phone's own colours.
 */
@SuppressLint("ViewConstructor")
internal class PickerAlbumArtPreview(context: Context) : ScreenPreview(context, dozing = false) {

    private val art = sampleArt(context)
    private val backdrop = NowPlayingBackdrop(context, { AndroidLogger.warn("Album art preview failed", it) }, preview = true).apply {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, screenCorner)
        }
        clipToOutline = true
        previewArt(art)
    }
    private val player = Player()
    private val closers = mutableListOf<AutoCloseable>()

    init {
        // Under SystemUI's preview, the large player over the art.
        addView(backdrop, 0)
        addView(player, 1)
        contentDescription = DESCRIPTION
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        closers += NowPlayingArtControlsSetting.watch(context.contentResolver) {
            player.largeControls = it
            player.invalidate()
        }
        closers += NowPlayingArtStyleSetting.observe(context.contentResolver) {
            val large = NowPlayingArtStyleSetting.get(context.contentResolver).largePlayer
            player.visibility = if (large) VISIBLE else GONE
            // As on the lock screen, where the clock goes small while media plays, so it stands clear of the player.
            smallClock = large
        }
    }

    override fun onDetachedFromWindow() {
        closers.forEach { runCatching(it::close) }
        closers.clear()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val width = MeasureSpec.makeMeasureSpec(screenWidth.toInt(), MeasureSpec.EXACTLY)
        val height = MeasureSpec.makeMeasureSpec(screenHeight.toInt(), MeasureSpec.EXACTLY)
        backdrop.measure(width, height)
        player.measure(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val scale = (bottom - top) / screenHeight
        for (screen in listOf(backdrop, player)) {
            screen.layout(0, 0, screenWidth.toInt(), screenHeight.toInt())
            screen.pivotX = 0f
            screen.pivotY = 0f
            screen.scaleX = scale
            screen.scaleY = scale
            screen.translationX = (right - left - screenWidth * scale) / 2f
        }
    }

    /** The large media player as the lock screen draws it: a square card filled with the art, its controls over it. */
    private inner class Player : View(context) {
        private val density = resources.displayMetrics.density
        private val card = RectF()
        private val shape = Path()
        private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        private val scrim = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val button = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(android.R.color.system_accent1_100) }
        private val glyph = PlayPauseGlyph().apply {
            setTint(context.getColor(android.R.color.system_accent1_900))
            show(playing = true, animate = false)
        }
        private val previous = SkipGlyph(-1).apply { setTint(Color.WHITE) }
        private val next = SkipGlyph(1).apply { setTint(Color.WHITE) }
        private val buttonShape = Path()
        private val radii = FloatArray(8)
        private val matrix = Matrix()
        private val pill = RectF()
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 5f * density
        }
        private val wave = Path()

        /** As [NowPlayingArtControlsSetting] has it: the large controls, or SystemUI's own. */
        var largeControls = true

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            val margin = MARGIN_DP * density
            val top = h * PLAYER_TOP
            card.set(margin, top, w - margin, minOf(top + w - 2 * margin, h * PLAYER_BOTTOM))
            val corner = CORNER_DP * density
            shape.rewind()
            shape.addRoundRect(card, corner, corner, Path.Direction.CW)
            val scale = max(card.width() / art.width, card.height() / art.height)
            matrix.setScale(scale, scale)
            matrix.postTranslate(card.left, card.top)
            artPaint.shader.setLocalMatrix(matrix)
            scrim.shader = LinearGradient(
                0f, card.top, 0f, card.bottom,
                intArrayOf(0x66000000, 0x22000000, 0xCC000000.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawPath(shape, artPaint)
            canvas.drawPath(shape, scrim)
            val pad = PAD_DP * density
            val line = LINE_DP * density
            if (largeControls) return drawLargeControls(canvas, pad, line)
            // The title and the artist, as two bars, the play button, and the seek bar's track.
            ink.alpha = 230
            pill.set(card.left + pad, card.bottom - pad * 4.2f, card.left + card.width() * 0.55f, card.bottom - pad * 4.2f + line)
            canvas.drawRoundRect(pill, line, line, ink)
            ink.alpha = 160
            pill.set(card.left + pad, card.bottom - pad * 3.2f, card.left + card.width() * 0.35f, card.bottom - pad * 3.2f + line * 0.8f)
            canvas.drawRoundRect(pill, line, line, ink)
            pill.set(card.right - pad - line * 6f, card.bottom - pad * 4.6f, card.right - pad, card.bottom - pad * 4.6f + line * 4f)
            canvas.drawRoundRect(pill, line * 2f, line * 2f, button)
            ink.alpha = 200
            pill.set(card.left + pad, card.bottom - pad * 1.4f, card.right - pad, card.bottom - pad * 1.4f + line * 0.4f)
            canvas.drawRoundRect(pill, line, line, ink)
        }

        /**
         * The title and the artist with two actions beside them, a wavy seek bar, and the playing cookie between the
         * halves of the split skip buttons.
         */
        private fun drawLargeControls(canvas: Canvas, pad: Float, line: Float) {
            val middle = card.centerX()
            val tier = LargePlayerLayout.TIERS.first()
            val row = card.bottom - pad - tier.play / 2 * density
            val seek = row - (tier.play / 2 + tier.seek / 2) * density
            val title = seek - pad * 2f
            ink.alpha = 230
            pill.set(card.left + pad, title - line * 1.4f, card.left + card.width() * 0.5f, title - line * 0.2f)
            canvas.drawRoundRect(pill, line, line, ink)
            ink.alpha = 160
            pill.set(card.left + pad, title + line * 0.4f, card.left + card.width() * 0.34f, title + line * 1.2f)
            canvas.drawRoundRect(pill, line, line, ink)
            for (i in 0..1) {
                val x = card.right - pad - (24f + i * 52f) * density
                ink.alpha = 51
                canvas.drawCircle(x, title, 20f * density, ink)
                ink.alpha = 220
                canvas.drawCircle(x, title, 7f * density, ink)
            }

            val played = card.left + card.width() * 0.45f
            wave.rewind()
            var x = card.left + pad
            wave.moveTo(x, seek)
            while (x < played) {
                x += 2f * density
                wave.lineTo(x, seek + 3f * density * sin((x - card.left - pad) / (28f * density) * 2 * PI.toFloat()))
            }
            track.alpha = 255
            canvas.drawPath(wave, track)
            track.alpha = 77
            canvas.drawLine(played + 10f * density, seek, card.right - pad, seek, track)
            canvas.drawLine(played + 3f * density, seek - 10f * density, played + 3f * density, seek + 10f * density, track.apply { alpha = 255 })
            ink.alpha = 255
            canvas.drawCircle(card.right - pad, seek, 2f * density, ink)

            val slots = LargePlayerLayout.row(card.width() / density - 2 * LargePlayerLayout.SIDE, tier, transport = true, extras = 0)
            val left = card.left + LargePlayerLayout.SIDE * density
            buttonShape.morphShape(
                middle, row, 0f, 0f, tier.play / 2 * density, PlayerShapes.DEPTH, turn = 0f, at = 1f,
            )
            canvas.drawPath(buttonShape, button)
            val half = (22f * density).toInt()
            glyph.setBounds(middle.toInt() - half, row.toInt() - half, middle.toInt() + half, row.toInt() + half)
            glyph.draw(canvas)
            for ((slot, skip) in listOf(slots.previous!! to previous, slots.next!! to next)) {
                val start = left + slot.left * density
                pill.set(start + 4f * density, row - (tier.skip / 2 - 4f) * density, start + (slot.width - 4f) * density, row + (tier.skip / 2 - 4f) * density)
                buttonShape.splitShape(pill, pill.height() / 2, 16f * density, skip === previous, radii)
                ink.alpha = 51
                canvas.drawPath(buttonShape, ink)
                val size = (16f * density).toInt()
                skip.setBounds(pill.centerX().toInt() - size, row.toInt() - size, pill.centerX().toInt() + size, row.toInt() + size)
                skip.draw(canvas)
            }
        }
    }

    private companion object {
        const val DESCRIPTION = "Album art preview"
        const val ART_PX = 640
        const val MARGIN_DP = 14f
        const val CORNER_DP = 28f
        const val PAD_DP = 20f
        const val LINE_DP = 12f

        /** Where the large player starts down the screen, under the clock and At a Glance. */
        const val PLAYER_TOP = 0.3f

        /** Where it ends at the most, clear of the lock icon, as [LockScreenLargePlayer] fits it on the lock screen. */
        const val PLAYER_BOTTOM = 0.69f

        /** A cover of the phone's own colours: a sun over a wavy horizon, on a deep gradient. */
        fun sampleArt(context: Context): Bitmap {
            val size = ART_PX.toFloat()
            val art = Bitmap.createBitmap(ART_PX, ART_PX, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(art)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(
                0f, 0f, size, size,
                context.getColor(android.R.color.system_accent2_800), context.getColor(android.R.color.system_accent1_500),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, size, size, paint)
            paint.shader = null
            paint.color = context.getColor(android.R.color.system_accent3_300)
            canvas.drawCircle(size * 0.62f, size * 0.4f, size * 0.22f, paint)
            val horizon = Path().apply {
                moveTo(0f, size)
                var x = 0f
                while (x <= size) {
                    lineTo(x, size * 0.68f + size * 0.03f * sin(2 * PI.toFloat() * x / (size / 3f)))
                    x += 4f
                }
                lineTo(size, size)
                close()
            }
            paint.color = context.getColor(android.R.color.system_accent1_900)
            canvas.drawPath(horizon, paint)
            return art
        }
    }
}
