/**
 * @author learn-s-wood
 * @date 2026-12-02
 */
package io.github.learnswood.focusindicator.demo

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * 嵌套场景：竖向列表的每个 item 是一条横向 FollowRecyclerView。
 *
 * 两个列表的跟随策略都写在布局属性里，这里只负责把数据铺进去 ——
 * 外层竖向、内层横向各管各的轴，焦点落在哪个货架里就由哪个货架安置。
 */
class ShelfStackAdapter(
    private val rows: List<List<String>>
) : RecyclerView.Adapter<ShelfStackAdapter.Holder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val row = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_overlay_shelf, parent, false) as RecyclerView
        row.layoutManager = LinearLayoutManager(parent.context, RecyclerView.HORIZONTAL, false)
        // adapter 跟着 holder 复用：每次 bind 都换一个新实例会把货架的横向位置冲回 0
        row.adapter = GridAdapter(emptyList(), R.layout.item_shelf_card)
        return Holder(row)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        (holder.row.adapter as GridAdapter).submit(rows[position])
    }

    override fun getItemCount(): Int = rows.size

    class Holder(val row: RecyclerView) : RecyclerView.ViewHolder(row)
}
