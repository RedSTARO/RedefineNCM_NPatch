package com.redstar.redefinencm

import java.lang.reflect.Modifier
import java.util.IdentityHashMap

// 9.6.43 hg0.h.a accepts 2–5 pages including main and mine. The pager's createFragment
// handles precisely these route codes. Never guess a route from a translated caption.
private val tabCodes = setOf("main", "mine", "follow", "social", "voice", "look", "fm",
    "explore", "publish", "search", "magent")

internal fun installBottomTabs(loader: ClassLoader, gates: SlimGates, tabs: BottomTabs) {
    try {
        val info = loader.loadClass("$HOST_CODE.module.main.navigation.meta.BottomTabInfoVO")
        val navigation = loader.loadClass("hg0.p\$a")
        fun Class<*>.instance(name: String, result: Class<*>, vararg parameters: Class<*>) =
            getDeclaredMethod(name, *parameters).also {
                require(Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers) && it.returnType == result)
            }
        val code = info.instance("getTabCode", String::class.java)
        val title = info.instance("getTabTitle", String::class.java)
        navigation.instance("A", Void.TYPE, java.lang.Boolean.TYPE)
        navigation.instance("r", String::class.java, Integer.TYPE)
        navigation.instance("v", Integer.TYPE, String::class.java)
        navigation.instance("w", Array<String>::class.java)
        val build = navigation.instance("z", Void.TYPE, List::class.java, java.lang.Boolean.TYPE)

        // Both cached A() and refreshed V() enter z *before* it generates drawables, tabPosition
        // and MainNavigationState. The pager, selected page and code lookup all read this state.
        // Never rewrite the persistent repository or filter the already indexed UI state.
        gates.replaceArgs(build) { _, args ->
            val source = args.firstOrNull() as? List<*> ?: return@replaceArgs null
            if (args.size != 2 || args[1] !is Boolean || source.size !in 2..5) return@replaceArgs null
            val rows = IdentityHashMap<Any, BottomTab>(source.size)
            for (row in source) {
                if (row == null || !info.isInstance(row)) return@replaceArgs null
                val id = code.invoke(row) as? String ?: return@replaceArgs null
                val label = (title.invoke(row) as? String)?.trim().orEmpty().ifEmpty { id }
                val tab = BottomTab(id, label)
                // Only accept a new route if it is explicitly excluded before indexing.
                if (id !in tabCodes && !(tab.mediaCode && tabs.excluded(tab))) return@replaceArgs null
                rows[row] = tab
            }
            if (rows.values.none { it.id == "main" } || rows.values.none { it.id == "mine" }) return@replaceArgs null
            val filtered = tabs.filter(source, rows::get)
            if (filtered === source) null else listOf(filtered, args[1])
        }
    } catch (_: ReflectiveOperationException) { /* Optional host feature. */ }
    catch (_: IllegalArgumentException) { /* Signature changed. */ }
    catch (_: SecurityException) { }
    catch (_: LinkageError) { }
}
