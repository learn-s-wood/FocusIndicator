/**
 * @author learn-s-wood
 * @date 2026-12-02
 */
package io.github.learnswood.focusindicator.demo

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.learnswood.focusindicator.FocusIndicatorOverlay
import io.github.learnswood.focusindicator.follow.FollowRecyclerView

/**
 * Overlay + 滚动列表：跟随全部由 FollowRecyclerView 的属性声明，页面里没有控制器代码。
 *
 * 验证点：焦点换格时框飞向安置落点、列表同时滚，观感焦点不动；竖向列表里嵌横向货架时，
 * 内外两层各管一轴、位移相加后框只飞一次，不会先冲过头再闪回。框画在内容层，能越出 RecyclerView 边界。
 */
class OverlayListDemoActivity : Activity() {

    /** 首次落焦点只做一次，来回切窗口不重置 */
    private var hasInitialFocus = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_overlay_list)

        val overlay = FocusIndicatorOverlay(this)
        // 卡片自带背景，只画顶层描边；外扩 4dp 用来验证框能越出列表边界
        overlay.defaultStyle()
            .front()
            .stroke(Color.WHITE, dp(2))
            .cornerAuto()
            .padding(dp(4))
        overlay.attach(this)

        // 跟随策略全在布局属性上，这里只剩各列表自己的排版与数据
        val grid = findViewById<RecyclerView>(R.id.ovListGrid)
        grid.layoutManager = GridLayoutManager(this, GRID_SPAN_COUNT)
        grid.adapter = GridAdapter(List(GRID_ITEM_COUNT) { position -> "卡片 ${position + 1}" })

        val stack = findViewById<RecyclerView>(R.id.ovShelfStack)
        stack.layoutManager = LinearLayoutManager(this)
        stack.adapter = ShelfStackAdapter(
            List(SHELF_ROW_COUNT) { row ->
                List(SHELF_ITEM_COUNT) { column -> "货架${row + 1}-${column + 1}" }
            }
        )
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // 临时验证用：1 选中网格末项、2 选中货架末行
        when (keyCode) {
            KeyEvent.KEYCODE_1 -> {
                findViewById<FollowRecyclerView>(R.id.ovListGrid).setSelectedPosition(GRID_ITEM_COUNT - 1)
                return true
            }
            KeyEvent.KEYCODE_2 -> {
                findViewById<FollowRecyclerView>(R.id.ovShelfStack).setSelectedPosition(SHELF_ROW_COUNT - 1)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !hasInitialFocus) {
            hasInitialFocus = true
            // 从触摸模式打开时普通 requestFocus 会被拒，这里一并退出 touch mode
            findViewById<View>(R.id.ovListGrid).requestFocusFromTouch()
        }
    }

    private fun dp(value: Int): Float = value * resources.displayMetrics.density

    private companion object {
        const val GRID_SPAN_COUNT = 4
        const val GRID_ITEM_COUNT = 16
        const val SHELF_ROW_COUNT = 6
        const val SHELF_ITEM_COUNT = 16
    }
}
