/**
 * @author learn-s-wood
 * @date 2026-12-02
 */
package io.github.learnswood.focusindicator.demo

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import io.github.learnswood.focusindicator.FocusIndicatorOverlay

/**
 * Overlay 示例页：整页一套飞框，样式按 tag 就近取。
 *
 * 三块区域都套在 clipChildren="true" 且高度等于 item 的容器里，框要能画到容器外，
 * 才说明绘制层真的在内容层而不是跟着区域走。卡片区第二张自改 tag 换样式、
 * 第三张豁免，网格区整块不写 tag 走默认组。
 */
class OverlayDemoActivity : Activity() {

    /** 首次落焦点只做一次 */
    private var hasInitialFocus = false

    private lateinit var overlay: FocusIndicatorOverlay
    private var transitionMode = FocusIndicatorOverlay.TRANSITION_FLY
    private var slowFade = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_overlay_demo)

        val overlay = FocusIndicatorOverlay(this)
        setupStyles(overlay)
        overlay.attach(this)
        this.overlay = overlay
        setupControls(overlay)
    }

    private fun setupControls(overlay: FocusIndicatorOverlay) {
        val modeButton = findViewById<TextView>(R.id.btnTransitionMode)
        modeButton.setOnClickListener {
            transitionMode = when (transitionMode) {
                FocusIndicatorOverlay.TRANSITION_FLY -> FocusIndicatorOverlay.TRANSITION_FADE
                FocusIndicatorOverlay.TRANSITION_FADE -> FocusIndicatorOverlay.TRANSITION_CROSS_FADE
                FocusIndicatorOverlay.TRANSITION_CROSS_FADE -> FocusIndicatorOverlay.TRANSITION_NONE
                else -> FocusIndicatorOverlay.TRANSITION_FLY
            }
            overlay.setTransition(transitionMode)
            modeButton.text = "动效：${transitionName(transitionMode)}"
        }
        val fadeButton = findViewById<TextView>(R.id.btnSlowFade)
        fadeButton.setOnClickListener {
            slowFade = !slowFade
            if (slowFade) {
                overlay.setFadeDuration(600L, 500L)
            } else {
                overlay.setFadeDuration(180L, 140L)
            }
            fadeButton.text = if (slowFade) "淡入淡出：慢速" else "淡入淡出：默认"
        }
        findViewById<View>(R.id.btnJumpCard).setOnClickListener {
            findViewById<View>(R.id.ovCard1).requestFocusFromTouch()
        }
        findViewById<View>(R.id.btnJumpGrid).setOnClickListener {
            findViewById<View>(R.id.ovGrid1).requestFocusFromTouch()
        }
    }

    private fun transitionName(mode: Int): String = when (mode) {
        FocusIndicatorOverlay.TRANSITION_FLY -> "飞框"
        FocusIndicatorOverlay.TRANSITION_FADE -> "顺序淡入淡出"
        FocusIndicatorOverlay.TRANSITION_CROSS_FADE -> "交叉淡化"
        else -> "无动画"
    }

    /** 窗口拿到焦点后再设初始焦点，onCreate 里设会被系统抢回去 */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !hasInitialFocus) {
            hasInitialFocus = true
            // 从触摸模式打开时普通 requestFocus 会被拒，这里一并退出 touch mode
            findViewById<View>(R.id.ovTab1).requestFocusFromTouch()
        }
    }

    private fun setupStyles(overlay: FocusIndicatorOverlay) {
        // tab 区：贴住 item 的橙色色块，圆角跟随 tab 背景
        val tab = overlay.style(STYLE_TAB)
        tab.behind()
            .fill(accent())
            .cornerAuto()
        tab.front().enable(false)

        // 卡片区：白色描边外扩 4dp，越出容器边界才看得出没被裁
        val card = overlay.style(STYLE_CARD)
        card.behind().enable(false)
        card.front()
            .stroke(Color.WHITE, dp(2))
            .cornerAuto()
            .padding(dp(4))

        // 没写 style tag 的区域
        val fallback = overlay.defaultStyle()
        fallback.behind()
            .fill(COLOR_FALLBACK)
            .cornerAuto()
            .padding(dp(3))
        fallback.front().enable(false)
    }

    private fun accent(): Int = ContextCompat.getColor(this, R.color.demo_accent)

    private fun dp(value: Int): Float = value * resources.displayMetrics.density

    private companion object {

        const val STYLE_TAB = "tab"

        const val STYLE_CARD = "card"

        /** 默认组的绿色，和 tab / card 拉开距离 */
        const val COLOR_FALLBACK = 0xFF33C08A.toInt()
    }
}
