package com.redstar.redefinencm

import android.content.Context
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.XposedFrameworkError
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Hook adapters supply only bounded, non-personal feature labels. Never persist arguments. */
internal interface SlimGates {
    fun off(number: Int): Boolean = false
    fun after(method: Method, intercept: (Any?, List<Any?>) -> Unit) {}
    fun blocked(id: String, group: String, title: String, evidence: String): Boolean = false
    fun before(method: Method, intercept: (Any?, List<Any?>) -> Boolean) {}
    fun override(method: Method, intercept: (Any?, List<Any?>) -> Any?) {}
    fun replaceArgs(method: Method, intercept: (Any?, List<Any?>) -> List<Any?>?) {}
    fun filterResult(method: Method, filter: (Any?) -> Any?) {}
}

internal data class SlimItem(
    val id: String, val group: String, val title: String, val evidence: String,
    val blocked: Boolean, val seen: Boolean,
) {
    val stage: String get() = when {
        id.startsWith("home.") -> "卡片解析前"
        id.startsWith("drawer.") || id.startsWith("mine.") -> "列表绑定前"
        id.startsWith("web.") -> "网页预热前"
        id == "player.comment_guide" || id == "search.keyword_list" -> "请求前"
        id.startsWith("player.") -> "引导创建前"
        id == "search.start_ad" -> "广告参数绑定前"
        id == "search.bar_keyword" -> "热词刷新前"
        id == "promo.full_egg" || id == "promo.rotate_gallery" -> "活动检查前"
        else -> "业务调用前"
    }

    fun matches(query: String): Boolean {
        val text = "$group$title$evidence$id".filter(Char::isLetterOrDigit)
        return query.split(' ', '　').all { token ->
            text.contains(token.filter(Char::isLetterOrDigit), ignoreCase = true)
        }
    }
}

/** One registry per host process, shared between the hook threads and the two settings routes. */
internal class SlimStore(context: Context, val hardSlim: Boolean = BuildConfig.HARD_SLIM) {
    private val prefs = context.getSharedPreferences("com.redstar.redefinencm.slim", Context.MODE_PRIVATE)
    private val choices = slimChoices.associateBy { it.id }
    private val disabled = MutableStateFlow(slimChoices.filter { prefs.getBoolean("off:${it.id}", false) }
        .mapTo(mutableSetOf()) { it.number }.toSet())
    val disabledChoices = disabled.asStateFlow()
    var minePage: java.lang.ref.WeakReference<MineHeader>? = null
    fun off(number: Int) = number in disabled.value
    val bottomTabs = BottomTabs(context, hardSlim, disabled.value)

    @Synchronized fun setChoice(number: Int, blocked: Boolean) {
        val choice = slimChoices.firstOrNull { it.number == number } ?: return
        if (off(number) == blocked) return
        prefs.edit().putBoolean("off:${choice.id}", blocked).apply()
        disabled.value = if (blocked) disabled.value + number else disabled.value - number
    }
    private val items = linkedMapOf<String, SlimItem>()
    private val state = MutableStateFlow<List<SlimItem>>(emptyList())
    val entries = state.asStateFlow()
    private val key = Regex("[a-zA-Z0-9_.-]{1,96}")

    // Apply before discovery, persistence or the registry limit. Fixed exclusions are not
    // editable preferences; a reset or an upgrade from a normal build cannot re-enable them.
    private fun forced(id: String) = hardSlim && (id.startsWith("promo.") || when (id) {
        "web.ad_preload", "search.start_ad", "player.ad_bubble", "player.live_bubble",
        "home.banner", "home.promotion", "home.mlog", "home.video", "home.live", "home.artist_live",
        "drawer.mlog", "drawer.live", "mine.mlog", "mine.live", "mine.banner", "mine.vip_banner",
        "mine.video_live", "mine.audio_live", "mine.party_live" -> true
        else -> false
    })

    init {
        val values = prefs.all
        for ((name, value) in values) {
            if (!name.startsWith("item:") || value !is String || value.length > 480) continue
            val id = name.removePrefix("item:")
            val parts = value.split('\n')
            if (!key.matches(id) || forced(id) || parts.size != 3 || items.size >= LIMIT) continue
            items[id] = SlimItem(id, parts[0], parts[1], parts[2], values["off:$id"] == true, false)
        }
        publish()
    }

    private fun publish() {
        state.value = items.values.sortedWith(compareBy(SlimItem::group, SlimItem::title, SlimItem::id))
    }

    @Synchronized fun record(id: String, group: String, title: String, evidence: String): Boolean {
        if (forced(id)) return true
        if (choices.containsKey(id)) return off(choices.getValue(id).number)
        if (parentChoice(id)?.let(::off) == true || (id == "web.ad_preload" && off(44))) return true
        val old = items[id]
        if (old?.seen == true && (old.evidence == evidence || old.evidence.contains(evidence))) return old.blocked
        if (old == null && (items.size >= LIMIT || !key.matches(id))) return false
        val fields = listOf(group, title, evidence)
        if (group.length !in 1..32 || title.length !in 1..64 || evidence.length !in 1..120 ||
            fields.any { text -> text.any { it.isISOControl() } }) return false
        // Keep up to three distinct reasons, e.g. a stable type and a fuzzy title on another card.
        val reasons = if (old?.seen == true) {
            val known = old.evidence.split("；")
            if (known.size >= 3) return old.blocked
            old.evidence + "；" + evidence
        } else evidence
        val item = SlimItem(id, group, title, reasons, old?.blocked == true, true)
        if (old?.copy(seen = true) != item) {
            prefs.edit().putString("item:$id", "$group\n$title\n$reasons").apply()
        }
        items[id] = item
        publish()
        return item.blocked
    }

    @Synchronized fun setBlocked(id: String, blocked: Boolean) {
        choices[id]?.let { return setChoice(it.number, blocked) }
        val old = items[id] ?: return
        if (old.blocked == blocked) return
        prefs.edit().putBoolean("off:$id", blocked).apply()
        items[id] = old.copy(blocked = blocked)
        publish()
    }

    @Synchronized fun reset() {
        val edit = prefs.edit()
        for (choice in slimChoices) edit.remove("off:${choice.id}")
        disabled.value = emptySet()
        for ((id, item) in items) {
            if (item.blocked) {
                edit.remove("off:$id")
                items[id] = item.copy(blocked = false)
            }
        }
        edit.apply()
        publish()
    }

    private companion object { const val LIMIT = 256 }
}

/** Fail open only for adapter failures. Host calls (including throwing calls) execute at most once. */
internal class HookGates(
    private val store: SlimStore,
    private val register: (Method, XposedInterface.Hooker) -> Unit,
) : SlimGates {
    private val targets = mutableSetOf<Method>()
    override fun off(number: Int) = store.off(number)
    override fun blocked(id: String, group: String, title: String, evidence: String) =
        store.record(id, group, title, evidence)

    private inline fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (_: Exception) { null } catch (_: LinkageError) { null } catch (_: XposedFrameworkError) { null }

    private fun bind(method: Method, callback: XposedInterface.Hooker) {
        if (method.declaringClass.classLoader == null || Modifier.isAbstract(method.modifiers) ||
            Modifier.isNative(method.modifiers) || !targets.add(method)) return
        attempt { register(method, callback) }
    }

    override fun after(method: Method, intercept: (Any?, List<Any?>) -> Unit) {
        bind(method) { chain ->
            val original = chain.proceed()
            attempt { intercept(chain.thisObject, chain.args) }
            original
        }
    }

    override fun before(method: Method, intercept: (Any?, List<Any?>) -> Boolean) {
        if (method.returnType != Void.TYPE) return
        bind(method) { chain ->
            if (attempt { intercept(chain.thisObject, chain.args) } == true) null else chain.proceed()
        }
    }

    override fun override(method: Method, intercept: (Any?, List<Any?>) -> Any?) {
        if (method.returnType == Void.TYPE) return
        bind(method) { chain ->
            val value = attempt { intercept(chain.thisObject, chain.args) }
            if (value != null && method.returnType.accepts(value)) value else chain.proceed()
        }
    }

    override fun replaceArgs(method: Method, intercept: (Any?, List<Any?>) -> List<Any?>?) {
        val types = method.parameterTypes
        bind(method) { chain ->
            val args = attempt {
                intercept(chain.thisObject, chain.args)?.toTypedArray()?.takeIf { values ->
                    values.size == types.size && types.indices.all { types[it].accepts(values[it]) }
                }
            }
            if (args == null) chain.proceed() else chain.proceed(args)
        }
    }

    override fun filterResult(method: Method, filter: (Any?) -> Any?) {
        if (method.returnType == Void.TYPE) return
        bind(method) { chain ->
            val original = chain.proceed()
            attempt { filter(original) }?.takeIf { method.returnType.accepts(it) } ?: original
        }
    }

    private fun Class<*>.accepts(value: Any?): Boolean = when {
        value == null -> !isPrimitive
        isPrimitive -> kotlin.javaObjectType.isInstance(value)
        else -> isInstance(value)
    }
}
