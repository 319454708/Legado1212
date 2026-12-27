package io.legado.app.ui.widget.dialog

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResult
import io.legado.app.R
import io.legado.app.base.BaseDialogFragment
import io.legado.app.databinding.DialogSlideConfirmBinding
import io.legado.app.utils.dpToPx
import io.legado.app.utils.viewbindingdelegate.viewBinding

/**
 * 滑块确认对话框：用于清理缓存等不可撤销操作，必须滑动滑块到最右端才会回调确认。
 * 结果通过 FragmentResult 返回（requestKey = SlideConfirmDialog.REQUEST_KEY，key = RESULT_CONFIRMED）。
 */
class SlideConfirmDialog : BaseDialogFragment(R.layout.dialog_slide_confirm) {

    private val binding by viewBinding(DialogSlideConfirmBinding::bind)

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            // 宽版弹窗：横向铺满屏幕（左右各留 20dp），平板等宽屏最多 480dp
            setBackgroundDrawableResource(android.R.color.transparent)
            val dm = resources.displayMetrics
            val margin = 20.dpToPx()
            val maxWidth = 480.dpToPx()
            val width = (dm.widthPixels - margin * 2).coerceAtMost(maxWidth).coerceAtLeast(margin * 4)
            setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
        }
    }

    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        view.setBackgroundResource(R.drawable.bg_slide_confirm_dialog)
        val title = requireArguments().getString(ARG_TITLE).orEmpty()
        val message = requireArguments().getString(ARG_MESSAGE).orEmpty()
        val hint = requireArguments().getString(ARG_HINT)
            ?: getString(R.string.slide_confirm_hint)
        binding.tvTitle.text = title
        binding.tvMessage.text = message
        binding.tvMessage.visibility = if (message.isEmpty()) View.GONE else View.VISIBLE
        binding.slideConfirm.hintText = hint
        binding.slideConfirm.confirmedText = getString(R.string.slide_confirm_done)
        binding.slideConfirm.onConfirmed = {
            setFragmentResult(REQUEST_KEY, bundleOf(RESULT_CONFIRMED to true))
            dismissAllowingStateLoss()
        }
        binding.btnCancel.setOnClickListener { dismissAllowingStateLoss() }
    }

    companion object {
        const val REQUEST_KEY = "slide_confirm_request"
        const val RESULT_CONFIRMED = "slide_confirm_result"
        private const val ARG_TITLE = "title"
        private const val ARG_MESSAGE = "message"
        private const val ARG_HINT = "hint"

        fun show(
            manager: FragmentManager,
            title: String,
            message: String,
            hint: String? = null,
        ) {
            val dialog = SlideConfirmDialog().apply {
                arguments = bundleOf(
                    ARG_TITLE to title,
                    ARG_MESSAGE to message,
                    ARG_HINT to hint,
                )
            }
            dialog.show(manager, "SlideConfirmDialog")
        }
    }
}
