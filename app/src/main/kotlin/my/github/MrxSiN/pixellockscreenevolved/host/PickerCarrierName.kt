package my.github.MrxSiN.pixellockscreenevolved.host

import android.app.AlertDialog
import android.content.ContentResolver
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout

/** Wallpaper & style's Carrier name entry: a dialog to type the name the lock screen shows ([CarrierNameSetting]). */
internal object PickerCarrierName {

    const val TITLE = "Carrier name"
    private const val FROM_CARRIER = "From your carrier"
    private const val USE_CARRIER = "Use carrier's"
    private const val SAVE = "Save"
    private const val SIDE_DP = 20f

    /** What the Lock screen list says of the carrier text. */
    fun summary(resolver: ContentResolver): String = CarrierNameSetting.get(resolver) ?: FROM_CARRIER

    /** Asks for the name; [onChanged] runs once one is saved or the carrier's is gone back to. */
    fun edit(context: Context, onChanged: () -> Unit) {
        val resolver = context.contentResolver
        fun save(name: String?) {
            CarrierNameSetting.put(resolver, name)
            onChanged()
        }
        val input = EditText(context).apply {
            // The hint is also what TalkBack names the field by.
            hint = TITLE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(MAX_CARRIER_NAME_LENGTH))
            setText(CarrierNameSetting.get(resolver))
            setSelection(text.length)
        }
        val padded = FrameLayout(context).apply {
            val side = PickerRows.dp(context, SIDE_DP)
            setPadding(side, 0, side, 0)
            addView(input)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(TITLE)
            .setView(padded)
            .setPositiveButton(SAVE) { _, _ -> save(input.text.toString()) }
            .setNeutralButton(USE_CARRIER) { _, _ -> save(null) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        input.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            save(input.text.toString())
            dialog.dismiss()
            true
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        input.requestFocus()
        dialog.show()
    }
}
