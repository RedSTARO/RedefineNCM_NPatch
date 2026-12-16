package com.redstar.redefinencm

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

internal data class BottomTab(val id: String, val label: String) {
    val required get() = id == "main" || id == "mine"
}

internal data class TabRule(val allowList: Boolean = false, val selected: Set<String> = emptySet()) {
    fun keeps(tab: BottomTab) = tab.required || (tab.id in selected) == allowList
}

internal data class TabEditor(
    val tabs: List<BottomTab>, val rule: TabRule, val active: TabRule, val detected: Boolean = false,
) {
    val visible = tabs.filter(rule::keeps)
    val fallback = tabs.isNotEmpty() && visible.isEmpty()
    val preview = if (fallback) tabs else visible
    val pending get() = active != rule
    fun locked(tab: BottomTab) = tab.required || (!fallback && visible.singleOrNull() == tab)
}

/** Freeze the active rule until a new process: the pager and navigation can read at different times. */
internal class BottomTabs(context: Context) {
    private val prefs = context.getSharedPreferences("com.redstar.redefinencm.tabs", Context.MODE_PRIVATE)
    private val idPattern = Regex("[a-zA-Z0-9_.:-]{1,96}")
    private val active = runCatching {
        TabRule(prefs.getBoolean("allow", false), prefs.getStringSet("selected", null).orEmpty().toSet())
    }.getOrDefault(TabRule())
    private val state = MutableStateFlow(TabEditor(load(), active, active))
    val editor = state.asStateFlow()

    private fun valid(tabs: List<BottomTab>) = tabs.size in 1..24 && tabs.distinctBy { it.id }.size == tabs.size &&
        tabs.all { idPattern.matches(it.id) && it.label.length in 1..48 && it.label.isNotBlank() && !it.label.any(Char::isISOControl) }

    private fun load(): List<BottomTab> = runCatching {
        val array = JSONArray(prefs.getString("items", null) ?: "[]")
        require(array.length() <= 24)
        List(array.length()) { i -> array.getJSONArray(i).let { BottomTab(it.getString(0), it.getString(1)) } }
            .takeIf(::valid).orEmpty()
    }.getOrDefault(emptyList())

    @Synchronized private fun observe(tabs: List<BottomTab>) {
        val old = state.value
        if (tabs != old.tabs) {
            val data = JSONArray()
            tabs.forEach { data.put(JSONArray().put(it.id).put(it.label)) }
            prefs.edit().putString("items", data.toString()).apply()
        } else if (old.detected) return
        state.value = old.copy(tabs = tabs, detected = true)
    }

    fun filter(source: List<*>, read: (Any) -> BottomTab?): List<*> {
        if (source.size !in 1..24) return source
        val tabs = try { source.map { row -> row?.let(read) ?: return source } }
            catch (_: Exception) { return source } catch (_: LinkageError) { return source }
        if (!valid(tabs)) return source
        observe(tabs)
        val keep = tabs.indices.filter { active.keeps(tabs[it]) }
        if (keep.isEmpty() || keep.size == source.size) return source
        return keep.mapTo(ArrayList()) { source[it] }
    }

    private fun save(rule: TabRule) {
        if (state.value.rule == rule) return
        prefs.edit().putBoolean("allow", rule.allowList).putStringSet("selected", rule.selected).apply()
        state.value = state.value.copy(rule = rule)
    }

    @Synchronized fun mode(allowList: Boolean) {
        val current = state.value
        if (allowList == current.rule.allowList || current.tabs.isEmpty()) return
        val selected = current.tabs.filter { (it in current.preview) == allowList }.map { it.id }.toSet()
        save(TabRule(allowList, selected))
    }

    @Synchronized fun select(id: String, checked: Boolean) {
        val current = state.value
        if (current.tabs.none { it.id == id && !it.required }) return
        val ids = current.rule.selected
        val next = current.rule.copy(selected = if (checked) ids + id else ids - id)
        if (current.tabs.any(next::keeps)) save(next)
    }

    @Synchronized fun reset() = save(TabRule())
}
