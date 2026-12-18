package com.redstar.redefinencm

import android.content.Context
import java.lang.reflect.Modifier

private const val VIP_LOGIN_HINT = "home@global_popup@newUserLoginSendVipConvertChannel"

internal fun installGuestChoices(loader: ClassLoader, gates: SlimGates) {
    guestSignature { installGuestStrip(loader, gates) }
    guestSignature {
        // classes18 ja0.a$a.g: the campaign is one element of a shared popup response.
        // Never suppress the entire response, especially account and privacy notices.
        val hint = loader.loadClass("$HOST_CODE.module.hint.meta.Hint")
        val code = hint.getDeclaredMethod("getCode")
        val hints = loader.loadClass("$HOST_CODE.module.hint.meta.HintResource").getDeclaredMethod("getHints")
        require(code.returnType == String::class.java && hints.returnType == List::class.java)
        gates.filterResult(hints) { result ->
            if (!gates.off(14) || result !is List<*>) result
            else result.filterNot { hint.isInstance(it) && code.invoke(it) == VIP_LOGIN_HINT }
                .takeIf { it.size != result.size } ?: result
        }
    }
    guestSignature {
        // classes19 NewUserListenMusicLoginGuideHelper.tryShow schedules dialog type 13.
        // Do not intercept TransparentDialogActivity, the login bridge or explicit sign-in.
        val helper = loader.loadClass("zh0.h")
        val show = helper.getDeclaredMethod("e", Context::class.java)
        require(Modifier.isStatic(show.modifiers) && show.returnType == Void.TYPE)
        for (name in listOf("c", "d")) {
            val clock = helper.getDeclaredMethod(name)
            require(Modifier.isStatic(clock.modifiers) && clock.returnType == Long::class.javaPrimitiveType)
        }
        gates.before(show) { _, _ -> gates.off(14) }
    }
}

private fun installGuestStrip(loader: ClassLoader, gates: SlimGates) {
    // 13 and 35 use the SAME minibar resource. yd() compares currentPagerPosition to
    // hg0.p.Z1("mine"), so tab reordering and filtering need no hard-coded indices.
    val main = loader.loadClass("$HOST_CODE.activity.MainActivity")
    val mine = main.getDeclaredMethod("yd")
    val selected = main.getDeclaredMethod("onPageSelected", Int::class.javaPrimitiveType)
    val resume = main.getDeclaredMethod("onResume")
    val resource = loader.loadClass("$HOST_CODE.module.minibar.dsl.MinibarGuestGuideResource")
    val native = loader.loadClass("ng0.y")
    val manager = loader.loadClass("ng0.d")
    val add = native.getDeclaredMethod("d", resource)
    val clear = native.getDeclaredMethod("h")
    val refresh = manager.getDeclaredMethod("d").apply { isAccessible = true }
    val nativeInstance = native.getDeclaredField("a").apply { isAccessible = true }
    val managerInstance = manager.getDeclaredField("a").apply { isAccessible = true }
    require(nativeInstance.type == native && managerInstance.type == manager)
    require(mine.returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(mine.modifiers))
    require(manager.getDeclaredMethod("b").returnType == resource)
    require(listOf(selected, resume, add, clear, refresh).all {
        it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers)
    })
    val state = GuestStripState(gates)
    fun update(activity: Any?) {
        if (!main.isInstance(activity)) return
        val hidden = state.change(mine.invoke(activity) as Boolean) ?: return
        // h() only removes GuestGuide, never NetOff. d() rechecks login status and
        // delegates priority handling to the original manager when the strip is allowed.
        if (hidden) clear.invoke(nativeInstance.get(null)) else refresh.invoke(managerInstance.get(null))
    }
    gates.before(add) { _, _ -> state.hidden() }
    gates.after(selected) { activity, _ -> update(activity) }
    gates.after(resume) { activity, _ -> update(activity) }
}

internal class GuestStripState(private val gates: SlimGates) {
    @Volatile private var mine: Boolean? = null
    private var previous: Boolean? = null

    fun hidden(): Boolean = when (mine) {
        true -> gates.off(35)
        false -> gates.off(13)
        null -> gates.off(13) && gates.off(35)
    }

    fun change(isMine: Boolean): Boolean? {
        mine = isMine
        val next = hidden()
        val old = previous
        previous = next
        return next.takeIf { next != old && (next || old == true) }
    }
}

private inline fun guestSignature(block: () -> Unit) {
    try { block() } catch (_: Exception) { } catch (_: LinkageError) { }
}
