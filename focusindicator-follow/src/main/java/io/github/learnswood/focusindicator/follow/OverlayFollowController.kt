/**
 * @author learn-s-wood
 * @date 2026-12-02
 */
package io.github.learnswood.focusindicator.follow

import android.view.View
import android.view.ViewTreeObserver
import androidx.recyclerview.widget.RecyclerView
import io.github.learnswood.focusindicator.FocusIndicatorOverlay
import kotlin.math.abs

/**
 * 整页飞框的滚动跟随控制器：焦点一变框飞向安置落点、列表同时滚，观感焦点不动列表动。
 * 策略由 [ListAligner] 注入；停稳核对预测落点，偏离且还能滚就补安置（封顶）。
 *
 * 只接 [FocusIndicatorOverlay]：它管的是整页焦点，所以这里只看"焦点是不是在同一个窗口里"，
 * 不看层级。与容器级的 `FollowController` 不共享代码，互不影响。
 *
 * 列表可以随页面动态增删（[addList] / [removeList]）：属性化接入的 `FollowRecyclerView`
 * 就是靠这两个方法把自注册的列表塞进来、摘走时撤掉。
 *
 * 嵌套列表（竖向货架里的横向列表）沿焦点所在的链逐层安置：外层管竖向、内层管横向，
 * 位移相加后框只飞一次，落点就是全部滚到位后的真实位置。
 *
 * @param overlay 页面上那个整页飞框，得先 attach 到窗口
 * @param initialLists 初始参与跟随的列表，可以是一个（网格/单列）或多个（多行货架）
 * @param alignerProvider 按列表取安置策略，返回 null 表示该列表不归本控制器管
 * @param tolerancePx 判定"已到位"的容差，几像素的偏差不值得再滚一次
 * @param maxAlignAttempts 一次焦点移动里最多补几次安置
 */
class OverlayFollowController(
    private val overlay: FocusIndicatorOverlay,
    initialLists: List<RecyclerView>,
    private val alignerProvider: AlignerProvider,
    private val tolerancePx: Int = DEFAULT_TOLERANCE,
    private val maxAlignAttempts: Int = DEFAULT_MAX_ATTEMPTS
) : ViewTreeObserver.OnGlobalFocusChangeListener, RecyclerView.OnScrollListener() {

    /** 参与跟随的列表，运行时可增删 */
    private val lists = mutableListOf<RecyclerView>()

    /** 是否已开始监听：重复 attach 会把焦点监听挂两遍，得挡住 */
    private var attached = false

    private var tree: ViewTreeObserver? = null

    /** 补安置的目标，补安置会让列表再滚一次，这期间框跟着焦点项走 */
    private var aligning: View? = null

    /** 一次焦点移动里补过几次安置，封顶防绕圈 */
    private var alignAttempts = 0

    /** 焦点项预测落点（窗口坐标），滚完核对，对不上就把框放回焦点项上 */
    private var predicted: IntArray? = null

    /** 下一帧要跟随的焦点项；全局焦点分发里只记目标，跟随排到 post 里执行 */
    private var pendingFocus: View? = null

    /**
     * 本次焦点变化里已经跟随过的目标：挡住列表上屏补画（refresh）把同一次焦点变化再跟一遍。
     *
     * 同一帧里可能出现两次跟随：全局焦点分发的 followFocusRunnable 跟一次，新上屏列表
     * 登记时 FollowDispatcher.register 排的 refresh 又跟一次（首次切 tab 新建 Fragment，
     * 其列表 attach 时焦点已落在 tab 条上）。第二次 followToOffset 会再次拍旧框快照，
     * 此时 currentRect 已是新位置、contentAlpha 已是 0，旧框会被覆盖掉，CROSS_FADE/FADE
     * 观感就是旧框瞬灭、新框从 0 淡入的闪烁（FLY 不改 alpha 所以看不出）。
     * onGlobalFocusChanged / detach 时清空，下一次焦点变化照常跟随一次
     */
    private var followedFocus: View? = null

    /** 焦点跟随延到下一帧：全局焦点分发是同步回调链，各处的 hide/接力写档也在其中同步完成，
     *  post 里再跟随读到的接力点必然是本次的 */
    private val followFocusRunnable = Runnable {
        val target = pendingFocus ?: return@Runnable
        pendingFocus = null
        // windowToken 代替 isAttachedToWindow()：后者要 API 19，库的 minSdk 是 17
        if (overlay.windowToken == null) return@Runnable
        // post 延迟窗口里焦点可能又被抢占（窗口切换等）：只跟仍是当前焦点的目标，过期的丢弃
        if (!target.isFocused) return@Runnable
        followTo(target)
    }

    init {
        lists.addAll(initialLists)
    }

    /** 切手动模式并开始监听，飞框已 attach 到窗口时调用；重复调用无副作用 */
    fun attach() {
        if (attached) {
            return
        }
        attached = true
        overlay.setAutoFollow(false)
        tree = overlay.viewTreeObserver.also { it.addOnGlobalFocusChangeListener(this) }
        lists.forEach { it.addOnScrollListener(this) }
    }

    /** 登记一条列表；已 attach 时立刻开始监听它的滚动 */
    fun addList(list: RecyclerView) {
        if (lists.any { it === list }) {
            return
        }
        lists.add(list)
        if (attached) {
            list.addOnScrollListener(this)
        }
    }

    /** 注销一条列表，列表从树上摘掉前调用 */
    fun removeList(list: RecyclerView) {
        if (!lists.remove(list)) {
            return
        }
        list.removeOnScrollListener(this)
    }

    /**
     * 按当前焦点补跟一次。
     *
     * 接管时自动跟随已关掉，而 overlay 自己的 `requestSnap()` 在手动模式里是空操作；
     * 焦点比列表先到位（页面恢复、列表后上屏）时框会一直不出现，这里补上。
     * 同一次焦点变化已经跟过的目标直接跳过（见 followedFocus），不会在列表上屏补画时
     * 重复跟随；重复跟随会覆盖 CROSS_FADE/FADE 刚拍下的旧框，导致旧框瞬灭、新框淡入。
     * 只在 attach 之后有效：没挂上窗口时量不到坐标，硬画会跑到左上角
     */
    fun refresh() {
        if (!attached) {
            return
        }
        val focused = overlay.rootView.findFocus() ?: return
        if (!ownsFocus(focused)) {
            return
        }
        followTo(focused)
    }

    fun detach() {
        if (!attached) {
            return
        }
        attached = false
        tree?.takeIf { it.isAlive }?.removeOnGlobalFocusChangeListener(this)
        tree = null
        lists.forEach { it.removeOnScrollListener(this) }
        aligning = null
        alignAttempts = 0
        predicted = null
        pendingFocus = null
        followedFocus = null // 控制器退场后清空，重新接管时从头开始
        overlay.setTrackTargetLayout(true)
    }

    override fun onGlobalFocusChanged(oldFocus: View?, newFocus: View?) {
        aligning = null
        alignAttempts = 0
        predicted = null
        followedFocus = null // 新的焦点变化，重新允许跟随一次
        if (newFocus == null) {
            // 触摸模式下焦点会被清空。接管期间 overlay 自己的自动跟随是关的，
            // 这里不收起框，它会一直留在原地
            pendingFocus = null
            overlay.snapTo(null)
            return
        }
        if (!ownsFocus(newFocus)) {
            return
        }
        pendingFocus = newFocus
        overlay.post(followFocusRunnable)
    }

    /**
     * 跟随焦点项到安置落点：算 item/位移并驱动框与列表（post 帧执行，布局以当帧为准）。
     *
     * 嵌套（竖向货架 × 横向列表）时链上每层各管一轴，位移相加后框只飞一次：
     * 落点就是两层都安置到位后的真实位置。只让最内层管的话竖向没人负责，
     * 框会先按滚动前的几何冲过头，等外层列表自己滚上去再被拉回来
     */
    private fun followTo(newFocus: View) {
        // 同一次焦点变化里已经跟过这个目标（比如新页面列表上屏后的 refresh 补画），不再重复跟随。
        // 重复跟随会再次拍旧框快照：此时 currentRect 已跟到新位置、contentAlpha=0，旧框被覆盖，
        // CROSS_FADE/FADE 观感就是旧框瞬灭、新框从 0 淡入；FLY 不动 alpha，所以之前看不出闪
        if (newFocus === followedFocus) {
            return
        }
        val layers = chainOf(newFocus)
        if (layers.isEmpty()) {
            // 焦点提到列表层上了：触摸滑动进 touch mode 时 clearChildFocus 会把焦点
            // 从 item 上交给可聚焦的父级，落点可能是列表自己、包着列表的布局、整页 overlay。
            // 这些都不是焦点项，框上去是一整块，直接收掉
            if (isListContainer(newFocus)) {
                overlay.snapTo(null)
                return
            }
            // 接管后 overlay 的自动跟随是关着的：焦点落在受控列表之外（顶栏按钮、tab 条等）
            // 时要按默认跟随画，否则框会停在上一处不动。
            // 焦点在没登记的 RecyclerView 里也走这里：那条列表不参与滚动跟随，
            // 框按普通跟随走，滚动中的位移由 overlay 自己的逐帧贴合兜住
            overlay.followTo(newFocus)
            markFollowed(newFocus)
            return
        }
        val shift = shiftOf(layers)
        overlay.followToOffset(newFocus, shift.dx.toFloat(), shift.dy.toFloat())
        markFollowed(newFocus)
        predicted = predictedCenterOf(newFocus, shift.dx, shift.dy)
        // 普通列表的安置滚动在这里驱动；自安置列表 align 是空操作，滚动由列表自己发起
        layers.forEach { it.aligner.align(it.list, it.item) }
        // 焦点刚变时列表可能还没开始滚，排到下一帧确认一次
        overlay.post(::alignIfIdle)
    }

    /**
     * 记下已跟随的目标，同一次焦点变化里后续的 refresh 直接跳过。
     * 目标还没上屏量不出尺寸时不记账：这时 overlay 会忽略本次跟随，
     * 之后列表/overlay 补画 refresh 仍要能重试。
     * 首次切 tab 时新列表 attach 登记触发的 refresh 正好被挡住；
     * 页面恢复、目标延迟布局时未上屏不记账，保证 refresh 仍能补画上框
     */
    private fun markFollowed(target: View) {
        if (target.isShown && target.width > 0 && target.height > 0) {
            followedFocus = target
        }
    }

    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
        if (newState == RecyclerView.SCROLL_STATE_IDLE) {
            alignIfIdle()
        }
    }

    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
        // 补安置期间框跟着焦点项一起走
        val target = aligning ?: return
        overlay.snapTo(target)
    }

    /**
     * 所有列表都停稳后再核对一次
     *
     * 预测落点和实际对不上就把框放回焦点项上；焦点项没落在安置目标且还能朝那侧滚就补一次安置
     */
    private fun alignIfIdle() {
        val target = overlay.rootView.findFocus() ?: return
        if (lists.any { it.scrollState != RecyclerView.SCROLL_STATE_IDLE }) {
            return
        }
        if (!target.isShown) {
            return
        }
        val layers = chainOf(target)
        if (layers.isEmpty()) {
            return
        }

        val prediction = predicted
        if (prediction != null && !matchesPrediction(target, prediction)) {
            // 预测落点和实际对不上：先把框放回焦点项上，再看要不要补安置
            overlay.snapTo(target)
            predicted = null
        }

        if (alignAttempts < maxAlignAttempts) {
            // 逐层核对：内外两层各自有偏差就各自补一次，一轮只记一笔
            var aligned = false
            for (layer in layers) {
                val offset = layer.aligner.offsetOf(layer.list, layer.item)
                if (abs(offset) > tolerancePx && layer.aligner.canScrollToward(layer.list, offset) &&
                    layer.aligner.align(layer.list, layer.item)
                ) {
                    aligned = true
                }
            }
            if (aligned) {
                alignAttempts++
                aligning = target
                // 补安置会再滚一次，预测落点作废，之后由 [onScrolled] 带着框走
                predicted = null
                return
            }
        }
        aligning = null
    }

    /**
     * 焦点是否归本控制器管：整页飞框不看层级，只认同一个窗口。
     * 弹窗是独立窗口，不受页面这套跟随影响
     */
    private fun ownsFocus(target: View): Boolean = target.rootView === overlay.rootView

    /** 焦点项中心加上安置位移，得到的预测落点（窗口坐标） */
    private fun predictedCenterOf(target: View, dx: Int, dy: Int): IntArray {
        val center = centerOf(target)
        return intArrayOf(center[0] + dx, center[1] + dy)
    }

    /** 焦点项实际中心（窗口坐标） */
    private fun centerOf(target: View): IntArray {
        val location = IntArray(2)
        target.getLocationInWindow(location)
        val centerX = location[0] + (target.width * target.scaleX).toInt() / 2
        val centerY = location[1] + (target.height * target.scaleY).toInt() / 2
        return intArrayOf(centerX, centerY)
    }

    /** 焦点项是不是落在预测的落点上了 */
    private fun matchesPrediction(target: View, prediction: IntArray): Boolean {
        val actual = centerOf(target)
        return abs(actual[0] - prediction[0]) <= tolerancePx &&
            abs(actual[1] - prediction[1]) <= tolerancePx
    }

    /** 焦点链上的一层：一条列表 + 它的安置策略 + 该列表里包着焦点的那个 item */
    private class Layer(val list: RecyclerView, val aligner: ListAligner, val item: View)

    /**
     * 焦点是不是列表层的东西：某条受控列表本身、包着它的容器、或整页 overlay。
     *
     * 触摸滑动进 touch mode 后焦点会从 item 上提到这些 ViewGroup（可聚焦的父级接手焦点），
     * 它们代表不了一个焦点项，框上去会把整块区域框住，应该收掉而不是画
     */
    private fun isListContainer(view: View): Boolean {
        // 列表自己拿到焦点也收：RecyclerView 是容器，框上去是整块
        if (view === overlay || view is RecyclerView) {
            return true
        }
        for (list in lists) {
            var node = list.parent as? View
            while (node != null) {
                if (node === view) {
                    return true
                }
                node = node.parent as? View
            }
        }
        return false
    }

    /**
     * 焦点所在的整条列表链，由内到外。
     *
     * 嵌套（竖向货架 × 横向列表）时内外两层都收进来：每层只动自己那条轴，
     * 各滚各的；同一轴套多层时位移相加，与滚动实际的叠加方式一致
     */
    private fun chainOf(view: View): List<Layer> {
        val layers = mutableListOf<Layer>()
        var node = view.parent as? View
        while (node != null) {
            val list = node as? RecyclerView
            if (list != null && lists.any { it === list }) {
                val aligner = alignerProvider.alignerFor(list)
                if (aligner != null) {
                    // 列表滚的是 item，框跟的是焦点本身：焦点可能在 item 内部的子 view 上
                    layers.add(Layer(list, aligner, list.findContainingItemView(view) ?: view))
                }
            }
            node = node.parent as? View
        }
        return layers
    }

    /** 链上各层位移求和：每层只动自己那条轴，求和就是全部安置到位后的真实平移量 */
    private fun shiftOf(layers: List<Layer>): AlignShift {
        var dx = 0
        var dy = 0
        for (layer in layers) {
            val shift = layer.aligner.shiftOf(layer.list, layer.item)
            dx += shift.dx
            dy += shift.dy
        }
        return AlignShift(dx, dy)
    }

    companion object {
        /** 判定"已到位"的默认容差 */
        const val DEFAULT_TOLERANCE = 4

        /** 一次焦点移动里默认最多补几次安置 */
        const val DEFAULT_MAX_ATTEMPTS = 3
    }
}
