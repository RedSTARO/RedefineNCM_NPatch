package com.redstar.redefinencm

import android.content.Context
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import org.json.JSONObject

private const val NCM = "com.netease.cloudmusic."
private const val HINT = NCM + "module.hint."
private const val SEARCH_AD = NCM + "music.biz.search.start.rnview.RNSearchAdView"

// ia0.o0.o registers these exact custom templates. Do not match arbitrary text, position,
// generic toasts, menu buttons, the AI DJ switch itself or account/entitlement templates.
private val playerGuides = mapOf(
    "AIDJSwitchGuideView" to ("aidj" to "AI DJ 切换引导"),
    "ControlBarAIDJSwitchGuideView" to ("aidj_bar" to "控制栏 AI DJ 切换引导"),
    "PlayerShareBubbleView" to ("share_bubble" to "分享气泡"),
    "PlayerTopRightDSLBubbleView" to ("top_right_bubble" to "右上角引导气泡"),
    "PlayerLiveBubbleView" to ("live_bubble" to "直播气泡"),
    "PlayerAdBubbleView" to ("ad_bubble" to "广告气泡"),
    "PlayerHelpSleepBubbleView" to ("sleep_bubble" to "助眠气泡"),
    "FmModeSwitchGuideDSLView" to ("fm_switch" to "私人漫游模式切换引导"),
    "FmModeSwitchGuideDSLViewV2" to ("fm_switch_v2" to "新版私人漫游模式切换引导"),
    "NewNoteGuide" to ("artist_note" to "歌手新动态引导"),
    "guideAppStoreGrade" to ("rate_app" to "应用商店评分引导"),
    "favBtnUpArrow" to ("favorite_arrow" to "收藏按钮箭头引导"),
    "PlayerMoreBreathHintView" to ("more_hint" to "更多按钮呼吸引导"),
)

private inline fun optionalGuide(block: () -> Unit) {
    try { block() } catch (_: ReflectiveOperationException) { } catch (_: LinkageError) { }
}

internal fun installGuideSlim(loader: ClassLoader, gates: SlimGates) {
    val string = String::class.java
    optionalGuide {
        val hint = loader.loadClass(HINT + "meta.Hint")
        val template = loader.loadClass(HINT + "meta.HintTemplate")
        val getTemplate = hint.getMethod("getTemplate")
        val type = template.getMethod("getTemplateType")
        val extra = template.getMethod("getExtraJSON")
        if (getTemplate.returnType != template || type.returnType != string ||
            extra.returnType != JSONObject::class.java) return@optionalGuide
        val dispatch = loader.loadClass("ia0.n").getDeclaredMethod("w", Context::class.java,
            string, ArrayList::class.java, WeakReference::class.java, Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!, string)
        if (dispatch.returnType != ArrayList::class.java || Modifier.isStatic(dispatch.modifiers)) return@optionalGuide
        // Filter before merging cached hints and creating views. Even an empty list must reach
        // the original dispatcher so its removal callbacks and per-scene state still run.
        gates.replaceArgs(dispatch) { _, args ->
            val source = args.getOrNull(2) as? ArrayList<*> ?: return@replaceArgs null
            var copy: ArrayList<Any?>? = null
            source.forEachIndexed { index, item ->
                val model = if (hint.isInstance(item)) getTemplate.invoke(item) else null
                val key = if (model != null && type.invoke(model) == "2") {
                    (extra.invoke(model) as? JSONObject)?.optString("viewType")
                } else null
                val guide = key?.let(playerGuides::get)
                if (guide != null && gates.blocked("player.${guide.first}", "播放页", guide.second,
                        "ia0.n.w · $key")) {
                    if (copy == null) copy = ArrayList<Any?>(source.subList(0, index))
                } else copy?.add(item)
            }
            copy?.let { filtered -> args.toMutableList().apply { this[2] = filtered } }
        }
    }
    optionalGuide {
        val controller = loader.loadClass(HINT + "comment.PlayerCommentGuideController")
        val eligible = controller.getDeclaredMethod("w")
        if (eligible.returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(eligible.modifiers)) {
            // l() checks w() before launching the request. Leave normal comment actions alone.
            gates.override(eligible) { _, _ ->
                if (gates.blocked("player.comment_guide", "播放页", "评论入口引导",
                        "PlayerCommentGuideController.w")) false else null
            }
        }
    }
    optionalGuide {
        // The spelling 'Manger' is the actual RN bridge class name in this host.
        val bind = loader.loadClass(SEARCH_AD + "Manger").getDeclaredMethod("setExtraParams",
            loader.loadClass(SEARCH_AD), string)
        if (bind.returnType == Void.TYPE) gates.before(bind) { _, args ->
            args.getOrNull(1) is String && (gates.off(20) || gates.blocked("search.start_ad", "搜索页", "搜索起始页广告",
                "RNSearchAdViewManger.setExtraParams"))
        }
    }
    optionalGuide {
        // Despite refreshHotSearchDataFromApi's name this is the placeholder, not the RN chart.
        val bar = loader.loadClass(NCM + "ui.component.SearchBar")
        val meta = loader.loadClass(NCM + "ui.component.meta.SearchBarMeta")
        if (bar.getDeclaredMethod("refreshHotSearchDataFromApi").returnType != meta) return@optionalGuide
        val cache = bar.getDeclaredMethod("initSearchDataFromCacheByHost")
        val refresh = bar.getDeclaredMethod("checkIfRefresh", meta)
        if (cache.returnType != Void.TYPE || refresh.returnType != Void.TYPE) return@optionalGuide
        for (method in listOf(cache, refresh)) gates.before(method) { _, _ ->
            gates.off(21) || gates.blocked("search.bar_keyword", "搜索页", "搜索栏默认热词", "SearchBar · 缓存与热词刷新")
        }
    }
    optionalGuide {
        val array = loader.loadClass(NCM + "meta.SearchGuideArray")
        val ctor = array.getConstructor()
        val keywords = array.getMethod("setKeywords", List::class.java)
        val request = loader.loadClass("vm1.b").getDeclaredMethod("c", string, Int::class.javaObjectType,
            string, string)
        if (!Modifier.isStatic(request.modifiers) || request.returnType != array) return@optionalGuide
        gates.override(request) { _, _ ->
            if (!gates.off(21) && !gates.blocked("search.keyword_list", "搜索页", "搜索框轮播推荐词请求",
                    "vm1.b.c · search/default/keyword/list")) null
            else ctor.newInstance().also { keywords.invoke(it, ArrayList<Any>()) }
        }
    }
}
