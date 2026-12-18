package kg0

import com.redstar.redefinencm.HostPlayerButtonsTest.Player

object b {
    @JvmStatic fun k(action: String, vararg args: Any) {
        val host = args[0] as Player
        check(action == "showRandomPlayerlistSettingBottomSheet" && args.size == 3)
        check(args[1] === host.supportFragmentManager && args[2] is a01.b)
        host.calls += "shuffle-settings"
    }
}
