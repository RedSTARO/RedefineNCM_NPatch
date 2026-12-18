package com.redstar.redefinencm

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BusinessChoicesTest {
    private val owner = "com.redstar.redefinencm.music"
    private fun route(local: String) = Intent().setClassName(owner, "$HOST_CODE.$local")

    @Test fun explicitTargetsAreScopedAndIndependent() {
        val toggles = mutableSetOf(16, 17, 45)
        fun denied(intent: Intent) = intent.blockedBusiness(owner, toggles::contains)
        val mlog = route("music.biz.mlog.consume.feed.MLogFeedActivity")
        assertTrue(denied(mlog))
        assertTrue(denied(Intent().setClassName(owner, "com.netease.play.livepage.LiveViewerActivity")))
        assertFalse(denied(route("music.biz.mlog.consume.detail.module.video.CategoryMvListActivity")))
        assertTrue(denied(route("activity.LoadingAdActivity")))
        assertFalse(denied(route("module.ad.motivation.commonui.AdMotivationVideoActivity")))
        assertFalse(denied(Intent().setClassName(HOST_CODE, "$HOST_CODE.activity.LoadingAdActivity")))
        assertFalse(denied(Intent(Intent.ACTION_VIEW)))
        toggles.clear()
        assertFalse(denied(mlog))
    }

    @Test fun protectedSharedAndExternalActivitiesRemainAvailable() {
        for (local in listOf("activity.MainActivity", "activity.PlayerActivity", "activity.ReactNativeActivity",
            "module.login.security.GovVerifyForWebActivity", "module.account.AccountWebViewActivity",
            "music.biz.voice.purchase.RadioPurchaseActivity", "music.biz.member.pay.ChoosePayActivity",
            "music.biz.rn.activity.CashierRNActivity", "push.ui.PushRedirectActivity")) {
            assertFalse(local, route(local).blockedBusiness(owner) { true })
        }
        assertFalse(Intent().setClassName(owner, "com.netease.play.pay.RechargeActivity").blockedBusiness(owner) { true })
    }

    @Test fun webBlockLeavesUnknownVerificationAndCheckoutRoutesAlone() {
        fun denied(url: String?, id: Int = 44) = route("activity.EmbedBrowserActivity").setAction(url)
            .blockedBusiness(owner) { it == id }
        assertFalse(denied(null))
        assertFalse(denied("https://music.163.com/g/music-user-collection/unisdk-oauth/index.html"))
        assertFalse(denied("https://music.163.com/store/checkout"))
        assertFalse(denied("https://music.163.com/privacy"))
        assertFalse(denied("https://epay.163.com/h5Main/"))
        assertTrue(denied("https://music.163.com/st/year2026"))
        assertFalse(denied("https://music.163.com/st/year2026", 49))
        assertTrue(denied("https://music.163.com/store/home", 49))
        assertTrue(route("activity.MainWebContainerActivity").putExtra("initial_url", "https://music.163.com/st/year2026")
            .blockedBusiness(owner) { it == 44 })
    }

    @Test fun independentEntriesDoNotCrossBusinessBoundaries() {
        val examples = mapOf(18 to "music.biz.mlogproduct.publish.moment.MomentPublishActivity",
            47 to "music.biz.rn.activity.SingRoomRNActivity", 48 to "music.biz.mp.container.MpActivity2",
            50 to "activity.ThemeColorDetailActivity", 51 to "music.biz.mlogproduct.edit.MLogVideoEditActivity",
            54 to "music.biz.voice.homepage.recommend.PodcastIndependentActivity",
            56 to "music.biz.comment.activity.CommentActivity", 57 to "social.activity.MvVideoActivity",
            58 to "module.listentogether.invite.ListenTogetherInviteActivity",
            59 to "music.biz.member.audioeffect.ui.EqualizerActivity", 60 to "music.biz.setting.activity.DlnaSettingActivity")
        for ((id, local) in examples) {
            assertTrue(local, route(local).blockedBusiness(owner) { it == id })
            assertFalse(local, route(local).blockedBusiness(owner) { it != id })
        }
    }
}
