package my.github.MrxSiN.pixellockscreenevolved.host

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedDispatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toolbar

/**
 * A page of this module's options, opened from Wallpaper & style's Lock screen
 * list, the way the picker opens a page of its own: over the whole screen,
 * under the picker's own toolbar with its back button, and closed by it or by
 * going back. Its [content] is laid out as the picker lays out its option list.
 *
 * It opens and closes with Android 17 Settings' shared X axis motion, the
 * picker (or the page it opened from, [subpage]) sliding away under it ([SharedAxisTransition]), and a back gesture
 * previews the close as predictive back does.
 *
 * [onClosed] runs once the page is gone, for whatever it opened to follow.
 */
/** The activity [context] belongs to, however many wrappers it is inside. */
internal fun activityOf(context: Context): Activity? =
    generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }

internal class PickerPage(
    context: Context,
    private val rows: PickerRows,
    title: String,
    private val onClosed: () -> Unit = {},
    /** The page this one opens from, which slides away under it; the picker itself where null. */
    parent: PickerPage? = null,
) {

    private val dialog = Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
    private val closers = mutableListOf<AutoCloseable>()
    private val root: LinearLayout
    private val body = android.widget.FrameLayout(context)
    private val scroll = ScrollView(context)
    private var bar: Toolbar? = null
    private val transition: SharedAxisTransition
    private var closing = false

    /** Where the page's groups go, one under the other. */
    val content: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // Sections fold away and back, and options come and go with their feature, smoothly.
        layoutTransition = android.animation.LayoutTransition()
        val padding = runCatching {
            context.resources.getDimensionPixelSize(PickerRows.resource(context, "dimen", "customization_option_container_horizontal_padding"))
        }.getOrDefault(PickerRows.dp(context, FALLBACK_PADDING_DP))
        setPadding(padding, 0, padding, PickerRows.dp(context, BOTTOM_PADDING_DP))
    }

    init {
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(toolbar(context, title))
            scroll.addView(content)
            body.addView(scroll)
            addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                WindowInsets.CONSUMED
            }
        }
        val activity = activityOf(context)
        // The picker's own page colour until the previewed theme's arrives, so the page is never see-through.
        activity?.window?.decorView?.background?.constantState?.newDrawable()?.let { root.background = it }
        rows.paint(root, "colorSurfaceContainer", root::setBackgroundColor)
        dialog.setContentView(root)
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setDecorFitsSystemWindows(false)
            // The page moves itself; its window stays still and clear, so the picker shows through as it goes.
            setWindowAnimations(0)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        val under = parent?.root ?: activity?.findViewById<View>(android.R.id.content)
        transition = SharedAxisTransition(root, under)
        // Where the picker has predictive back the gesture previews the close; where it has not, going back
        // arrives as the back key, which would otherwise dismiss the page at once, without its motion.
        dialog.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, BackGesture())
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) close()
            true
        }
        dialog.setOnDismissListener {
            under?.apply {
                translationX = 0f
                alpha = 1f
            }
            closers.forEach { runCatching { it.close() } }
            closers.clear()
            onClosed()
        }
    }

    /** A titled group of single choices, one row each, [onChosen] hearing the one tapped, in a section of its own ([section]). */
    fun <T> choices(
        title: String,
        entries: List<T>,
        titleOf: (T) -> String,
        descriptionOf: (T) -> String,
        onChosen: (T) -> Unit,
    ): Choices<T> {
        val group = rows.group(content.context)
        val radios = entries.mapNotNull { entry ->
            val row = rows.row(group, titleOf(entry), descriptionOf(entry)) ?: return@mapNotNull null
            group.addView(row.view)
            entry to rows.radioAtEnd(row, false) { onChosen(entry) }
        }
        rows.shape(group)
        return Choices(section(title, group), radios)
    }

    class Choices<T>(val section: Section, private val radios: List<Pair<T, android.widget.RadioButton>>) {
        fun render(chosen: T, visibility: Int) {
            section.shown = visibility == View.VISIBLE
            radios.forEach { (entry, radio) -> radio.isChecked = entry == chosen }
        }
    }

    /** A section of the page: its [title] as a heading, as Material's lists head a group, over the [body] under it. Added to [content]. */
    fun section(title: String, vararg body: View): Section {
        val heading = rows.sectionTitle(content.context, title).apply {
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.isHeading = true
                }
            }
        }
        content.addView(heading)
        body.forEach(content::addView)
        return Section(listOf(heading) + body)
    }

    /** A section's heading and the views under it, shown or gone as a whole ([shown]), such as while its feature is off. */
    class Section(private val views: List<View>) {
        var shown = true
            set(value) {
                field = value
                views.forEach { it.visibility = if (value) View.VISIBLE else View.GONE }
            }
    }

    /**
     * Ends the page with a row that puts the [settings] of its feature, named [feature], back to how they
     * first were, once asked; the feature's own switch is not among them, so it stays as it is.
     */
    fun resetRow(feature: String, settings: List<SecureIntSetting>) {
        val context = content.context
        val group = rows.group(context)
        val row = rows.row(group, RESET_TITLE, "Put every $feature option back to its default") ?: return
        group.addView(row.view)
        rows.shape(group)
        content.addView(group, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = PickerRows.dp(context, RESET_TOP_DP)
        })
        row.view.setOnClickListener {
            android.app.AlertDialog.Builder(context)
                .setTitle("Reset $feature?")
                .setMessage("Every $feature option goes back to its default. Whether $feature is on stays as it is.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(RESET_CONFIRM) { _, _ -> settings.forEach { it.clear(context.contentResolver) } }
                .show()
        }
    }

    /** Going back, by gesture or button: previews the close as the gesture moves, and closes when it is let go. */
    private inner class BackGesture : OnBackAnimationCallback {
        override fun onBackStarted(event: BackEvent) = onBackProgressed(event)

        override fun onBackProgressed(event: BackEvent) {
            if (!closing) transition.follow(event.progress, event.swipeEdge == BackEvent.EDGE_LEFT)
        }

        override fun onBackCancelled() {
            if (!closing) transition.settle()
        }

        override fun onBackInvoked() = close()
    }

    /** Closes the page with its motion, then lets it go. */
    fun close() {
        if (closing) return
        closing = true
        transition.close { dialog.dismiss() }
    }

    /** Puts [view] at the end of the toolbar, as a page's one action; false where there is no toolbar to hold it. */
    fun action(view: View): Boolean {
        val toolbar = bar ?: return false
        toolbar.addView(view, Toolbar.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL).apply {
            marginEnd = PickerRows.dp(view.context, FALLBACK_PADDING_DP)
        })
        return true
    }

    /**
     * Pins [preview] under the toolbar, [height] tall (by default as tall as Wallpaper & style's own previews,
     * [previewHeight]), with [beside] at its end where it can show more than one thing ([PickerSegmented]); over the
     * scrolling [content], which starts under it. A screen-shaped preview is centred, with [beside] in the room to
     * its right; a wide one gives [beside] the room it needs. Where [collapsing], it shrinks as the content scrolls up
     * ([CollapsingHeader]), as Wallpaper & style shrinks its own previews, and grows again as it scrolls back; a
     * preview already small stays as it is.
     */
    fun pinPreview(preview: View, beside: View? = null, height: Int = previewHeight(content.context), collapsing: Boolean = true) {
        val context = content.context
        val gap = PickerRows.dp(context, PREVIEW_GAP_DP)
        // Lined up with the rows under it, as a preview as wide as the page is.
        val side = content.paddingLeft
        val holder = if (preview is ScreenPreview || beside == null) {
            android.widget.FrameLayout(context).apply {
                setPadding(side, 0, side, gap)
                addView(preview, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, height, android.view.Gravity.CENTER_HORIZONTAL))
                beside?.let { addView(it, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL)) }
            }
        } else {
            LinearLayout(context).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(side, 0, side, gap)
                addView(preview, LinearLayout.LayoutParams(0, height, 1f))
                addView(beside, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = gap })
            }
        }
        val full = height + gap
        val header = CollapsingHeader(context, holder, preview, beside, gap, full)
        rows.paint(header, "colorSurfaceContainer", header::setBackgroundColor)
        body.addView(header, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, full))
        content.setPadding(content.paddingLeft, content.paddingTop + full, content.paddingRight, content.paddingBottom)
        // A live preview redraws the whole page each frame: 60 a second is smooth enough for it and halves that, but
        // its vote holds the page there, a finger's drag included, so it asks for the full rate while the page moves.
        preview.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_NORMAL
        val settled = Runnable { preview.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_NORMAL }
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            if (collapsing) header.collapse(y)
            preview.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
            preview.removeCallbacks(settled)
            preview.postDelayed(settled, SCROLL_SETTLE_MS)
        }
    }

    /** Opens a page of this page's own, titled [title], over it: it slides away under the new one, as the picker does under this. */
    fun subpage(title: String, onClosed: () -> Unit = {}): PickerPage = PickerPage(content.context, rows, title, onClosed, parent = this)

    /** Keeps [handle], such as a settings observer, open while the page is, and closes it with the page. */
    fun keep(handle: AutoCloseable) {
        (handle as? SettingObservation)?.ownedByPage = true
        closers += handle
    }

    fun show() {
        root.alpha = 0f
        dialog.show()
        // Opened once laid out, when the page has the width it slides by.
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                transition.open()
                // From now on, not while the page is built: sections and rows shown or hidden then glide rather than snap.
                rows.animateChanges(content)
                for (i in 0 until content.childCount) (content.getChildAt(i) as? LinearLayout)?.let(rows::animateChanges)
                return true
            }
        })
    }

    /**
     * The picker's own toolbar, titled [title], its back button closing the
     * page and its Apply button hidden: this page's options apply as they change.
     */
    private fun toolbar(context: Context, title: String): View {
        val bar = runCatching {
            LayoutInflater.from(context).inflate(PickerRows.resource(context, "layout", "customization_picker2_toolbar"), null, false)
        }.getOrNull() ?: return TextView(context).apply {
            text = title
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Large)
            val padding = PickerRows.dp(context, FALLBACK_PADDING_DP)
            setPadding(padding, padding, padding, padding)
            setOnClickListener { close() }
        }
        fun <T : View> find(name: String): T? = bar.findViewById(PickerRows.resource(context, "id", name))
        find<View>("apply_button")?.visibility = View.GONE
        find<View>("nav_button")?.let { back ->
            // The toolbar closes the picker with a cross; a page within it goes back, as the picker's own pages do.
            runCatching { setIcon(back, context.getDrawable(PickerRows.resource(context, "drawable", "ic_arrow_back_24dp"))) }
            runCatching { back.contentDescription = context.getString(PickerRows.resource(context, "string", "bottom_action_bar_back")) }
            back.setOnClickListener { close() }
        }
        find<Toolbar>("toolbar")?.let { toolbar ->
            this.bar = toolbar
            toolbar.title = title
            rows.paint(toolbar, "colorOnSurface", toolbar::setTitleTextColor)
        }
        return bar
    }

    /**
     * Gives the picker's `MaterialButton` [icon]. Its setters are shrunk away, so the icon is put in its
     * field and the button told to show it again, which tints and places it as the button always does.
     */
    private fun setIcon(button: View, icon: android.graphics.drawable.Drawable?) {
        val type = generateSequence(button.javaClass as Class<*>?) { it.superclass }
            .firstOrNull { type -> type.declaredFields.any { it.name == "icon" } } ?: return
        type.getDeclaredField("icon").apply { isAccessible = true }.set(button, icon?.mutate())
        type.getDeclaredMethod("updateIcon", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(button, true)
    }

    companion object {
        /** How long after the page last moved its live preview goes back to 60 a second. */
        const val SCROLL_SETTLE_MS = 300L

        /** A screen preview's height as a share of the screen's: as tall as Wallpaper & style's own previews. */
        private const val PREVIEW_SHARE = 0.5f
        private const val PREVIEW_GAP_DP = 12f

        /** How tall a pinned screen preview stands ([pinPreview]). */
        fun previewHeight(context: Context): Int {
            val screen = context.resources.displayMetrics
            return (maxOf(screen.widthPixels, screen.heightPixels) * PREVIEW_SHARE).toInt()
        }

        /** How wide what stands beside a pinned screen preview may be ([pinPreview]). */
        fun besideWidth(context: Context): Int {
            val screen = context.resources.displayMetrics
            val previewWidth = previewHeight(context) * minOf(screen.widthPixels, screen.heightPixels) / maxOf(screen.widthPixels, screen.heightPixels)
            return (screen.widthPixels - previewWidth) / 2 - 2 * PickerRows.dp(context, PREVIEW_GAP_DP)
        }

        private const val FALLBACK_PADDING_DP = 16f
        private const val RESET_TOP_DP = 24f
        private const val RESET_TITLE = "Reset to defaults"
        private const val RESET_CONFIRM = "Reset"
        private const val BOTTOM_PADDING_DP = 24f
    }
}
