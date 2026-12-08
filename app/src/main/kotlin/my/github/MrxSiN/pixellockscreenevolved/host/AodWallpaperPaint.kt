package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.util.TypedValue

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * How the always-on display draws the lock screen photo: dimmed, in greys, as
 * sparse dots, as thin lines along its edges, or as a halftone print
 * ([AodWallpaperStyle]), at the brightness chosen ([AodBrightness]), whole or
 * only its subject, through one GPU shader. Colour is blurred as well, as Pixels
 * with their own always-on wallpaper draw it ([StockAodWallpaper]).
 *
 * On the way into the always-on display and out of it ([draw]'s progress), dots
 * start as the photo itself, discs wide enough to tile it in its own colours,
 * and shrink to their resting width and grey cell by cell, the middle of the
 * screen first; lines draw themselves out of the dimmed photo the same way;
 * waking plays it back.
 *
 * An always-on display lights the same pixels for hours, so everything moves a
 * little each minute ([burnInShift]): the photo drifts within a few pixels, and
 * the dots' grid steps through its cell, so no pixel stays lit.
 */
internal class AodWallpaperPaint(private val resources: Resources) {

    private val shader = RuntimeShader(SHADER)
    private val whole = Paint().apply { shader = this@AodWallpaperPaint.shader }
    private var cell = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, AodDotDensity.cellDp(AodDotDensity.default), resources.displayMetrics)

    /** A dot's cell, in dp ([AodDotDensity]). */
    var cellDp: Float = AodDotDensity.cellDp(AodDotDensity.default)
        set(value) {
            if (field == value) return
            field = value
            cell = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)
        }
    private val drift = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, DRIFT_DP, resources.displayMetrics)
    private val texel = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, EDGE_DP, resources.displayMetrics)
    private val blur = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, BLUR_DP, resources.displayMetrics).let { radius ->
        RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
    }
    private val blurred = RenderNode("AodWallpaperBlur").apply { setRenderEffect(blur) }

    private var shownPicture: Bitmap? = null
    private var shownSubject: Bitmap? = null
    private var shownPlaced: WallpaperPlacement.Placed? = null
    private var photoShader: Shader = NOTHING
    private var subjectShader: Shader = NOTHING

    /** The minute everything is placed for; a drawing made in an earlier one no longer matches. */
    fun minute(): Long = System.currentTimeMillis() / MS_PER_MINUTE

    /**
     * Draws [look], [placed] over [width] by [height] of [canvas], over whatever [canvas] already holds,
     * [progress] of the way into the always-on display (1 there).
     */
    fun draw(canvas: Canvas, look: AodWallpaperLook, width: Int, height: Int, placed: WallpaperPlacement.Placed, progress: Float = 1f) {
        shader.setFloatUniform("progress", progress.coerceIn(0f, 1f))
        shader.setFloatUniform("origin", width / 2f, height / 2f)
        shader.setFloatUniform("leadScale", LEAD / (hypot(width / 2f, height / 2f) + 1f))
        paint(canvas, look, width, height, placed, whole)
    }

    /**
     * Draws [photo], any shader over [width] by [height] of [canvas], as the always-on display draws it in [style]
     * at [brightness], [progress] of the way in from the photo (1 at rest), keeping [subjectAmount] of only
     * [subject] where there is one: for Wallpaper & style's previews, drawn at the size it will be on the
     * always-on display.
     */
    fun preview(
        canvas: Canvas, photo: Shader, width: Float, height: Float, style: AodWallpaperStyle, brightness: Float,
        progress: Float = 1f, subject: Shader? = null, subjectAmount: Float = 0f,
    ) {
        shader.setInputShader("photo", photo)
        shader.setInputShader("subject", subject ?: NOTHING)
        shader.setFloatUniform("hasSubject", if (subject == null) 0f else subjectAmount.coerceIn(0f, 1f))
        shader.setFloatUniform("shift", 0f, 0f)
        shader.setFloatUniform("brightness", brightness)
        shader.setFloatUniform("style", style.value.toFloat())
        shader.setFloatUniform("cell", cell)
        shader.setFloatUniform("texel", texel)
        shader.setFloatUniform("progress", progress.coerceIn(0f, 1f))
        shader.setFloatUniform("origin", width / 2f, height / 2f)
        shader.setFloatUniform("leadScale", LEAD / (hypot(width / 2f, height / 2f) + 1f))
        fill(canvas, width, height, style)
    }

    private fun paint(canvas: Canvas, look: AodWallpaperLook, width: Int, height: Int, placed: WallpaperPlacement.Placed, paint: Paint) {
        // Placed anew only when the photo, the subject or the placement changes, not on every frame of the way in.
        val subject = look.subject
        if (look.picture !== shownPicture || subject !== shownSubject || placed !== shownPlaced) {
            shownPicture = look.picture
            shownSubject = subject
            shownPlaced = placed
            photoShader = placedShader(look.picture, placed)
            subjectShader = if (subject != null) placedShader(subject, placed) else NOTHING
        }
        shader.setInputShader("photo", photoShader)
        shader.setInputShader("subject", subjectShader)
        shader.setFloatUniform("hasSubject", if (subject != null) 1f else 0f)
        val (shiftX, shiftY) = burnInShift(minute(), look.style)
        shader.setFloatUniform("shift", shiftX, shiftY)
        shader.setFloatUniform("brightness", look.brightness)
        shader.setFloatUniform("style", look.style.value.toFloat())
        shader.setFloatUniform("cell", cell)
        shader.setFloatUniform("texel", texel)
        fill(canvas, width.toFloat(), height.toFloat(), look.style, paint)
    }

    /** Fills [width] by [height] with the shader as set, through a blur for [style] Colour where [canvas] is on the GPU. */
    private fun fill(canvas: Canvas, width: Float, height: Float, style: AodWallpaperStyle, paint: Paint = whole) {
        if (style != AodWallpaperStyle.COLOUR || !canvas.isHardwareAccelerated) {
            canvas.drawRect(0f, 0f, width, height, paint)
            return
        }
        blurred.setPosition(0, 0, width.roundToInt(), height.roundToInt())
        blurred.beginRecording().drawRect(0f, 0f, width, height, paint)
        blurred.endRecording()
        canvas.drawRenderNode(blurred)
    }

    /** [picture], of the whole surface at any size, placed on the screen as the wallpaper is. */
    private fun placedShader(picture: Bitmap, placed: WallpaperPlacement.Placed): Shader {
        // The picture's pixels onto the screen's: stretched to the surface, then placed as the wallpaper is.
        val placing = Matrix()
        placing.setScale(placed.width / picture.width, placed.height / picture.height)
        placing.postTranslate(placed.left, placed.top)
        placing.postScale(placed.scale, placed.scale, placed.pivotX, placed.pivotY)
        return BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(placing) }
    }

    /**
     * How far everything is moved in [minute], so no pixel is lit for long. Dots
     * step their grid through a cell, a different pixel each minute, in two
     * directions at different rates; the photo drifts around a small circle.
     */
    private fun burnInShift(minute: Long, style: AodWallpaperStyle): Pair<Float, Float> =
        if (style.dotted) {
            val steps = cell.roundToInt().coerceAtLeast(1)
            ((minute * DOT_STEP_X) % steps).toFloat() to ((minute * DOT_STEP_Y) % steps).toFloat()
        } else {
            val turn = minute * DRIFT_RADIANS_PER_MINUTE
            (drift * cos(turn)).roundToInt().toFloat() to (drift * sin(turn * DRIFT_Y_RATE)).roundToInt().toFloat()
        }

    private companion object {
        /** Stands in for the subject where there is none; the shader ignores it. */
        val NOTHING: Shader = BitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)

        const val MS_PER_MINUTE = 60_000L

        /** How far apart the outline's edge detector samples the photo, in dp: about the width of its lines. */
        const val EDGE_DP = 0.75f

        /** How widely Colour is blurred, in dp of the phone's screen: as a Pixel 11 Pro's own always-on wallpaper looks. */
        const val BLUR_DP = 20f

        /** How far behind the middle of the screen its corners turn from photo to dots, as a share of the way. */
        const val LEAD = 0.4f

        /** Pixels the dot grid steps across and down each minute; prime to the cell, so every offset comes round. */
        const val DOT_STEP_X = 7
        const val DOT_STEP_Y = 4

        /** Farthest the photo drifts from its place, and how fast. */
        const val DRIFT_DP = 3f
        const val DRIFT_RADIANS_PER_MINUTE = 0.4
        const val DRIFT_Y_RATE = 1.3

        /**
         * Every style of the always-on wallpaper. The photo's colours are multiplied
         * by the brightness, or made grey first; dots sample the photo at each cell's
         * middle and light a disc there that grows with the photo's lightness and with
         * the brightness, which they spend on width rather than on grey, and that
         * lights nothing at all where it would be narrower than a pixel.
         */
        val SHADER = """
            uniform shader photo;
            uniform shader subject;
            uniform float hasSubject;
            uniform float brightness;
            uniform float style;
            uniform float cell;
            uniform float texel;
            uniform float2 shift;
            uniform float progress;
            uniform float2 origin;
            uniform float leadScale;

            half lightness(half3 c) { return dot(c, half3(0.2126, 0.7152, 0.0722)); }

            // How much of the photo is kept at p: only its subject where one was found and asked for, hasSubject
            // being how far (0 to 1), so a preview can ease between the two.
            float kept(float2 p) { return mix(1.0, float(subject.eval(p).a), hasSubject); }

            // How far the point at c has gone from the photo to its resting look: the middle of the screen
            // leads, the corners follow within the last part of the way.
            float wayAt(float2 c) {
                float lead = distance(c, origin) * leadScale;
                return smoothstep(0.0, 1.0, clamp((progress - lead) / 0.6, 0.0, 1.0));
            }

            // A disc of radius r round c, lit in colour, as seen from at; t how far it has come to rest. A dot
            // narrower than a pixel lights nothing. Without this the half pixel every disc covers at its own
            // middle is lit wherever the photo is, so a grid showed over the whole screen. At rest that cut is
            // sharp. On the way in or out a dot fades as it narrows instead, since one blinking off at half a
            // pixel, and back on the next frame, twinkled.
            half4 disc(float2 at, float2 c, float r, half3 colour, float t) {
                if (r < 0.5 && t >= 1.0) return half4(0.0, 0.0, 0.0, 1.0);
                half lit = half(clamp(r - distance(at, c) + 0.5, 0.0, 1.0) * smoothstep(0.0, 0.5, r));
                return half4(lit * colour, 1.0);
            }

            // Sparse grey dots. Contrast is stretched and the dot's width follows lightness, so its area follows
            // its square: mid-greys give small dots and dark parts none. Dots are lit nearly as brightly as the
            // clock beside them, a little under it so the two still tell apart: the always-on display holds greys
            // unsteadily and dimmed dots flickered. The brightness is spent on their width instead, by its square
            // root, so the light asked for and the power drawn are the same.
            half4 dots(float2 at) {
                float2 centre = (floor((at - shift) / cell) + 0.5) * cell + shift;
                half3 colour = photo.eval(centre).rgb;
                float light = smoothstep(0.3, 0.95, float(lightness(colour))) * kept(centre);
                float t = wayAt(centre);
                float resting = light * cell * 0.36 * sqrt(brightness);
                // On the way, a disc wide enough to tile its cell, in the photo's own colour, shrinks to it.
                return disc(at, centre, mix(cell * 0.75, resting, t), mix(colour, half3(0.8), half(t)), t);
            }

            // A print's halftone: a grid turned 45 degrees, finer than the dots', each dot in the photo's own
            // colour made vivid (lit nearly fully, for the same reason as the dots) and as wide as its light.
            half4 halftone(float2 at) {
                float h = cell * 0.7;
                float2 q = at - shift;
                float2 turned = float2(q.x - q.y, q.x + q.y) * 0.70710678;
                float2 cellMiddle = (floor(turned / h) + 0.5) * h;
                float2 centre = float2(cellMiddle.x + cellMiddle.y, cellMiddle.y - cellMiddle.x) * 0.70710678 + shift;
                half3 colour = photo.eval(centre).rgb;
                // Contrast is stretched as for the dots, so the dark parts of the photo light nothing.
                float light = smoothstep(0.1, 0.85, float(lightness(colour))) * kept(centre);
                float t = wayAt(centre);
                float resting = min(h * 0.6, h * 0.7 * light * sqrt(brightness) * 2.0);
                half top = max(max(colour.r, colour.g), max(colour.b, 0.001));
                half3 vivid = colour / top * 0.85;
                return disc(at, centre, mix(h * 0.75, resting, t), mix(colour, vivid, half(t)), t);
            }

            // The photo's edges as thin grey lines (a Sobel filter on its lightness); the brighter it is asked
            // to be, the fainter the edges it still draws. On the way it draws itself out of the dimmed photo.
            half4 outline(float2 at) {
                float2 p = at - shift;
                float d = texel;
                float a = float(lightness(photo.eval(p + float2(-d, -d)).rgb));
                float b = float(lightness(photo.eval(p + float2(0.0, -d)).rgb));
                float c = float(lightness(photo.eval(p + float2(d, -d)).rgb));
                float l = float(lightness(photo.eval(p + float2(-d, 0.0)).rgb));
                float r = float(lightness(photo.eval(p + float2(d, 0.0)).rgb));
                float e = float(lightness(photo.eval(p + float2(-d, d)).rgb));
                float f = float(lightness(photo.eval(p + float2(0.0, d)).rgb));
                float g = float(lightness(photo.eval(p + float2(d, d)).rgb));
                float gx = (c + 2.0 * r + g) - (a + 2.0 * l + e);
                float gy = (e + 2.0 * f + g) - (a + 2.0 * b + c);
                float threshold = mix(0.55, 0.18, clamp((brightness - 0.1) / 0.4, 0.0, 1.0));
                float keep = kept(p);
                float line = smoothstep(threshold, threshold * 1.6, length(float2(gx, gy))) * keep;
                float t = wayAt(at);
                half3 dimmed = photo.eval(p).rgb * half(brightness * keep);
                return half4(mix(dimmed, half3(0.8) * half(line), half(t)), 1.0);
            }

            half4 main(float2 at) {
                if (style > 4.5) return halftone(at);
                if (style > 3.5) return outline(at);
                if (style > 2.5) return dots(at);
                half3 c = photo.eval(at - shift).rgb;
                if (style > 1.5) c = half3(lightness(c));
                // Colour is blurred, which spreads its light thin: it keeps 2.5 times as much, about as bright as a
                // Pixel's own (measured against one on a Pixel 11 Pro).
                else c *= 2.5;
                return half4(c * half(brightness * kept(at - shift)), 1.0);
            }
        """.trimIndent()
    }
}

/**
 * What the always-on wallpaper shows: the [picture] of the photo stretched to [surface], in [style] at
 * [brightness], and only the photo's [subject] where one is to be drawn alone (a cut-out of the same surface).
 */
internal data class AodWallpaperLook(
    val picture: Bitmap,
    val surface: WallpaperPlacement.Size,
    val style: AodWallpaperStyle,
    val subject: Bitmap?,
    val brightness: Float,
)
