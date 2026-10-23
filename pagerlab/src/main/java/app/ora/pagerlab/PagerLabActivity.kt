package app.ora.pagerlab

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import kotlin.random.Random

/**
 * Stand-in for Reels/Shorts. Intent extras:
 *  - mode = "pager" (default) | "feed"
 *  - steps = N  → drive the list by itself, N moves, and log the ground truth
 *
 * In auto pager mode roughly one move in six is a swipe *back* (rewatching), which the
 * counter must not count again. Ground truth = number of pages reached for the first time.
 */
class PagerLabActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private val rng = Random(42)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val feed = intent.getStringExtra("mode") == "feed"
        val steps = intent.getIntExtra("steps", 0)
        if (feed) {
            val list = RecyclerView(this).apply {
                layoutManager = LinearLayoutManager(this@PagerLabActivity)
                adapter = Pages(rowHeight = 360)
            }
            setContentView(list)
            if (steps > 0) autoFeed(list, steps)
        } else {
            val pager = ViewPager2(this).apply {
                orientation = ViewPager2.ORIENTATION_VERTICAL
                adapter = Pages(rowHeight = ViewGroup.LayoutParams.MATCH_PARENT)
            }
            setContentView(pager)
            if (steps > 0) autoPager(pager, steps)
        }
    }

    private fun autoPager(pager: ViewPager2, steps: Int) {
        var done = 0
        var furthest = 0
        fun next() {
            if (done == steps) {
                Log.i(TAG, "DONE mode=pager moves=$steps truth=$furthest")
                return
            }
            val back = pager.currentItem > 0 && rng.nextInt(6) == 0
            pager.setCurrentItem(pager.currentItem + if (back) -1 else 1, true)
            furthest = maxOf(furthest, pager.currentItem)
            done++
            // People don't swipe on a metronome: 0.5–2.5 s per video, sometimes quicker.
            main.postDelayed(::next, 500L + rng.nextLong(2_000))
        }
        main.postDelayed(::next, 1_500)
    }

    private fun autoFeed(list: RecyclerView, steps: Int) {
        var done = 0
        fun next() {
            if (done == steps) {
                Log.i(TAG, "DONE mode=feed moves=$steps truth=0")
                return
            }
            list.smoothScrollBy(0, 400 + rng.nextInt(600))
            done++
            main.postDelayed(::next, 600L + rng.nextLong(800))
        }
        main.postDelayed(::next, 1_500)
    }

    private class Pages(private val rowHeight: Int) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val colors = intArrayOf(0xFF2F5D50.toInt(), 0xFFC0694A.toInt(), 0xFF3F6E8C.toInt(), 0xFF94607F.toInt())
        override fun getItemCount() = 500
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val tv = TextView(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, rowHeight)
                gravity = Gravity.CENTER
                textSize = 48f
                setTextColor(Color.WHITE)
            }
            return object : RecyclerView.ViewHolder(tv) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            (holder.itemView as TextView).apply {
                text = "${position + 1}"
                setBackgroundColor(colors[position % colors.size])
            }
        }
    }

    private companion object {
        const val TAG = "PagerLab"
    }
}
