/**
 * @author learn-s-wood
 * @date 2026-11-17
 */
package io.github.learnswood.focusindicator.demo

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * 网格场景的最小 adapter。
 * item 只需要 focusable，焦点指示由外层 [io.github.learnswood.focusindicator.FocusIndicatorLayout] 统一绘制，
 * adapter 里不需要维护任何"选中/焦点"状态或 selector。
 */
class GridAdapter(
    items: List<String>,
    private val itemLayout: Int = R.layout.item_grid_card
) : RecyclerView.Adapter<GridAdapter.Holder>() {

    private var items: List<String> = items

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(itemLayout, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.text.text = items[position]
    }

    override fun getItemCount(): Int = items.size

    /**
     * 换一批数据。复用 adapter 实例，列表的滚动位置才能留住。
     *
     * 整行固定十来个项目，算 diff 不比全量刷新便宜，就不引 DiffUtil 了
     */
    @SuppressLint("NotifyDataSetChanged")
    fun submit(newItems: List<String>) {
        if (items === newItems) {
            return
        }
        items = newItems
        notifyDataSetChanged()
    }

    class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val text: TextView = itemView.findViewById(R.id.cardText)
    }
}
