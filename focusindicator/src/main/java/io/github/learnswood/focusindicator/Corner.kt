/**
 * @author learn-s-wood
 * @date 2026-12-02
 */
package io.github.learnswood.focusindicator

import android.annotation.TargetApi
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View

/**
 * 读目标 View 自身的圆角(px)，取不到返回 0。
 *
 * 先问 Outline（API 24+），再退回背景 Drawable。API 17~23 没有公开接口，反射 GradientDrawable 内部状态，
 * 读不到按直角处理，不影响其它功能。
 */
internal object Corner {

    /** 最多向下找几层背景 Drawable */
    private const val MAX_LOOKUP_DEPTH = 3

    fun read(target: View): Float {
        var value = 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            value = fromOutline(target)
        }
        if (value <= 0f) {
            value = fromDrawable(target.background)
        }
        return value
    }

    @TargetApi(Build.VERSION_CODES.N)
    private fun fromOutline(target: View): Float {
        val provider = target.outlineProvider ?: return 0f
        val outline = Outline()
        provider.getOutline(target, outline)
        return if (outline.isEmpty) 0f else outline.radius
    }

    /** 递归向下找背景里真正画圆角的那一层 */
    private fun fromDrawable(drawable: Drawable?): Float {
        var current = drawable
        var depth = 0
        while (current != null && depth < MAX_LOOKUP_DEPTH) {
            when {
                current is GradientDrawable -> return gradientCorner(current)
                // Ripple / Layer 通常只包一层 shape，取第一层即可
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && current is RippleDrawable ->
                    current = current.getDrawable(0)
                current is LayerDrawable -> current = current.getDrawable(0)
                // selector 等状态背景取当前选中态
                current is DrawableContainer -> current = current.current
                else -> return 0f
            }
            depth++
        }
        return 0f
    }

    private fun gradientCorner(drawable: GradientDrawable): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val radii = drawable.cornerRadii
            if (radii != null) {
                val value = minPositive(radii)
                if (value > 0f) {
                    return value
                }
            }
            return drawable.cornerRadius
        }
        return reflectCorner(drawable)
    }

    @Suppress("PrivateAPI")
    private fun reflectCorner(drawable: GradientDrawable): Float {
        return try {
            val stateField = GradientDrawable::class.java.getDeclaredField("mGradientState")
            stateField.isAccessible = true
            val state = stateField.get(drawable) ?: return 0f

            val radiiField = state.javaClass.getDeclaredField("mRadiusArray")
            radiiField.isAccessible = true
            val radii = radiiField.get(state) as? FloatArray
            if (radii != null) {
                val value = minPositive(radii)
                if (value > 0f) {
                    return value
                }
            }

            val radiusField = state.javaClass.getDeclaredField("mRadius")
            radiusField.isAccessible = true
            (radiusField.get(state) as? Float) ?: 0f
        } catch (ignored: Throwable) {
            0f
        }
    }

    /** 四角半径可能不同，取最小正值，避免框比 item 更圆 */
    private fun minPositive(values: FloatArray): Float {
        var min = Float.MAX_VALUE
        for (value in values) {
            if (value > 0f && value < min) {
                min = value
            }
        }
        return if (min == Float.MAX_VALUE) 0f else min
    }
}
