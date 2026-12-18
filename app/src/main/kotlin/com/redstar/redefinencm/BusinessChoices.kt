package com.redstar.redefinencm

import android.content.Intent
import android.net.Uri
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

internal fun installBusinessChoices(owner: String, store: SlimStore, register: (Method, XposedInterface.Hooker) -> Unit) {
    installLaunchGuard(register) { intent -> intent.blockedBusiness(owner, store::off) }
}

// Only match explicit same-package launches in the verified host. In particular, the RN,
// payment, login, push and authentication containers are shared, not feature switches.
internal fun Intent.blockedBusiness(owner: String, off: (Int) -> Boolean): Boolean {
    val target = component ?: return false
    if (target.packageName != owner) return false
    val name = target.className
    if (name.startsWith("com.netease.play.")) {
        val play = name.removePrefix("com.netease.play.")
        return when {
            play.startsWith("webview.") || play == "livepage.competition.airtask.TransparentWebViewActivity" ->
                (off(44) || off(17)) && canSkipBrowser()
            play.startsWith("livepage.") || play.startsWith("rnlive.") || play.startsWith("party.") ||
                play.startsWith("listen.livepage.") || play.startsWith("gamelive.") || play.startsWith("player.") ||
                play.startsWith("audiochat.") || play.startsWith("fakeroom.") -> off(17)
            else -> false
        }
    }
    if (!name.startsWith("$HOST_CODE.")) return false
    val local = name.removePrefix("$HOST_CODE.")
    return when (local) {
        "activity.MainWebContainerActivity", "activity.StudyRoomMainWebActivity",
        "activity.ThemeColorTopBarBrowserActivity", "activity.EmbedBrowserActivity",
        "activity.BP_EmbedBrowserActivity", "activity.MainProcessEmbedBrowserActivity",
        "activity.MainProcessWebActivity", "activity.TransparentBrowserActivity",
        "activity.TransparentMakePicBrowserActivity", "music_biz_mus_yb.YbWebActivity",
        "music_biz_mus_yb.YbWeb2Activity" -> (off(44) || off(49)) && canSkipBrowser(storeOnly = !off(44))
        "activity.KtvRoomBrowserActivity" -> off(47) || off(44)
        "activity.MainProcessAdEmbedBrowserActivity" -> off(45) || off(44)
        else -> businessFeature(local)?.let(off) == true
    }
}

// EmbedBrowserActivity$a passes the URL as the action; MainWebContainerActivity also
// uses initial_url. Don't deserialize extras for unrelated launches. Unknown payloads pass.
private fun Intent.canSkipBrowser(storeOnly: Boolean = false): Boolean {
    val url = dataString ?: action?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        ?: getStringExtra("initial_url") ?: getStringExtra("url") ?: return false
    val uri = Uri.parse(url)
    if (uri.scheme != "https" && uri.scheme != "http") return false
    val host = uri.host?.lowercase() ?: return false
    if (host != "music.163.com" && !host.endsWith(".music.163.com") && host != "h5.look.163.com") return false
    val path = uri.path.orEmpty().lowercase()
    if (path.isEmpty() || protectedWebTerms.any { url.contains(it, ignoreCase = true) }) return false
    return !storeOnly || path.startsWith("/store/") || path.startsWith("/mall/") || path.startsWith("/st/store/")
}

private val protectedWebTerms = listOf("login", "account", "auth", "verify", "security", "safe", "captcha",
    "bind", "register", "password", "faceid", "pay", "cashier", "checkout", "order", "purchase", "recharge",
    "vip", "member", "protocol", "agreement", "privacy", "policy", "terms", "license", "legal", "child", "appeal")

// Names are relative to the 9.6.43 code namespace, NOT the installed package name.
internal fun businessFeature(local: String): Int? = when (local) {
    "activity.MLogAggregationMusicActivity" -> 16
    "activity.ListenLiveActivity", "activity.ListenMoreLiveActivity", "activity.LookMoreClassifyActivity",
    "activity.LiveOperationMoreActivity", "activity.MainPageCircleLiveActivity", "activity.MainPageMoreLiveActivity" -> 17
    "activity.MainFollowActivity", "activity.ForwardTrackActivity", "activity.TrackSearchActivity",
    "person.activity.ProfileTrackActivity", "music.biz.rn.activity.NoteDetailRNActivity",
    "music.biz.rn.activity.NoteRecommendMusicRNActivity" -> 18
    "activity.AdActionClientInfoActivity", "activity.LoadingAdActivity" -> 45
    "music.biz.rn.activity.SingRoomRNActivity" -> 47
    "music.biz.gamehouse.GameHouseActivity", "core.mp.dispatch.MpLaunchActivity", "core.mp.container.MpAboutActivity" -> 48
    "activity.ThemeManagerEditListActivity", "activity.ThemeColorDetailActivity", "activity.ThemeBgDetailActivity",
    "activity.VinylDIYEditActivity", "activity.VinylCropActivity", "activity.ProfileBgEditActivity" -> 50
    "activity.VideoEditActivity", "activity.VideoEditChooseMusicActivity", "activity.VideoEditMusicCategoryActivity",
    "activity.VideoCoverCaptureActivity", "activity.VideoPreviewActivity", "activity.VideoRelatedMusicActivity",
    "activity.LyricAllVideoChooseActivity", "activity.ShareLyricVideoActivity" -> 51
    "music.biz.rn.activity.VoiceLayerReactNativeActivity", "social.activity.ProgramMusicActivity",
    "social.activity.ProgramRelatedVideoActivity" -> 54
    "activity.EditCommentActivity", "social.activity.EditCommentActivity", "music.biz.rn.activity.FloatRNCommentActivity" -> 56
    // The generic player can be reached for either a music video or a short clip.
    "music.biz.mlog.consume.detail.music.biz.videobox.VideoBoxActivity",
    "music.biz.mlog.consume.detail.music.biz.videobox.VideoBoxActivityNew" -> null
    "social.activity.MvVideoActivity", "biz.billboard.activity.MvVideoBillboardActivity",
    "music.biz.mlog.consume.detail.module.video.CategoryMvListActivity",
    "music.biz.mlog.consume.detail.module.video.MvVideoFilterActivity",
    "music.biz.mlog.consume.detail.module.video.MvVideoSelectedActivity",
    "music.biz.mlog.consume.detail.module.video.MVSelectedActivity" -> 57
    "activity.MusicOnlineQualityActivity", "activity.MusicDownloadQualityActivity",
    "music.biz.setting.activity.MusicOnlineQualityActivity", "music.biz.setting.activity.MusicDownloadQualityActivity" -> 59
    "music.biz.member.vip.timeclose.MusicTimeCloseSettingActivity", "music.biz.setting.activity.DlnaSettingActivity",
    "activity.PlayerVehicleActivity", "activity.NewPlayerVehicleActivity", "activity.VehicleFMConnectStateActivity",
    "activity.VehicleFMSetStereoActivity" -> 60
    else -> when {
        // MV categories above must remain selectable independently of the short-video feed.
        local.startsWith("music.biz.mlog.") || local.startsWith("music.biz.mlogdetail.") -> 16
        local.startsWith("playlive.") -> 17
        local.startsWith("music.biz.mlogproduct.publish.moment.") || local.startsWith("music.biz.usertrack.") ||
            local.startsWith("music.biz.circle.") || local.startsWith("music.biz.moment.") -> 18
        local.startsWith("module.ad.motivation.") -> 46
        local.startsWith("module.ad.") -> 45
        local.startsWith("music.biz.mp.container.") -> 48
        local.startsWith("music.biz.mlogproduct.") -> 51
        local.startsWith("music.biz.voice.purchase.") -> null
        local.startsWith("music.biz.voice.") -> 54
        local.startsWith("music.biz.comment.") || local.startsWith("music.biz.oldcomment.") -> 56
        local.startsWith("module.listentogether.") -> 58
        local.startsWith("music.biz.member.audioeffect.") -> 59
        else -> null
    }
}
