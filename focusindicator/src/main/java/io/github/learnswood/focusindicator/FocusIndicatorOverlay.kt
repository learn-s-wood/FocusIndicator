/**
 * @author learn-s-wood
 * @date 2026-12-02
 */
package io.github.learnswood.focusindicator

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.annotation.IntDef
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.max

/**
 * 页面级焦点框：整页一个，样式按 tag 就近取。
 *
 * ```xml
 * <FrameLayout android:id="@+id/pageRoot">
 *     <LinearLayout android:tag="fi:style=tab" />
 *     <RecyclerView android:tag="fi:style=card" />
 * </FrameLayout>
 * ```
 * ```kotlin
 * overlay.style("tab").behind().fill(accent).corner(dp(18))
 * overlay.style("card").behind().fill(Color.WHITE).corner(dp(8))
 * overlay.attach(pageRoot)
 * ```
 *
 * 与 [FocusIndicatorLayout] 的差别在绘制位置：这里的绘制层挂在页面根上，不进任何业务容器。
 * 所以跨区域移动是一个框连续飞，中间不需要接力；`clipChildren = true` 的容器也裁不到它。
 *
 * 焦点样式只影响画什么，几何永远贴住焦点所在的 View。
 * 豁免项用 `fi:ignore`，可以和样式写在同一个 tag 里：`fi:ignore|fi:style=tab`。
 */
class FocusIndicatorOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    /** 绘制层按需创建，对应层第一次有可画内容或交叉淡化才建 */
    private var behindView: FocusIndicatorView? = null
    private var frontView: FocusIndicatorView? = null
    private var oldBehindView: FocusIndicatorView? = null
    private var oldFrontView: FocusIndicatorView? = null

    /** 注册过的样式组；key 为空串是默认组 */
    private val groups = HashMap<String, StyleGroup>()

    /** 当前生效的两层配置，切换组时整体拷入 */
    private val activeBehind = LayerState()
    private val activeFront = LayerState()
    private val oldBehind = LayerState()
    private val oldFront = LayerState()
    private var currentKey: String? = null

    private val currentRect = RectF()
    private val fromRect = RectF()
    private val toRect = RectF()
    private val layerRect = RectF()
    private val settleRect = RectF()
    private val oldRect = RectF()
    private val oldLayerRect = RectF()
    private val selfLocation = IntArray(2)
    private val targetLocation = IntArray(2)

    /** 上次隐藏时的外形，窗口坐标。下次显示从这儿起飞 */
    private val lastRect = RectF()
    private var hasLastRect = false

    private val interpolator = DecelerateInterpolator(1.8f)
    private var animator: ValueAnimator? = null
    private var duration = DEFAULT_DURATION
    private var transition = TRANSITION_FLY
    private var followRetry = 0

    private var fadeAnimator: ValueAnimator? = null
    private var crossFadeAnimator: ValueAnimator? = null
    private var contentAlpha = 0f
    private var oldAlpha = 0f
    private var oldBehindCorner = 0f
    private var oldFrontCorner = 0f
    private var hasOldFrame = false
    private var fadeInDuration = DEFAULT_FADE_IN
    private var fadeOutDuration = DEFAULT_FADE_OUT

    private var visible = false
    private var currentTarget: View? = null
    private var pendingTarget: View? = null
    private var flyingToIgnored = false

    private var targetFixed = false
    private var fixedCenterX = 0f
    private var fixedCenterY = 0f

    /** 自动跟随焦点，默认开启；关掉后由调用方驱动 */
    private var autoFollow = true

    private var trackTargetLayout = true
    private var settleStart = 0L
    private var settleStableFrames = 0

    private var styleDirty = true
    private var styleTarget: View? = null

    private var observer: ViewTreeObserver? = null

    private val ignoredViews: MutableSet<View> =
        Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    /** 目标圆角缓存，逐帧贴合时不重复读 Outline / 反射背景 */
    private var cornerSource: View? = null
    private var cornerSourceBackground: Drawable? = null
    private var cornerSourceValue = 0f

    private val followRunnable: Runnable = Runnable { followPending() }

    private fun followPending() {
        val target = pendingTarget ?: return
        pendingTarget = null
        if (!autoFollow) {
            return
        }
        if (!isShown) {
            hideIndicator()
            return
        }
        if (target.width == 0 || target.height == 0) {
            // 焦点先于 layout 到达，等下一帧再贴
            if (followRetry < FOLLOW_RETRY_LIMIT) {
                followRetry++
                pendingTarget = target
                post(followRunnable)
                return
            }
            hideIndicator()
            return
        }
        followRetry = 0
        followTo(target)
    }

    /** 动画结束后的贴合收尾，外形连续稳定两帧或超时即退出 */
    private val settleRunnable: Runnable = object : Runnable {
        override fun run() {
            val target = currentTarget
            if (!trackTargetLayout || !visible || target == null || !target.isShown) {
                return
            }
            // 位移动画还在跑：外形归插值管，残留的旧帧回调到这里让位
            if (animator?.isRunning == true) {
                return
            }
            if (target.width == 0 || target.height == 0) {
                hideIndicator()
                return
            }
            if (SystemClock.uptimeMillis() - settleStart > SETTLE_TIMEOUT) {
                return
            }
            measureRect(target, settleRect)
            pinToFixedCenter(settleRect)
            if (isNear(settleRect, currentRect)) {
                if (++settleStableFrames >= SETTLE_STABLE_FRAMES) {
                    return
                }
            } else {
                settleStableFrames = 0
                currentRect.set(settleRect)
                drawLayers()
            }
            postOnAnimation(this)
        }
    }

    private val updateListener = ValueAnimator.AnimatorUpdateListener { animation ->
        applyProgress(animation.animatedFraction)
    }

    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, newFocus ->
        onFocusChanged(newFocus)
    }

    /** 焦点项自身尺寸或位置变了，空闲时直接把框贴过去 */
    private val targetLayoutListener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
        if (v === currentTarget && visible && trackTargetLayout &&
            animator?.isRunning != true && fadeAnimator?.isRunning != true &&
            crossFadeAnimator?.isRunning != true && v.width > 0 && v.height > 0
        ) {
            measureRect(v, settleRect)
            pinToFixedCenter(settleRect)
            if (!isNear(settleRect, currentRect)) {
                settleStableFrames = 0
                currentRect.set(settleRect)
                drawLayers()
            }
        }
    }

    private fun setCurrentTarget(target: View?) {
        if (currentTarget === target) {
            return
        }
        currentTarget?.removeOnLayoutChangeListener(targetLayoutListener)
        currentTarget = target
        target?.addOnLayoutChangeListener(targetLayoutListener)
    }

    init {
        // 绘制层要画到 item 之外，不能被自己裁掉
        clipChildren = false
    }

    /**
     * 挂到页面根上。底层插到第一个子 View 之前，实心底色才垫得住内容；
     * 顶层留在自己身上并挪到最后，描边压在最上面。
     *
     * 根容器得是 FrameLayout 这类叠放容器，插队会打乱 LinearLayout 的排布。
     * 根容器不要开 `clipChildren`，否则 overlay 自己也会被裁
     */
    fun attach(root: ViewGroup): FocusIndicatorOverlay {
        behindView?.let { attachBehind(root, it) }
        oldBehindView?.let { attachBehind(root, it) }
        if (parent === root) {
            if (root.indexOfChild(this) != root.childCount - 1) {
                root.bringChildToFront(this)
            }
            return this
        }
        (parent as? ViewGroup)?.removeView(this)
        // 带 params 的 addView 会让非 FrameLayout 宿主自己转换；直接赋 layoutParams 会在 measure 时 CCE
        root.addView(this, fillParams())
        return this
    }

    private fun fillParams() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
    )

    /** 底层插到宿主第一个子 View 之前，实心底色才垫得住内容 */
    private fun attachBehind(root: ViewGroup, view: View) {
        if (view.parent !== root) {
            (view.parent as? ViewGroup)?.removeView(view)
            root.addView(view, 0, fillParams())
        } else if (root.indexOfChild(view) != 0) {
            root.removeView(view)
            root.addView(view, 0, fillParams())
        }
    }

    /**
     * 挂到 Activity 的内容层，不用在布局里留宿主。
     *
     * 内容层就是 `android.R.id.content`，铺满窗口、不参与业务布局，
     * 所以页面根用什么容器都行。想指定宿主、或者要让贴边的外扩描边
     * 不被内容层裁掉，自己在布局里放一个 `clipChildren = false` 的
     * FrameLayout，改用 [attach] 传进去
     *
     * 得在 setContentView 之后调
     */
    fun attach(activity: Activity): FocusIndicatorOverlay {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
            ?: throw IllegalStateException("内容层不可用，改用 attach(root) 传自己的 ViewGroup")
        return attach(content)
    }

    /** 注册一套命名样式，对应布局里的 `android:tag="fi:style=key"` */
    fun style(key: String): StyleGroup {
        val normalized = key.trim()
        require(normalized.isNotEmpty()) { "style key 不能为空，默认样式请用 defaultStyle()" }
        return groups.getOrPut(normalized) { StyleGroup(normalized) }
    }

    /** 没写 `fi:style` 的区域用这套 */
    fun defaultStyle(): StyleGroup =
        groups.getOrPut(DEFAULT_KEY) { StyleGroup(DEFAULT_KEY) }

    /** 动画时长(ms) */
    fun setDuration(duration: Long) {
        this.duration = duration.coerceAtLeast(0L)
    }

    /** 淡入淡出时长(ms)，传 0 关闭 */
    fun setFadeDuration(inDuration: Long, outDuration: Long) {
        fadeInDuration = inDuration.coerceAtLeast(0L)
        fadeOutDuration = outDuration.coerceAtLeast(0L)
    }

    /**
     * 关闭/开启自动跟随焦点，默认开启。
     *
     * 关掉后焦点变化不再驱动绘制，由调用方自己调 [followTo] / [snapTo] / [followToOffset]。
     * 滚动列表「焦点不动列表动」就是这么接管的（见 `focusindicator-follow` 的 OverlayFollowController）
     */
    fun setAutoFollow(autoFollow: Boolean) {
        this.autoFollow = autoFollow
        if (!autoFollow) {
            hideIndicator()
        }
    }

    /**
     * 是否逐帧贴合目标外形，默认开启。
     * item 焦点态做放大动画、或者外层在滚动时必须开，否则框只按拿到焦点那一刻的尺寸画
     */
    fun setTrackTargetLayout(trackTargetLayout: Boolean) {
        this.trackTargetLayout = trackTargetLayout
        if (!trackTargetLayout) {
            stopSettle()
        }
    }

    /**
     * 焦点移动观感，默认 [TRANSITION_FLY]。
     * [TRANSITION_FADE] 旧框原地淡出，淡完才在新位置淡入；
     * [TRANSITION_CROSS_FADE] 旧框淡出与新框淡入同时进行；
     * [TRANSITION_NONE] 无动画，直接落到新位置
     */
    fun setTransition(@TransitionMode transition: Int) {
        this.transition = transition
        if (transition != TRANSITION_CROSS_FADE) {
            releaseOldLayers()
        }
    }

    /** 不做动画直接对齐，滚动或尺寸变化后手动校正用 */
    fun snapTo(target: View?) {
        if (target == null) {
            hideIndicator()
            return
        }
        if (isFocusIgnored(target)) {
            measureRect(target, toRect)
            if (!toRect.isEmpty) {
                rememberLocation(toRect)
            }
            hideIndicator()
            return
        }
        if (!selectGroupFor(target)) {
            hideIndicator()
            return
        }
        cancelAnimator()
        val crossFading = crossFadeAnimator?.isRunning == true
        if (!crossFading) {
            clearOldFrame()
        }
        measureRect(target, fromRect)
        currentRect.set(fromRect)
        setCurrentTarget(target)
        targetFixed = false
        flyingToIgnored = false
        visible = true
        drawLayers()
        if (!crossFading) {
            fadeIn()
        }
        startSettle()
    }

    /** 按当前焦点重新跟随一次（带动画） */
    fun requestSnap() {
        val focused = rootView.findFocus() ?: return
        if (hasDrawableGroupFor(focused)) {
            postFollow(focused)
        }
    }

    /** 手动飞行到指定 View */
    fun followTo(target: View?) {
        if (target == null) {
            hideIndicator()
            return
        }
        if (isFocusIgnored(target)) {
            flyToAndHide(target)
            return
        }
        snapshotOldFrame()
        if (!selectGroupFor(target)) {
            hideIndicator()
            return
        }
        // 没上屏的 View 拿不到窗口坐标，硬飞会跑到左上角
        if (!target.isShown) {
            hideIndicator()
            return
        }
        measureRect(target, toRect)
        if (toRect.isEmpty) {
            hideIndicator()
            return
        }
        setCurrentTarget(target)
        targetFixed = false
        flyingToIgnored = false

        if (transition == TRANSITION_NONE) {
            jumpToTarget()
            return
        }
        if (transition == TRANSITION_FADE) {
            fadeToTarget()
            return
        }
        if (transition == TRANSITION_CROSS_FADE) {
            crossFadeToTarget()
            return
        }
        clearOldFrame()
        cancelAnimator()

        if (!visible) {
            if (!resolveStartRect()) {
                currentRect.set(toRect)
                visible = true
                drawLayers()
                fadeIn()
                startSettle()
                return
            }
            currentRect.set(fromRect)
            visible = true
            drawLayers()
            fadeIn()
            startAnimation()
            return
        }

        fromRect.set(currentRect)
        fadeIn()
        startAnimation()
    }

    /**
     * 飞到 target 平移 dx、dy 之后的位置，偏移按像素算。
     * 位置固定、尺寸跟随，列表滚动时代替默认跟随
     */
    fun followToOffset(target: View?, dx: Float, dy: Float) {
        if (target == null) {
            hideIndicator()
            return
        }
        if (isFocusIgnored(target)) {
            flyToAndHide(target)
            return
        }
        snapshotOldFrame()
        if (!selectGroupFor(target)) {
            hideIndicator()
            return
        }
        if (!target.isShown) {
            hideIndicator()
            return
        }
        measureRect(target, toRect)
        if (toRect.isEmpty) {
            hideIndicator()
            return
        }
        toRect.offset(dx, dy)
        fixedCenterX = toRect.centerX()
        fixedCenterY = toRect.centerY()
        setCurrentTarget(target)
        targetFixed = true
        flyingToIgnored = false

        if (transition == TRANSITION_NONE) {
            jumpToTarget()
            return
        }
        if (transition == TRANSITION_FADE) {
            fadeToTarget()
            return
        }
        if (transition == TRANSITION_CROSS_FADE) {
            crossFadeToTarget()
            return
        }
        clearOldFrame()
        cancelAnimator()

        if (!visible) {
            if (!resolveStartRect()) {
                currentRect.set(toRect)
                visible = true
                drawLayers()
                fadeIn()
                startSettle()
                return
            }
            currentRect.set(fromRect)
            visible = true
            drawLayers()
            fadeIn()
            startAnimation()
            return
        }

        fromRect.set(currentRect)
        fadeIn()
        startAnimation()
    }

    /** 豁免：整棵子树不显示统一飞框，焦点落上去时朝它滑过去并淡出 */
    fun ignoreFocus(view: View?) {
        view ?: return
        ignoredViews.add(view)
        val focused = rootView.findFocus()
        if (focused != null && isSelfOrChildOf(focused, view)) {
            hideIndicator()
        }
    }

    /** 取消豁免 */
    fun unignoreFocus(view: View?) {
        view ?: return
        ignoredViews.remove(view)
    }

    /** 自身或祖先带了 `fi:ignore` 就不画统一飞框 */
    fun isFocusIgnored(view: View?): Boolean {
        var current: View? = view
        while (current != null) {
            if (ignoredViews.contains(current) || hasIgnoreTag(current.tag)) {
                return true
            }
            current = current.parent as? View
        }
        return false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restoreBehindLayer()
        val currentObserver = viewTreeObserver
        observer = currentObserver
        currentObserver.addOnGlobalFocusChangeListener(focusListener)
        // 页面恢复时焦点可能已经在树上，贴着它显示出来
        val focused = rootView.findFocus()
        if (focused != null) {
            post { onFocusChanged(focused) }
        }
    }

    /**
     * 上次 detach 会把底层从宿主摘掉，重新挂上时补回来。
     *
     * 延到下一帧再做：整棵树 attach 的过程中改宿主子列表会打乱它的遍历
     */
    private fun restoreBehindLayer() {
        if (behindView == null && oldBehindView == null) {
            return
        }
        val host = parent as? ViewGroup ?: return
        post {
            // windowToken 代替 isAttachedToWindow()：后者要 API 19，库的 minSdk 是 17
            if (windowToken != null) {
                behindView?.let { restoreOneBehind(host, it) }
                oldBehindView?.let { restoreOneBehind(host, it) }
            }
        }
    }

    private fun restoreOneBehind(host: ViewGroup, view: View) {
        if (view.parent == null) {
            host.addView(view, 0, fillParams())
        }
    }

    override fun onDetachedFromWindow() {
        observer?.let {
            if (it.isAlive) {
                it.removeOnGlobalFocusChangeListener(focusListener)
            }
        }
        observer = null
        // 底层平时寄放在页面根上，跟着一起撤掉
        behindView?.let { view ->
            (view.parent as? ViewGroup)?.takeIf { it !== this }?.removeView(view)
        }
        removeCallbacks(followRunnable)
        pendingTarget = null
        cancelAnimator()
        releaseOldLayers()
        visible = false
        setCurrentTarget(null)
        targetFixed = false
        flyingToIgnored = false
        // 缓存里挂着最后一帧的目标 View，长持有 overlay 时别把它一起留住
        styleTarget = null
        cornerSource = null
        cornerSourceBackground = null
        cornerSourceValue = 0f
        currentRect.setEmpty()
        hasLastRect = false
        lastRect.setEmpty()
        contentAlpha = 0f
        applyContentAlpha()
        behindView?.clear()
        frontView?.clear()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        hasLastRect = false
        lastRect.setEmpty()
        if (!visible) {
            return
        }
        // 手动模式（滚动跟随接管）下落点由控制器算，这里重闸会把框从落点揪回焦点项
        if (!autoFollow) {
            return
        }
        val focused = rootView.findFocus()
        if (focused == null) {
            hideIndicator()
            return
        }
        post { snapTo(focused) }
    }

    private fun onFocusChanged(newFocus: View?) {
        if (!autoFollow) {
            return
        }
        if (newFocus == null) {
            hideIndicator()
            return
        }
        if (isFocusIgnored(newFocus)) {
            flyToAndHide(newFocus)
            return
        }
        if (!hasDrawableGroupFor(newFocus)) {
            hideIndicator()
            return
        }
        postFollow(newFocus)
    }

    /** 只查目标有没有可画的样式组，不改当前激活组 */
    private fun hasDrawableGroupFor(target: View): Boolean {
        val tagKey = styleKeyOf(target)
        val group = (tagKey?.let { groups[it] }) ?: groups[DEFAULT_KEY] ?: return false
        return group.drawable
    }

    /**
     * 按焦点所在区域选样式组，返回是否有可画的层。
     * tag 解析不到、或者 tag 指向未注册的 key 时回落到默认组
     */
    private fun selectGroupFor(target: View): Boolean {
        val tagKey = styleKeyOf(target)
        val group = (tagKey?.let { groups[it] }) ?: groups[DEFAULT_KEY] ?: return false
        if (!group.drawable) {
            return false
        }
        if (group.key != currentKey) {
            currentKey = group.key
            activeBehind.copyFrom(group.behindLayer.state)
            activeFront.copyFrom(group.frontLayer.state)
            styleDirty = true
        }
        return true
    }

    /** 从 target 往上找最近的 `fi:style=key`，整条链都遍历到根 */
    private fun styleKeyOf(target: View): String? {
        var current: View? = target
        while (current != null) {
            styleKeyOfTag(current.tag)?.let { return it }
            current = current.parent as? View
        }
        return null
    }

    private fun styleKeyOfTag(tag: Any?): String? {
        if (tag !is String || !tag.contains(TAG_STYLE_PREFIX)) {
            return null
        }
        for (part in tag.split('|')) {
            val trimmed = part.trim()
            if (trimmed.startsWith(TAG_STYLE_PREFIX)) {
                val key = trimmed.substring(TAG_STYLE_PREFIX.length).trim()
                return key.ifEmpty { null }
            }
        }
        return null
    }

    private fun hasIgnoreTag(tag: Any?): Boolean {
        if (tag !is String) {
            return false
        }
        if (tag == TAG_IGNORE) {
            return true
        }
        return tag.indexOf('|') >= 0 && tag.split('|').any { it.trim() == TAG_IGNORE }
    }

    private fun isSelfOrChildOf(view: View, ancestor: View): Boolean {
        var current = view
        while (true) {
            if (current === ancestor) {
                return true
            }
            current = current.parent as? View ?: return false
        }
    }

    private fun measureRect(target: View, out: RectF) {
        target.getLocationInWindow(targetLocation)
        getLocationInWindow(selfLocation)

        val left = (targetLocation[0] - selfLocation[0]).toFloat()
        val top = (targetLocation[1] - selfLocation[1]).toFloat()
        val width = target.width * target.scaleX
        val height = target.height * target.scaleY

        out.set(left, top, left + width, top + height)
    }

    private fun applyProgress(progress: Float) {
        val target = currentTarget
        if (!flyingToIgnored && trackTargetLayout && target != null &&
            target.isShown && target.width > 0 && target.height > 0
        ) {
            measureRect(target, toRect)
            pinToFixedCenter(toRect)
        }

        val sizeProgress = if (progress <= SIZE_LAG) 0f else (progress - SIZE_LAG) / (1f - SIZE_LAG)

        val fromCx = (fromRect.left + fromRect.right) * 0.5f
        val fromCy = (fromRect.top + fromRect.bottom) * 0.5f
        val toCx = (toRect.left + toRect.right) * 0.5f
        val toCy = (toRect.top + toRect.bottom) * 0.5f

        val cx = fromCx + (toCx - fromCx) * progress
        val cy = fromCy + (toCy - fromCy) * progress
        val halfW = fromRect.width() * 0.5f + (toRect.width() * 0.5f - fromRect.width() * 0.5f) * sizeProgress
        val halfH = fromRect.height() * 0.5f + (toRect.height() * 0.5f - fromRect.height() * 0.5f) * sizeProgress

        currentRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        drawLayers()
    }

    private fun pinToFixedCenter(rect: RectF) {
        if (!targetFixed) {
            return
        }
        val halfW = rect.width() * 0.5f
        val halfH = rect.height() * 0.5f
        rect.set(
            fixedCenterX - halfW,
            fixedCenterY - halfH,
            fixedCenterX + halfW,
            fixedCenterY + halfH
        )
    }

    private fun drawLayers() {
        resolveActiveStyle()
        if (activeBehind.drawable) {
            drawLayer(activeBehind, ensureBehindView())
        } else {
            behindView?.clear()
        }
        if (activeFront.drawable) {
            drawLayer(activeFront, ensureFrontView())
        } else {
            frontView?.clear()
        }
    }

    /** 底层首次有可画内容才建，插到页面根第一个子 View 之前 */
    private fun ensureBehindView(): FocusIndicatorView {
        behindView?.let { return it }
        val view = FocusIndicatorView(context)
        view.applyStyle(activeBehind.spec)
        view.setContentAlpha(contentAlpha)
        behindView = view
        val root = parent as? ViewGroup
        if (root != null && root !== this) {
            attachBehind(root, view)
        } else {
            addView(view, 0, fillParams())
        }
        return view
    }

    /** 顶层首次有可画内容才建，放最后压在最上层 */
    private fun ensureFrontView(): FocusIndicatorView {
        frontView?.let { return it }
        val view = FocusIndicatorView(context)
        view.applyStyle(activeFront.spec)
        view.setContentAlpha(contentAlpha)
        frontView = view
        addView(view, fillParams())
        return view
    }

    private fun drawLayer(state: LayerState, view: FocusIndicatorView) {
        layerRect.set(currentRect)
        layerRect.inset(-state.paddingPx, -state.paddingPx)
        view.update(layerRect, resolveCorner(state))
    }

    /** 样式配置只在目标或组变化时重设一次，动画期间每帧只重算外形 */
    private fun resolveActiveStyle() {
        val target = currentTarget
        if (!styleDirty && target === styleTarget) {
            return
        }
        styleDirty = false
        styleTarget = target
        behindView?.applyStyle(activeBehind.spec)
        frontView?.applyStyle(activeFront.spec)
    }

    private fun resolveCorner(state: LayerState): Float {
        val explicit = state.cornerRadiusPx
        if (explicit != null) {
            return explicit
        }
        val target = currentTarget ?: return 0f
        val base = targetCorner()
        if (base <= 0f) {
            return 0f
        }
        val scale = minOf(target.scaleX, target.scaleY)
        return max(0f, base * scale + state.paddingPx)
    }

    private fun targetCorner(): Float {
        val target = currentTarget ?: return 0f
        val background = target.background
        if (target === cornerSource && background === cornerSourceBackground) {
            return cornerSourceValue
        }
        val value = Corner.read(target)
        cornerSource = target
        cornerSourceBackground = background
        cornerSourceValue = value
        return value
    }

    private fun startAnimation(
        onEnd: (() -> Unit)? = null,
        animationInterpolator: TimeInterpolator = interpolator
    ) {
        val animator = ValueAnimator.ofFloat(0f, 1f)
        this.animator = animator
        animator.duration = duration
        animator.interpolator = animationInterpolator
        animator.addUpdateListener(updateListener)
        animator.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (this@FocusIndicatorOverlay.animator === animation) {
                    this@FocusIndicatorOverlay.animator = null
                }
                if (!cancelled) {
                    if (onEnd != null) {
                        onEnd()
                    } else {
                        startSettle()
                    }
                }
            }
        })
        animator.start()
    }

    private fun startSettle() {
        stopSettle()
        if (!trackTargetLayout || !visible || currentTarget == null) {
            return
        }
        settleStart = SystemClock.uptimeMillis()
        settleStableFrames = 0
        postOnAnimation(settleRunnable)
    }

    private fun stopSettle() {
        removeCallbacks(settleRunnable)
        settleStableFrames = 0
    }

    private fun postFollow(target: View) {
        pendingTarget = target
        followRetry = 0
        removeCallbacks(followRunnable)
        post(followRunnable)
    }

    /** 落到豁免项：滑过去、路上淡完 */
    private fun flyToAndHide(target: View) {
        if (transition != TRANSITION_FLY) {
            hideIndicator()
            return
        }
        measureRect(target, toRect)
        if (toRect.isEmpty) {
            hideIndicator()
            return
        }
        if (!visible) {
            rememberLocation(toRect)
            return
        }
        // 起点先按目标位置写好，飞行途中被打断不会拿插值点冒充
        rememberLocation(toRect)
        flyingToIgnored = true
        targetFixed = false
        cancelAnimator()
        fromRect.set(currentRect)
        val centerX = toRect.centerX()
        val centerY = toRect.centerY()
        val halfW = fromRect.width() * 0.5f
        val halfH = fromRect.height() * 0.5f
        toRect.set(centerX - halfW, centerY - halfH, centerX + halfW, centerY + halfH)
        startAnimation(onEnd = { hideIndicator() }, animationInterpolator = HIDE_FLY_INTERPOLATOR)
        val fadeMs = minOf((duration * HIDE_FLY_FADE_TIME_RATIO).toLong(), fadeOutDuration)
        fadeTo(0f, fadeMs, null)
    }

    private fun resolveStartRect(): Boolean {
        if (!hasLastRect) {
            return false
        }
        getLocationInWindow(selfLocation)
        fromRect.set(lastRect)
        fromRect.offset(-selfLocation[0].toFloat(), -selfLocation[1].toFloat())
        return true
    }

    private fun rememberLocation(rect: RectF) {
        getLocationInWindow(selfLocation)
        lastRect.set(rect)
        lastRect.offset(selfLocation[0].toFloat(), selfLocation[1].toFloat())
        hasLastRect = true
    }

    private fun hideIndicator() {
        // 连排队中的跟随一起作废，否则下一帧 followRunnable 醒来又把框画回去
        removeCallbacks(followRunnable)
        pendingTarget = null
        if (!visible) {
            return
        }
        cancelAnimator()
        visible = false
        if (!currentRect.isEmpty && !flyingToIgnored) {
            rememberLocation(currentRect)
        }
        flyingToIgnored = false
        setCurrentTarget(null)
        targetFixed = false
        fadeOut()
    }

    private fun cancelAnimator() {
        stopSettle()
        animator?.let {
            it.removeUpdateListener(updateListener)
            it.cancel()
        }
        animator = null
    }

    /** 无动画模式：直接落到 toRect */
    private fun jumpToTarget() {
        cancelAnimator()
        cancelFades()
        clearOldFrame()
        contentAlpha = 1f
        applyContentAlpha()
        currentRect.set(toRect)
        visible = true
        drawLayers()
        startSettle()
    }

    /** 淡入淡出模式：旧框原地淡出，淡完落到新目标位置再淡入 */
    private fun fadeToTarget() {
        cancelAnimator()
        if (!visible) {
            currentRect.set(toRect)
            visible = true
            drawLayers()
            fadeIn()
            startSettle()
            return
        }
        fadeTo(0f, fadeOutDuration) {
            currentRect.set(toRect)
            drawLayers()
            fadeIn()
            startSettle()
        }
    }

    private fun fadeIn() {
        fadeTo(1f, if (transition == TRANSITION_NONE) 0L else fadeInDuration)
    }

    /** 交叉淡化：旧框留在原位淡出，新框在新位置同时淡入 */
    private fun crossFadeToTarget() {
        cancelAnimator()
        cancelFades()
        if (!visible) {
            clearOldFrame()
            currentRect.set(toRect)
            visible = true
            drawLayers()
            fadeIn()
            startSettle()
            return
        }
        if (hasOldFrame) {
            drawOldBackLayer()
            drawOldFrontLayer()
        }
        currentRect.set(toRect)
        contentAlpha = 0f
        applyContentAlpha()
        drawLayers()
        startCrossFade()
    }

    /** 交叉淡化前把当前这帧存成旧框，得在切样式组之前调 */
    private fun snapshotOldFrame() {
        if (transition != TRANSITION_CROSS_FADE || !visible || currentRect.isEmpty) {
            return
        }
        oldRect.set(currentRect)
        oldBehind.copyFrom(activeBehind)
        oldFront.copyFrom(activeFront)
        oldBehindCorner = resolveCorner(activeBehind)
        oldFrontCorner = resolveCorner(activeFront)
        oldAlpha = contentAlpha
        hasOldFrame = true
    }

    private fun startCrossFade() {
        cancelCrossFade()
        if (!hasOldFrame) {
            fadeIn()
            startSettle()
            return
        }
        val total = maxOf(fadeInDuration, fadeOutDuration)
        if (total <= 0L) {
            contentAlpha = 1f
            applyContentAlpha()
            clearOldFrame()
            startSettle()
            return
        }
        val startOld = oldAlpha
        val animator = ValueAnimator.ofFloat(0f, 1f)
        crossFadeAnimator = animator
        animator.duration = total
        animator.addUpdateListener { animation ->
            val progress = animation.animatedValue as Float
            contentAlpha = progress
            applyContentAlpha()
            oldAlpha = startOld * (1f - progress)
            applyOldAlpha()
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (crossFadeAnimator === animation) {
                    crossFadeAnimator = null
                }
                if (!cancelled) {
                    contentAlpha = 1f
                    applyContentAlpha()
                    clearOldFrame()
                    startSettle()
                }
            }
        })
        animator.start()
    }

    private fun drawOldBackLayer() {
        if (!oldBehind.drawable) {
            oldBehindView?.clear()
            return
        }
        val view = ensureOldBehindView()
        view.applyStyle(oldBehind.spec)
        drawOldLayer(oldBehind, view, oldBehindCorner)
    }

    private fun drawOldFrontLayer() {
        if (!oldFront.drawable) {
            oldFrontView?.clear()
            return
        }
        val view = ensureOldFrontView()
        view.applyStyle(oldFront.spec)
        drawOldLayer(oldFront, view, oldFrontCorner)
    }

    /** 旧框底层延后创建，只在旧框真的有底层可画时挂上来 */
    private fun ensureOldBehindView(): FocusIndicatorView {
        oldBehindView?.let { return it }
        val view = FocusIndicatorView(context)
        oldBehindView = view
        val root = parent as? ViewGroup
        if (root != null && root !== this) {
            attachBehind(root, view)
        } else {
            addView(view, fillParams())
        }
        return view
    }

    /** 旧框顶层延后创建，插在当前顶层下方 */
    private fun ensureOldFrontView(): FocusIndicatorView {
        oldFrontView?.let { return it }
        val view = FocusIndicatorView(context)
        oldFrontView = view
        val frontIndex = frontView?.let { indexOfChild(it) } ?: childCount
        addView(view, frontIndex, fillParams())
        return view
    }

    private fun drawOldLayer(state: LayerState, view: FocusIndicatorView, corner: Float) {
        oldLayerRect.set(oldRect)
        oldLayerRect.inset(-state.paddingPx, -state.paddingPx)
        view.update(oldLayerRect, corner)
        view.setContentAlpha(oldAlpha)
    }

    private fun applyOldAlpha() {
        oldBehindView?.setContentAlpha(oldAlpha)
        oldFrontView?.setContentAlpha(oldAlpha)
    }

    private fun clearOldFrame() {
        if (!hasOldFrame && oldAlpha == 0f) {
            return
        }
        hasOldFrame = false
        oldAlpha = 0f
        oldBehindView?.setContentAlpha(0f)
        oldFrontView?.setContentAlpha(0f)
        oldBehindView?.clear()
        oldFrontView?.clear()
        oldRect.setEmpty()
    }

    /** 离开交叉淡化或页面拆离时把旧框层整组拆掉，下次要用再重建 */
    private fun releaseOldLayers() {
        cancelFades()
        clearOldFrame()
        oldBehindView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.clear()
        }
        oldFrontView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.clear()
        }
        oldBehindView = null
        oldFrontView = null
    }

    private fun fadeOut() {
        fadeTo(0f, if (transition == TRANSITION_NONE) 0L else fadeOutDuration) {
            currentRect.setEmpty()
            behindView?.clear()
            frontView?.clear()
        }
    }

    private fun fadeTo(target: Float, duration: Long, onEnd: (() -> Unit)? = null) {
        cancelFades()
        clearOldFrame()
        if (duration <= 0L || contentAlpha == target) {
            contentAlpha = target
            applyContentAlpha()
            onEnd?.invoke()
            return
        }
        val animator = ValueAnimator.ofFloat(contentAlpha, target)
        fadeAnimator = animator
        animator.duration = duration
        animator.addUpdateListener { animation ->
            contentAlpha = animation.animatedValue as Float
            applyContentAlpha()
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (fadeAnimator === animation) {
                    fadeAnimator = null
                }
                if (!cancelled) {
                    onEnd?.invoke()
                }
            }
        })
        animator.start()
    }

    private fun cancelFades() {
        fadeAnimator?.cancel()
        fadeAnimator = null
        cancelCrossFade()
    }

    private fun cancelCrossFade() {
        crossFadeAnimator?.cancel()
        crossFadeAnimator = null
    }

    private fun applyContentAlpha() {
        behindView?.setContentAlpha(contentAlpha)
        frontView?.setContentAlpha(contentAlpha)
    }

    private fun onLayerChanged(groupKey: String) {
        if (groupKey != currentKey) {
            return
        }
        val group = groups[groupKey] ?: return
        activeBehind.copyFrom(group.behindLayer.state)
        activeFront.copyFrom(group.frontLayer.state)
        styleDirty = true
        if (visible && !currentRect.isEmpty) {
            drawLayers()
        }
    }

    /** 焦点移动观感取值，配合 [setTransition] */
    @Retention(AnnotationRetention.SOURCE)
    @IntDef(
        FocusIndicatorOverlay.TRANSITION_FLY,
        FocusIndicatorOverlay.TRANSITION_FADE,
        FocusIndicatorOverlay.TRANSITION_CROSS_FADE,
        FocusIndicatorOverlay.TRANSITION_NONE
    )
    annotation class TransitionMode

    /** 一套命名样式 */
    inner class StyleGroup internal constructor(internal val key: String) {

        internal val behindLayer = StyleLayer(key)
        internal val frontLayer = StyleLayer(key)

        /** 底层：实心底色这类会遮挡内容的视觉 */
        fun behind(): StyleLayer = behindLayer

        /** 顶层：描边、外发光这类不遮挡内容的视觉 */
        fun front(): StyleLayer = frontLayer

        internal val drawable: Boolean
            get() = behindLayer.state.drawable || frontLayer.state.drawable
    }

    /** 单层样式配置，链式调用 */
    inner class StyleLayer internal constructor(private val groupKey: String) {

        internal val state = LayerState()

        /** 当前这层是否真的有可画内容 */
        val enabled: Boolean
            get() = state.drawable

        /** 圆角实心底色，传 [Color.TRANSPARENT] 关闭 */
        fun fill(color: Int): StyleLayer {
            state.spec.setFill(color)
            onLayerChanged(groupKey)
            return this
        }

        /** 线性渐变填充，0° 从左到右、90° 从上到下 */
        @JvmOverloads
        fun fillGradient(colors: IntArray, angleDegrees: Float = 0f): StyleLayer {
            state.spec.setFillGradient(colors, angleDegrees)
            onLayerChanged(groupKey)
            return this
        }

        /** 描边，宽度单位 px */
        fun stroke(color: Int, widthPx: Float): StyleLayer {
            state.spec.setStroke(color, widthPx)
            onLayerChanged(groupKey)
            return this
        }

        /** 线性渐变描边，角度语义同 [fillGradient] */
        @JvmOverloads
        fun strokeGradient(colors: IntArray, widthPx: Float, angleDegrees: Float = 0f): StyleLayer {
            state.spec.setStrokeGradient(colors, widthPx, angleDegrees)
            onLayerChanged(groupKey)
            return this
        }

        /** 外发光，层数越多越平滑，每层一次 drawRoundRect */
        @JvmOverloads
        fun glow(
            color: Int,
            widthPx: Float,
            layers: Int = FocusIndicatorLayout.DEFAULT_GLOW_LAYERS
        ): StyleLayer {
            state.spec.setGlow(color, widthPx, layers)
            onLayerChanged(groupKey)
            return this
        }

        /** 相对 item 的外扩距离(px)，默认 0 */
        fun padding(px: Float): StyleLayer {
            state.paddingPx = px
            onLayerChanged(groupKey)
            return this
        }

        /** 显式圆角(px)，不调用时跟随目标 View 自身的圆角 */
        fun corner(px: Float): StyleLayer {
            state.cornerRadiusPx = if (px < 0f) null else px
            onLayerChanged(groupKey)
            return this
        }

        /** 切回自动跟随目标圆角 */
        fun cornerAuto(): StyleLayer {
            state.cornerRadiusPx = null
            onLayerChanged(groupKey)
            return this
        }

        /** 独立开关，可临时关掉这一层 */
        fun enable(enable: Boolean): StyleLayer {
            state.enabled = enable
            onLayerChanged(groupKey)
            return this
        }
    }

    companion object {

        /** 样式声明的 tag 前缀，可和 `fi:ignore` 组合：`fi:ignore|fi:style=tab` */
        const val TAG_STYLE_PREFIX = "fi:style="

        /** 与 [FocusIndicatorLayout.TAG_IGNORE] 相同，这里也提供一份方便引用 */
        const val TAG_IGNORE = FocusIndicatorLayout.TAG_IGNORE

        /** 默认组的 key，业务 tag 解析不到时用它 */
        private const val DEFAULT_KEY = ""

        /** 框从旧位置滑到新位置 */
        const val TRANSITION_FLY = 0

        /** 旧框原地淡出，淡完才在新位置淡入 */
        const val TRANSITION_FADE = 1

        /** 旧框淡出与新框淡入同时进行 */
        const val TRANSITION_CROSS_FADE = 2

        /** 无动画，直接落到新位置 */
        const val TRANSITION_NONE = 3

        private const val DEFAULT_FADE_IN = 180L
        private const val DEFAULT_FADE_OUT = 140L
        private const val DEFAULT_DURATION = 220L

        /** 飞向豁免项时淡出完成的路程比例 */
        private const val HIDE_FLY_FADE_TIME_RATIO = 0.61f

        /** 飞向豁免项的位移缓动，AccelerateDecelerate 比常规 Decelerate 均匀 */
        private val HIDE_FLY_INTERPOLATOR: TimeInterpolator = AccelerateDecelerateInterpolator()

        /** 尺寸进度相对位移进度的滞后比例 */
        private const val SIZE_LAG = 0.3f

        private const val SETTLE_TIMEOUT = 700L
        private const val SETTLE_EPSILON = 0.5f
        private const val SETTLE_STABLE_FRAMES = 2

        /** 目标尺寸未就绪时的跟随重试帧数 */
        private const val FOLLOW_RETRY_LIMIT = 3

        private fun isNear(a: RectF, b: RectF): Boolean =
            kotlin.math.abs(a.left - b.left) <= SETTLE_EPSILON &&
                kotlin.math.abs(a.top - b.top) <= SETTLE_EPSILON &&
                kotlin.math.abs(a.right - b.right) <= SETTLE_EPSILON &&
                kotlin.math.abs(a.bottom - b.bottom) <= SETTLE_EPSILON
    }
}

/** 一层的配置快照，切组时整体拷入 */
internal class LayerState {

    val spec = StyleSpec()
    var enabled = true
    var paddingPx = 0f
    var cornerRadiusPx: Float? = null

    val drawable: Boolean
        get() = enabled && spec.drawable

    fun copyFrom(other: LayerState) {
        spec.copyFrom(other.spec)
        enabled = other.enabled
        paddingPx = other.paddingPx
        cornerRadiusPx = other.cornerRadiusPx
    }
}
