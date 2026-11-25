/**
 * @author learn-s-wood
 * @date 2026-11-24
 */
package io.github.learnswood.focusindicator

import android.graphics.Color

/**
 * 单层视觉的完整快照：填充 / 描边 / 外发光。
 *
 * 绘制层 [FocusIndicatorView] 只认这一份数据，不关心它来自默认层还是某个 item 的覆盖。
 * 按 item 覆盖时的合并顺序是"先拷默认样式（[copyFrom]），再把该 item 显式设置过的字段盖上去"，
 * 所以没设置的属性会自然沿用默认值，调用方只需要写差异项。
 *
 * 几何（外扩 [FocusIndicatorLayout.Layer.padding]、圆角）不在这里：那是容器侧的绘制参数，
 * 不属于绘制层自身，也就不参与 per-item 的样式覆盖。
 */
internal class StyleSpec {

    var fillColor = Color.TRANSPARENT
        private set

    /** 非 null 表示用线性渐变填充，长度保证 >= 2 */
    var fillColors: IntArray? = null
        private set

    /** 渐变方向（角度制）：0° 从左到右，90° 从上到下 */
    var fillAngle = 0f
        private set

    var strokeColor = Color.TRANSPARENT
        private set

    /** 非 null 表示用线性渐变描边，长度保证 >= 2 */
    var strokeColors: IntArray? = null
        private set

    var strokeAngle = 0f
        private set

    var strokeWidthPx = 0f
        private set

    var glowColor = Color.TRANSPARENT
        private set

    var glowWidthPx = 0f
        private set

    var glowLayers = FocusIndicatorLayout.DEFAULT_GLOW_LAYERS
        private set

    /*
     * 三个"画不画"由数据派生，不另存一份会和颜色打架的冗余状态：
     * 渐变模式下纯色字段只留首色做兜底，所以"有没有"得看渐变数组是否存在。
     */
    val hasFill: Boolean
        get() = fillColors != null || Color.alpha(fillColor) != 0

    val hasStroke: Boolean
        get() = strokeWidthPx > 0 && (strokeColors != null || Color.alpha(strokeColor) != 0)

    val hasGlow: Boolean
        get() = glowWidthPx > 0 && Color.alpha(glowColor) != 0

    /** 是否还有任何可绘制内容；全关时绘制层直接 clear */
    val drawable: Boolean
        get() = hasFill || hasStroke || hasGlow

    /** 纯色填充。传 [Color.TRANSPARENT] 表示关闭 */
    fun setFill(color: Int) {
        fillColor = color
        fillColors = null
    }

    /** 渐变填充。少于两个颜色时退化成纯色 */
    fun setFillGradient(colors: IntArray, angleDegrees: Float) {
        when {
            colors.size >= 2 -> {
                fillColor = colors[0]
                fillColors = colors.copyOf()
                fillAngle = angleDegrees
            }
            colors.size == 1 -> setFill(colors[0])
            else -> setFill(Color.TRANSPARENT)
        }
    }

    /** 纯色描边。传 [Color.TRANSPARENT] 或 0 宽度表示关闭 */
    fun setStroke(color: Int, widthPx: Float) {
        strokeColor = color
        strokeColors = null
        strokeWidthPx = widthPx
    }

    /** 渐变描边。少于两个颜色时退化成纯色 */
    fun setStrokeGradient(colors: IntArray, widthPx: Float, angleDegrees: Float) {
        if (colors.size < 2) {
            setStroke(if (colors.isEmpty()) Color.TRANSPARENT else colors[0], widthPx)
            return
        }
        strokeColor = colors[0]
        strokeColors = colors.copyOf()
        strokeAngle = angleDegrees
        strokeWidthPx = widthPx
    }

    /** 外发光。光晕是同心环堆叠出来的，只支持纯色 */
    fun setGlow(color: Int, widthPx: Float, layers: Int) {
        glowColor = color
        glowWidthPx = widthPx
        glowLayers = layers
    }

    /** 整体覆盖成另一份样式，作为 per-item 覆盖的合并基底 */
    fun copyFrom(other: StyleSpec) {
        fillColor = other.fillColor
        fillColors = other.fillColors?.copyOf()
        fillAngle = other.fillAngle
        strokeColor = other.strokeColor
        strokeColors = other.strokeColors?.copyOf()
        strokeAngle = other.strokeAngle
        strokeWidthPx = other.strokeWidthPx
        glowColor = other.glowColor
        glowWidthPx = other.glowWidthPx
        glowLayers = other.glowLayers
    }
}
