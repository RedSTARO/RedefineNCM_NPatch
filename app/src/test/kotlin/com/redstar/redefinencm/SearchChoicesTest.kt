package com.redstar.redefinencm

import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchChoicesTest {
    private fun gates(vararg disabled: Int) = object : SlimGates {
        override fun off(number: Int) = number in disabled
    }

    @Test fun chartIsRestoredWhenReusedAndOtherChartsStayVisible() {
        val context = RuntimeEnvironment.getApplication()
        val row = FrameLayout(context)
        val labels = listOf("热搜榜", "新歌榜").map { name ->
            val title = TextView(context).apply { text = name }
            val header = FrameLayout(context).apply {
                isClickable = true
                addView(FrameLayout(context).apply { addView(title) })
            }
            row.addView(FrameLayout(context).apply { addView(header) })
            title
        }
        val hidden = mutableMapOf<View, Int>()
        filterHotRank(row, true, hidden)
        assertEquals(View.GONE, row.getChildAt(0).visibility)
        assertEquals(View.VISIBLE, row.getChildAt(1).visibility)
        labels.first().text = "原创榜"
        filterHotRank(row, true, hidden)
        assertEquals(View.VISIBLE, row.getChildAt(0).visibility)
        labels.first().text = "热搜榜"
        filterHotRank(row, true, hidden)
        filterHotRank(row, false, hidden)
        assertTrue(hidden.isEmpty())
        assertEquals(View.VISIBLE, row.getChildAt(0).visibility)
    }

    @Test fun resultGroupsRemainIndependentAndDoNotRewriteInput() {
        val input = JSONArray()
        for (kind in listOf("video", "song", "other")) input.put(JSONObject().put("blockCode", "search_block_$kind"))
        val args = listOf(input, "q", "", "")
        for (choice in listOf(27, 28)) {
            val copy = filteredSearchResults(args, gates(choice))!!
            assertEquals(2, (copy[0] as JSONArray).length())
            assertSame(input.get(if (choice == 27) 1 else 0), (copy[0] as JSONArray).get(0))
            assertEquals(args.drop(1), copy.drop(1))
        }
        assertNull(filteredSearchResults(args, gates()))
        assertEquals(3, input.length())
    }
}
