package id.ac.stmi.mobileproject

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.animation.GridLayoutAnimationController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * RecyclerView untuk gridLayoutAnimation. RecyclerView biasa tidak memberi posisi
 * baris/kolom ke tiap item, sehingga aplikasi crash (ClassCastException).
 */
class GridAnimationRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : RecyclerView(context, attrs) {

    override fun attachLayoutAnimationParameters(
        child: View,
        params: ViewGroup.LayoutParams,
        index: Int,
        count: Int
    ) {
        val grid = layoutManager as? GridLayoutManager
        if (grid == null || adapter == null) {
            super.attachLayoutAnimationParameters(child, params, index, count)
            return
        }
        val animation = params.layoutAnimationParameters as? GridLayoutAnimationController.AnimationParameters
            ?: GridLayoutAnimationController.AnimationParameters().also { params.layoutAnimationParameters = it }
        val columns = grid.spanCount
        animation.count = count
        animation.index = index
        animation.columnsCount = columns
        animation.rowsCount = (count + columns - 1) / columns
        animation.column = index % columns
        animation.row = index / columns
    }
}
