package com.redstar.redefinencm

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BottomTabsTest {
    private val context = RuntimeEnvironment.getApplication()
    private val tabs = BottomTabs(context, hardSlim = false)
    private val source = listOf(BottomTab("1", "推荐"), BottomTab("2", "直播"), BottomTab("3", "我的"))
    private fun BottomTabs.applyTo(rows: List<*> = source) = filter(rows) { it as? BottomTab }

    @Test fun blockListKeepsNewItemsAndTheRunningPagerIsStable() {
        assertSame(source, tabs.applyTo())
        tabs.select("2", true)
        assertTrue(tabs.editor.value.pending)
        assertSame(source, tabs.applyTo())
        val next = BottomTabs(context, hardSlim = false)
        assertFalse(next.editor.value.detected)
        val result = next.applyTo(source.reversed() + BottomTab("4", "播客"))
        assertEquals(listOf("3", "1", "4"), result.map { (it as BottomTab).id })
        assertSame(source.last(), result.first())
        assertEquals(4, next.editor.value.tabs.size)
    }

    @Test fun changingModesComplementsSelectionAndKeepsPreview() {
        tabs.applyTo()
        tabs.select("2", true)
        val before = tabs.editor.value.preview
        tabs.mode(true)
        assertEquals(setOf("1", "3"), tabs.editor.value.rule.selected)
        assertEquals(before, tabs.editor.value.preview)
        assertEquals(before, BottomTabs(context, hardSlim = false).applyTo(source + BottomTab("4", "其他")))
        tabs.mode(false)
        assertEquals(setOf("2"), tabs.editor.value.rule.selected)
        assertEquals(before, tabs.editor.value.preview)
    }

    @Test fun cannotRemoveLastTabAndUnknownReplacementFallsBackToOriginal() {
        tabs.applyTo()
        source.forEach { tabs.select(it.id, true) }
        assertEquals(source.takeLast(1), tabs.editor.value.preview)
        tabs.mode(true)
        tabs.select("3", false)
        assertEquals(setOf("3"), tabs.editor.value.rule.selected)
        val next = BottomTabs(context, hardSlim = false)
        val changed = source.take(2)
        assertSame(changed, next.applyTo(changed))
        assertTrue(next.editor.value.fallback)
        next.reset()
        assertSame(source, BottomTabs(context, hardSlim = false).applyTo())
    }

    @Test fun hostRequiredPagesSurviveBothModesAndNeverMove() {
        val original = listOf(BottomTab("main", "首页"), BottomTab("look", "直播"), BottomTab("mine", "我的"))
        tabs.applyTo(original)
        original.forEach { tabs.select(it.id, true) }
        assertEquals(setOf("look"), tabs.editor.value.rule.selected)
        val required = listOf(original.first(), original.last())
        assertEquals(required, BottomTabs(context, hardSlim = false).applyTo(original))
        tabs.mode(true)
        tabs.select("mine", false)
        tabs.select("main", false)
        assertEquals(required, BottomTabs(context, hardSlim = false).applyTo(original))
        assertTrue(required.all { tabs.editor.value.locked(it) })
        tabs.reset()
        assertSame(original, BottomTabs(context, hardSlim = false).applyTo(original))
    }

    @Test fun invalidAndDuplicateModelsNeverCorruptTheRecognizedList() {
        tabs.applyTo()
        tabs.select("2", true)
        val next = BottomTabs(context, hardSlim = false)
        for (rows in listOf(source + source, source + listOf(null), source + BottomTab("", "空"),
            source + BottomTab("x", " "), emptyList())) {
            assertSame(rows, next.applyTo(rows))
            assertEquals(source, next.editor.value.tabs)
        }
        assertSame(source, next.filter(source) { error("unknown model") })
    }
}
