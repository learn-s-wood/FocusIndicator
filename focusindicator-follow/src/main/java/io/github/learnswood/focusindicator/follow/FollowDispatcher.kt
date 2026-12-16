/**
 * @author learn-s-wood
 * @date 2026-12-02
 */
package io.github.learnswood.focusindicator.follow

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import io.github.learnswood.focusindicator.FocusIndicatorOverlay
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * 单个 overlay 的跟随调度器：收集属性声明的列表，统一交给 [OverlayFollowController] 编排。
 *
 * 由 [FollowRecyclerView] 自动取用，页面不用持有。实例按 overlay 存在模块内的弱引用表里，
 * 表不反向强引用 overlay，所以既不占 `android:tag`，也不会拖住已经离屏的页面。
 *
 * 列表全部注销时自己退场：撤掉控制器、把自动跟随还给 overlay。否则页面上非列表区域的
 * 焦点框再也不画。只在主线程访问。
 */
internal class FollowDispatcher private constructor(
    private val overlayRef: WeakReference<FocusIndicatorOverlay>
) {

    /** 控制器只在 overlay 在窗口上时存在；离屏就销毁，别让它长期强引用 overlay */
    private var controller: OverlayFollowController? = null

    /** 登记中的列表，去重靠它；列表摘掉时同步移除 */
    private val lists = mutableListOf<RecyclerView>()

    /** overlay 会先摘下来再挂回去（换宿主、窗口重建），每次挂回都换一个 ViewTreeObserver */
    private val overlayAttachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            if (lists.isEmpty()) {
                return
            }
            controller()?.apply {
                attach()
                // 布局还没跑完，这会儿量出来的外形是空的；排到下一帧再补画
                v.post { refresh() }
            }
        }

        override fun onViewDetachedFromWindow(v: View) {
            controller?.detach()
            controller = null
        }
    }

    init {
        overlayRef.get()?.addOnAttachStateChangeListener(overlayAttachment)
    }

    fun register(list: RecyclerView) {
        if (lists.any { it === list }) {
            return
        }
        val target = controller() ?: return
        lists.add(list)
        target.addList(list)
        // 控制器一接管就收起了框；焦点可能已经在列表里，排到布局之后再补画一次。
        // 注意：若此刻焦点刚在别处变化过（如切 tab 新建页面，焦点停在 tab 条上），
        // 这次 refresh 会和全局焦点回调排的 follow 落到同一帧；由控制器按 followedFocus 去重，
        // 避免重复跟随覆盖 CROSS_FADE/FADE 的旧框快照导致闪烁
        list.post {
            if (lists.any { it === list }) {
                controller?.refresh()
            }
        }
    }

    fun unregister(list: RecyclerView) {
        if (!lists.remove(list)) {
            return
        }
        controller?.removeList(list)
        if (lists.isEmpty()) {
            release()
        }
    }

    /** 列表全走光了：控制器退场，自动跟随还给 overlay，顺手把当前焦点补画上 */
    private fun release() {
        controller?.detach()
        controller = null
        val overlay = overlayRef.get() ?: return
        overlay.removeOnAttachStateChangeListener(overlayAttachment)
        if (dispatchers[overlay] === this) {
            dispatchers.remove(overlay)
        }
        overlay.setAutoFollow(true)
        overlay.post { overlay.requestSnap() }
    }

    private fun controller(): OverlayFollowController? {
        controller?.let { return it }
        val overlay = overlayRef.get() ?: return null
        val created = OverlayFollowController(
            overlay,
            emptyList(),
            // 每次取策略都重算：LayoutManager 可能在登记之后才设，轴向得跟着走
            AlignerProvider { (it as? FollowRecyclerView)?.aligner() }
        )
        // 用 windowToken 判在窗口上：isAttachedToWindow() 要 API 19，库的 minSdk 是 17
        if (overlay.windowToken != null) {
            created.attach()
        }
        controller = created
        return created
    }

    companion object {

        /** overlay → 调度器。键弱引用、值也不强引用键，页面离屏后自动清掉 */
        private val dispatchers = WeakHashMap<FocusIndicatorOverlay, FollowDispatcher>()

        fun of(overlay: FocusIndicatorOverlay): FollowDispatcher {
            dispatchers[overlay]?.let { return it }
            val created = FollowDispatcher(WeakReference(overlay))
            dispatchers[overlay] = created
            return created
        }
    }
}
