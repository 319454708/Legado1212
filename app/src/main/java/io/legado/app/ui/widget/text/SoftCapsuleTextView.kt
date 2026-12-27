package io.legado.app.ui.widget.text

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import io.legado.app.R
import io.legado.app.lib.theme.Selector
import io.legado.app.lib.theme.ThemeStore
import io.legado.app.lib.theme.bottomBackground
import io.legado.app.lib.theme.getPrimaryTextColor
import io.legado.app.utils.ColorUtils
import io.legado.app.utils.dpToPx
import io.legado.app.utils.getCompatColor

/**
 * 柔和底色胶囊文字（简介页底栏「放入书架」「离线缓存」用）：
 * 与 AccentBgTextView 的实心强调色胶囊不同，这里用 淡主题色底 + 主题色文字 或 浅灰底 + 深灰文字，
 * 底色由强调色 / 主文字色按比例叠到底栏底色上，日间、夜间、自定义主题色下都能自动适配，
 * 按下时轻微加深/提亮给出反馈。
 */
class SoftCapsuleTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle,
) : AppCompatTextView(context, attrs, defStyleAttr) {

    private var radius = 0
    private var capsuleStyle = STYLE_ACCENT

    init {
        val typedArray = context.obtainStyledAttributes(attrs, R.styleable.SoftCapsuleTextView)
        radius = typedArray.getDimensionPixelOffset(R.styleable.SoftCapsuleTextView_radius, radius)
        capsuleStyle = typedArray.getInt(R.styleable.SoftCapsuleTextView_capsuleStyle, capsuleStyle)
        typedArray.recycle()
        upStyle()
    }

    fun setRadius(radius: Int) {
        this.radius = radius.dpToPx()
        upStyle()
    }

    private fun upStyle() {
        val base = context.bottomBackground
        val isLight = ColorUtils.isColorLight(base)
        val primaryText = context.getPrimaryTextColor(isLight)
        val accent = if (isInEditMode) {
            context.getCompatColor(R.color.accent)
        } else {
            ThemeStore.accentColor(context)
        }
        val bgColor: Int
        val textColor: Int
        when (capsuleStyle) {
            STYLE_NEUTRAL -> {
                // 浅灰底 + 深灰文字（夜间自动反转为深灰底 + 浅灰文字）
                bgColor = ColorUtils.blendColors(base, primaryText, if (isLight) 0.09f else 0.12f)
                textColor = ColorUtils.blendColors(base, primaryText, if (isLight) 0.72f else 0.82f)
            }
            else -> {
                // 淡主题色底 + 主题色文字；底 / 字过浅过暗时自动加深或提亮，保证对比清晰
                bgColor = ColorUtils.blendColors(base, accent, if (isLight) 0.14f else 0.24f)
                textColor = when {
                    isLight && ColorUtils.isColorLight(accent) -> ColorUtils.shiftColor(accent, 0.65f)
                    !isLight && !ColorUtils.isColorLight(accent) ->
                        ColorUtils.blendColors(accent, Color.WHITE, 0.25f)
                    else -> accent
                }
            }
        }
        background = Selector.shapeBuild()
            .setCornerRadius(radius)
            .setDefaultBgColor(bgColor)
            .setPressedBgColor(
                ColorUtils.blendColors(bgColor, if (isLight) Color.BLACK else Color.WHITE, 0.10f)
            )
            .create()
        setTextColor(textColor)
    }

    companion object {
        const val STYLE_ACCENT = 0
        const val STYLE_NEUTRAL = 1
    }
}
