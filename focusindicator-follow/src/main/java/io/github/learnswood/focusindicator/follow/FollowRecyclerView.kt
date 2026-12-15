/**
 * @author learn-s-wood
 * @date 2026-12-02
 */
package io.github.learnswood.focusindicator.follow

import android.content.Context
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import io.github.learnswood.focusindicator.FocusIndicatorOverlay

/**
 * 属性化接入的列表：布局里写几条属性就参与整页飞框的滚动跟随，页面里不用再 new 控制器。
 *
 * ```
 * <io.github.learnswood.focusindicator.follow.FollowRecyclerView
 *     android:id="@+id/shelf"
 *     android:layout_width="match_parent"
 *     android:layout_height="wrap_content"
 *     app:fiFollowAxis="horizontal"
 *     app:fiFollowGravity="center"
 *     app:fiFollowMargin="24dp" />
 * ```
 *
 * 登记靠自发现：上屏时找到最近的 [FocusIndicatorOverlay] 就注册，摘下来就注销，
 * 所以 Adapter 里临时 new 出来的货架列表也能自动接上。嵌套时内外两层的列表都登记，
 * 一次焦点移动各层各管自己的轴，位移相加后框只飞一次。
 *
 * 前提是 overlay 已在列表首次上屏之前 attach 好；外扩的描边要越出列表边界时
 * 记得给列表开 `clipChildren="false"`，否则会被它自己裁掉
 */
open class FollowRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    /** 轴向，取值见 [AXIS_AUTO] 一组常量 */
    private val axis: Int

    /** 滚动轴上的对齐重力 */
    private val gravity: Gravity

    /** 距重力边的边距(px) */
    private val marginPx: Int

    /** 当前登记的 overlay，注销时清空 */
    private var bound: FocusIndicatorOverlay? = null

    /** 还允许在布局前重找几次 overlay，归零就放弃 */
    private var retryLeft = MAX_RETRY

    /** 推不出轴向只提醒一次，跟随是高频路径，别刷日志 */
    private var axisWarned = false

    /** 待选中的位置，NO_POSITION 表示没有 */
    private var pendingSelect = RecyclerView.NO_POSITION

    /** 等滚动停稳后把待选中的 item 落焦点 */
    private val selectWatcher = object : OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                settleSelect()
            }
        }
    }

    /** 待对齐的位置，不同焦点，NO_POSITION 表示没有 */
    private var pendingAlign = RecyclerView.NO_POSITION

    /** 等滚动停稳后把待对齐的 item 交给 ListAligner 安置 */
    private val alignWatcher = object : OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                settleAlign()
            }
        }
    }

    /** 上屏时 overlay 还没挂上：下一帧布局完再找一次 */
    private val registerRetry = object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            val tree = viewTreeObserver
            if (tree.isAlive) {
                tree.removeOnPreDrawListener(this)
            }
            retryLeft--
            // 这一帧的布局还没跑完，改滚动监听会打乱它；排到布局之后再登记
            // windowToken 代替 isAttachedToWindow()：后者要 API 19，库的 minSdk 是 17
            post { if (windowToken != null) lookUpOverlay() }
            return true
        }
    }

    init {
        val styled = context.obtainStyledAttributes(
            attrs, R.styleable.FollowRecyclerView, defStyleAttr, 0
        )
        axis = styled.getInt(R.styleable.FollowRecyclerView_fiFollowAxis, AXIS_AUTO)
        gravity = when (styled.getInt(R.styleable.FollowRecyclerView_fiFollowGravity, GRAVITY_CENTER)) {
            GRAVITY_START -> Gravity.START
            GRAVITY_END -> Gravity.END
            else -> Gravity.CENTER
        }
        marginPx = styled.getDimensionPixelSize(R.styleable.FollowRecyclerView_fiFollowMargin, 0)
        styled.recycle()
    }

    /**
     * 选中指定位置：目标 item 没挂出来就先用 smoothScrollToPosition 滚到它，再让 item 拿焦点。
     * 焦点一变就由整页跟随链路按 ListAligner 安置，和按键移焦点走同一条路
     */
    open fun setSelectedPosition(position: Int) {
        post {
            val count = adapter?.itemCount ?: 0
            if (position !in 0 until count) return@post
            val item = findViewHolderForAdapterPosition(position)?.itemView
            if (item != null) {
                focusItem(item)
                return@post
            }
            pendingSelect = position
            removeOnScrollListener(selectWatcher)
            addOnScrollListener(selectWatcher)
            smoothScrollToPosition(position)
        }
    }

    /**
     * 只把指定位置滚到 ListAligner 的对齐位，不抢焦点。
     * 目标 item 没挂出来先用 smoothScrollToPosition 滚到它，停稳后再交给 aligner 对位；
     * 焦点留在这条列表里时，停稳后控制器可能按旧焦点项补安置把它拉回去
     */
    open fun scrollToAlignedPosition(position: Int) {
        post {
            val count = adapter?.itemCount ?: 0
            if (position !in 0 until count) return@post
            val item = findViewHolderForAdapterPosition(position)?.itemView
            if (item != null) {
                val aligner = aligner()
                if (aligner == null) smoothScrollToPosition(position) else aligner.align(this, item)
                return@post
            }
            pendingAlign = position
            removeOnScrollListener(alignWatcher)
            addOnScrollListener(alignWatcher)
            smoothScrollToPosition(position)
        }
    }

    /** 当前选中位置：待选中滚动没停稳时先报目标位置，否则按焦点所在 item 反查；没有焦点返回 NO_POSITION */
    open fun getSelectedPosition(): Int {
        if (pendingSelect != RecyclerView.NO_POSITION) {
            return pendingSelect
        }
        val focused = findFocus() ?: return RecyclerView.NO_POSITION
        val item = findContainingItemView(focused) ?: return RecyclerView.NO_POSITION
        return getChildAdapterPosition(item)
    }

    /** 滚动停稳，item 已挂出来就落焦点 */
    private fun settleSelect() {
        if (pendingSelect == RecyclerView.NO_POSITION) return
        val position = pendingSelect
        pendingSelect = RecyclerView.NO_POSITION
        removeOnScrollListener(selectWatcher)
        findViewHolderForAdapterPosition(position)?.itemView?.let(::focusItem)
    }

    /** 滚动停稳，item 已挂出来就交给 aligner 对位 */
    private fun settleAlign() {
        if (pendingAlign == RecyclerView.NO_POSITION) return
        val position = pendingAlign
        pendingAlign = RecyclerView.NO_POSITION
        removeOnScrollListener(alignWatcher)
        val item = findViewHolderForAdapterPosition(position)?.itemView ?: return
        aligner()?.align(this, item)
    }

    /** 触摸模式下普通 requestFocus 会被拒，退一步用 requestFocusFromTouch 顺带退出触摸模式 */
    private fun focusItem(item: View) {
        if (!item.requestFocus()) item.requestFocusFromTouch()
    }

    /**
     * 当前配置对应的安置策略，fiFollowAxis 为 none 时返回 null。
     * 每次跟随都重算，LayoutManager 可能在登记之后才设。
     * 默认由属性拼出 GravityAligner，子类可重写换策略
     */
    open fun aligner(): ListAligner? {
        val horizontal = horizontalOf() ?: return null
        return GravityAligner(horizontal, gravity, marginPx)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lookUpOverlay()
    }

    override fun onDetachedFromWindow() {
        cancelRetry()
        pendingSelect = RecyclerView.NO_POSITION
        removeOnScrollListener(selectWatcher)
        pendingAlign = RecyclerView.NO_POSITION
        removeOnScrollListener(alignWatcher)
        unbind()
        super.onDetachedFromWindow()
    }

    /** 当前轴向，auto 时按 LayoutManager 推断 */
    protected open fun horizontalOf(): Boolean? = when (axis) {
        AXIS_HORIZONTAL -> true
        AXIS_VERTICAL -> false
        AXIS_NONE -> null
        else -> {
            val inferred = inferHorizontal()
            if (inferred == null && !axisWarned) {
                axisWarned = true
                Log.w(TAG, "fiFollowAxis=auto 推断不出轴向，按纵向处理；自定义 LayoutManager 请显式写 fiFollowAxis")
            }
            inferred ?: false
        }
    }

    private fun inferHorizontal(): Boolean? = when (val manager = layoutManager) {
        is LinearLayoutManager -> manager.orientation == LinearLayoutManager.HORIZONTAL
        is StaggeredGridLayoutManager -> manager.orientation == StaggeredGridLayoutManager.HORIZONTAL
        else -> null
    }

    private fun lookUpOverlay() {
        if (axis == AXIS_NONE || bound != null) {
            return
        }
        val overlay = findOverlay()
        if (overlay == null) {
            if (retryLeft > 0) {
                scheduleRetry()
            } else {
                Log.w(TAG, "没找到 FocusIndicatorOverlay，列表不参与跟随；先把 overlay attach 到页面上")
            }
            return
        }
        if (bound === overlay) {
            return
        }
        bindTo(overlay)
    }

    /**
     * 找管自己的 overlay。
     *
     * 先沿 parent 链找：overlay 直接放进页面布局（`overlay.attach(root)`）时它在链上。
     * 找不到再从窗口根向下搜一遍：常见挂法是 `overlay.attach(activity)`，
     * 这时 overlay 是内容层的兄弟节点，不在自己的 parent 链上
     */
    private fun findOverlay(): FocusIndicatorOverlay? {
        var node = parent
        while (node != null) {
            if (node is FocusIndicatorOverlay) {
                return node
            }
            node = node.parent
        }
        return searchOverlay(rootView as? ViewGroup)
    }

    /**
     * 从窗口根往下找页面上的 overlay。
     *
     * 跳过列表子树：overlay 是整页级的，不会长在 RecyclerView 的 item 里，
     * 而列表子树在滚动过程中可能很深，白扫一遍会拖慢上屏
     */
    private fun searchOverlay(root: ViewGroup?): FocusIndicatorOverlay? {
        root ?: return null
        for (index in 0 until root.childCount) {
            val child = root.getChildAt(index)
            if (child is FocusIndicatorOverlay) {
                return child
            }
            if (child is RecyclerView) {
                continue
            }
            if (child is ViewGroup) {
                searchOverlay(child)?.let { return it }
            }
        }
        return null
    }

    private fun bindTo(overlay: FocusIndicatorOverlay) {
        unbind()
        bound = overlay
        FollowDispatcher.of(overlay).register(this)
    }

    private fun unbind() {
        bound?.let { FollowDispatcher.of(it).unregister(this) }
        bound = null
    }

    private fun scheduleRetry() {
        viewTreeObserver.addOnPreDrawListener(registerRetry)
    }

    private fun cancelRetry() {
        val tree = viewTreeObserver
        if (tree.isAlive) {
            tree.removeOnPreDrawListener(registerRetry)
        }
        retryLeft = MAX_RETRY
    }

    private companion object {

        const val TAG = "FollowRecyclerView"

        /** 轴向：从 LayoutManager 推断 */
        const val AXIS_AUTO = 0

        /** 轴向：纵向（含多列网格） */
        const val AXIS_VERTICAL = 1

        /** 轴向：横向 */
        const val AXIS_HORIZONTAL = 2

        /** 不参与跟随 */
        const val AXIS_NONE = 3

        const val GRAVITY_START = 0
        const val GRAVITY_CENTER = 1
        const val GRAVITY_END = 2

        /** 上屏后最多再等几帧找 overlay */
        const val MAX_RETRY = 3
    }
}
