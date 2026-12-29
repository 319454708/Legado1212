package io.legado.app.ui.widget.number

import android.content.Context
import android.widget.NumberPicker
import androidx.appcompat.app.AlertDialog
import io.legado.app.R
import io.legado.app.utils.applyTint
import io.legado.app.utils.hideSoftInput

class NumberPickerDialog(context: Context, private val isDecimalMode: Boolean = false) {
    private val builder = AlertDialog.Builder(context)
    private var numberPicker: NumberPicker? = null
    private var maxValue: Int? = null
    private var minValue: Int? = null
    private var value: Int? = null
    /** 为 null 时不改动 NumberPicker 默认行为（其它页面保持原样） */
    private var wrapSelectorWheel: Boolean? = null

    init {
        builder.setView(R.layout.dialog_number_picker)
    }

    fun setTitle(title: String): NumberPickerDialog {
        builder.setTitle(title)
        return this
    }

    fun setMaxValue(value: Int): NumberPickerDialog {
        maxValue = value
        return this
    }

    fun setMinValue(value: Int): NumberPickerDialog {
        minValue = value
        return this
    }

    fun setValue(value: Int): NumberPickerDialog {
        this.value = value
        return this
    }

    /**
     * 可选：是否允许滚轮首尾循环。不调用则保持系统默认（循环）。
     * 传 false 时滚到 1 / 上限即停，手输越界数字会被夹到范围内而不是绕回另一端。
     */
    fun setWrapSelectorWheel(wrap: Boolean): NumberPickerDialog {
        wrapSelectorWheel = wrap
        return this
    }

    fun setCustomButton(textId: Int, listener: (() -> Unit)?): NumberPickerDialog {
        builder.setNeutralButton(textId) { _, _ ->
            numberPicker?.let {
                it.clearFocus()
                it.hideSoftInput()
                listener?.invoke()
            }
        }
        return this
    }

    fun show(callBack: ((value: Int) -> Unit)?) {
        builder.setPositiveButton(R.string.ok) { _, _ ->
            numberPicker?.let { np ->
                np.clearFocus()
                np.hideSoftInput()
                callBack?.invoke(np.value)
            }
        }
        builder.setNegativeButton(R.string.cancel, null)
        val dialog = builder.show().applyTint()
        numberPicker = dialog.findViewById(R.id.number_picker)
        numberPicker?.let { np ->
            minValue?.let {
                np.minValue = it
            }
            maxValue?.let {
                np.maxValue = it
            }
            wrapSelectorWheel?.let {
                np.wrapSelectorWheel = it
            }
            value?.let {
                np.value = it
            }
            if (isDecimalMode) {
                np.displayedValues = Array(maxValue!! - minValue!! + 1) { i ->
                    ((minValue!! + i) / 10.0).toString()
                }
            }
        }
    }
}