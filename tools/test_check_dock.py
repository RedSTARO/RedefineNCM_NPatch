import io
from types import SimpleNamespace
import unittest
from unittest.mock import patch

from check_dock import check_dock, check_version, main


HOME = '''  ACTIVITY com.redstar.redefinencm.music/com.netease.cloudmusic.activity.IconChangeDefaultAlias abc pid=42 userId=0
        mHasWindowFocus=true
      com.android.internal.policy.DecorView{db2b771 V.ED..... R......D 0,0-1080,2400 aid=0}
        android.widget.RelativeLayout{c874eaf V.E...... ........ 0,0-1080,2400 #7f091fd1 app:id/mainActivityRealContainer}
          com.netease.cloudmusic.theme.ui.NavigationTabLayout{5380541 V.E...... ........ 0,2258-1080,2400 #7f09062a app:id/bottomNav}
'''
NATIVE_TAB = '''            android.widget.FrameLayout{ee17342 V.E...... ........ 0,-128-270,135}
              androidx.constraintlayout.widget.ConstraintLayout{586d24f VFE...CL. ........ 0,0-270,263}
                androidx.appcompat.widget.AppCompatTextView{e285f53 V.ED..... ........ 93,162-177,218 #7f090e97 app:id/desc}
'''
STACK = '''          android.widget.LinearLayout{fa9509f V.E...... ........ 0,1992-1080,2258 #7f092128 app:id/minPlayerBarContainer}
'''
GUIDE = '''            com.netease.cloudmusic.module.minibar.widget.MinibarNewStyleGuestGuideTip{6c896af VFE...C.. ........ 42,0-1038,116}
              android.widget.TextView{babaabc VFED..C.. ........ 778,21-964,95 #7f09366f app:id/subTitle}
'''
MINI = '''            com.netease.cloudmusic.module.minibar.widget.MiniBarContainer{b536b91 V.E...... ........ 0,137-1080,266 #7f092127 app:id/minPlayerBar}
              android.widget.FrameLayout{ba1f5ec VFE...C.. ........ 0,0-1080,129 #7f092141 app:id/minibarContentContainerNew}
                com.netease.cloudmusic.ui.MiniNewStyleRootView{e4d3b VFE...C.. ........ 42,0-1038,116 #7f09213a app:id/miniRoot}
'''


def native_tabs(width=1080, selected=4):
    tabs = []
    for i in range(4):
        w = width // 4
        tab = NATIVE_TAB.replace('0,-128-270,135', f'{i*w},-128-{(i+1)*w},135').replace('270,263', f'{w},263')
        if selected == i + 1:
            tab = tab.replace('........ 93,162', '..S..... 93,162')
        tabs.append(tab)
    return ''.join(tabs)


DISC = ('com.netease.cloudmusic.module.minibar.widget.myflipper.MiniPlayerDiscViewFlipper'
        '{dd89031 V.E...... ........ 116,0-743,116 #7f092139 app:id/miniPlayBarLayout}\n')
NATIVE = HOME + native_tabs() + STACK + GUIDE + MINI + ' ' * 18 + DISC
WIDE = HOME.replace('1080', '1672').replace('2400', '2364').replace('2258', '2215')
NATIVE_INLINE = WIDE + native_tabs(1672, 2) + '''\
          android.widget.LinearLayout{57f33a0 V.E...... ........ 0,2025-1672,2215 #7f092128 app:id/minPlayerBarContainer}
            com.netease.cloudmusic.module.minibar.widget.MiniBarContainer{aaae4a3 V.E...... ........ 0,0-1672,190 #7f092127 app:id/minPlayerBar}
              android.view.View{449f4c4 V.ED..... ........ 0,0-1672,55 #7f09521b app:id/v3ShadowView}
              android.widget.LinearLayout{826e19c VFE...C.. ........ 0,55-1672,190 #7f09213a app:id/miniPlayBarReallyRoot}
                com.netease.cloudmusic.module.minibar.widget.myflipper.MiniPlayerDiscViewFlipper{dd89031 V.E...... ........ 0,0-1418,135 #7f092139 app:id/miniPlayBarLayout}
                com.netease.cloudmusic.ui.MiniPlayPauseButton{ae95f1c VFED..C.. ........ 1418,0-1534,135 #7f092124}
                android.widget.FrameLayout{194cce4 V.E...... ........ 1534,4-1672,131 #7f092126 app:id/minPlayListBtnContainer}
'''


class NativeDockTest(unittest.TestCase):
    def reject(self, *dumps):
        for index, dump in enumerate(dumps):
            with self.subTest(case=index), self.assertRaises(SystemExit):
                check_dock(dump, '42')

    def test_verified_version(self):
        package = 'Package [com.redstar.redefinencm.music]:\n  versionCode=9006043 minSdk=28\n  versionName=9.6.43'
        check_version(package)
        for invalid in ['', package + '0', package.replace('9006043', '90060430')]:
            with self.assertRaises(SystemExit):
                check_version(invalid)

    def test_native_framed_and_inline_select_one_tab_and_exclude_guide_and_shadow(self):
        for dump, width, height, selected in [(NATIVE, 1080, 271, 4), (NATIVE_INLINE, 1672, 284, 2)]:
            with self.subTest(width=width):
                dock = check_dock(dump, '42', require_mini=True)
                self.assertEqual((width, height, 4, selected, True),
                                 (dock.width, dock.height, dock.tabs, dock.selected, dock.mini))

    def test_framed_mini_with_and_without_guide(self):
        no_guide = NATIVE.replace(GUIDE, '').replace('0,1992', '0,2129').replace('0,137-1080,266', '0,0-1080,129')
        self.assertEqual(271, check_dock(no_guide, '42', require_mini=True).height)
        self.reject(NATIVE.replace('1038,116', '1038,138'), NATIVE.replace(GUIDE, ''),
                    NATIVE.replace('0,1992-1080,2258', '0,1991-1080,2257'),
                    NATIVE.replace('137-1080,266', '137-1080,265'),
                    NATIVE.replace('0,0-1080,129', '0,0-1080,266'))

    def test_missing_or_collapsed_player_optional_unless_required(self):
        collapsed = NATIVE.replace('b536b91 V', 'b536b91 G').replace('116,0-743,116', '0,0-0,0')
        for dump in [HOME + native_tabs(), collapsed, NATIVE.replace('fa9509f V', 'fa9509f I')]:
            dock = check_dock(dump, '42')
            self.assertEqual((1080, 142, False), (dock.width, dock.height, dock.mini))
            with self.assertRaises(SystemExit):
                check_dock(dump, '42', require_mini=True)

    def test_selection_is_per_visible_tab_not_badge_or_focus(self):
        badge = '                com.netease.cloudmusic.theme.ui.MessageBubbleView{b G.ED..... ..S...ID 0,0-0,0 #7f092e5d}\n'
        first = NATIVE.replace(native_tabs(), native_tabs(selected=1))
        selected = first.replace('VFE...CL. ........', 'VFE...CL. ..S.....', 1) + badge
        self.assertEqual(1, check_dock(selected, '42').selected)
        self.reject(HOME + native_tabs(selected=None) + badge, NATIVE.replace('..S.....', '.F......'),
                    NATIVE.replace('........ 93,162', '..S..... 93,162', 1),
                    NATIVE.replace('VFE...CL. ........', 'VFE...CL. ..S.....', 1))

    def test_native_tab_requires_real_visible_nonoverlapping_targets(self):
        self.reject(HOME, HOME + NATIVE_TAB, NATIVE.replace('270,-128-', '260,-128-'),
                    NATIVE.replace('0,0-270,263', '0,0-270,0'), NATIVE.replace('5380541 V', '5380541 G'),
                    NATIVE.replace('VFE...CL.', 'VFE....L.'), NATIVE.replace('VFE...CL.', 'VF....CL.'),
                    NATIVE.replace('7f090e97', '7f090e98', 1), NATIVE.replace('V.ED..... ..S', 'I.ED..... ..S'),
                    NATIVE.replace('93,162-177,218', '93,32-177,124'))

    def test_visible_native_mini_requires_enabled_flipper_inside_correct_root(self):
        self.reject(NATIVE.replace(DISC, ''), NATIVE.replace(DISC, DISC + ' ' * 18 + DISC),
                    NATIVE.replace('MiniPlayerDiscViewFlipper', 'FrameLayout'),
                    NATIVE.replace('dd89031 V', 'dd89031 G'), NATIVE.replace('dd89031 V.E', 'dd89031 V..'),
                    NATIVE.replace('116,0-743,116', '0,0-0,0'), NATIVE.replace('e4d3b VFE...C', 'e4d3b VFE....'),
                    NATIVE.replace(' ' * 18 + DISC, ' ' * 16 + DISC), NATIVE_INLINE.replace('7f092139', '7f09213b'),
                    NATIVE_INLINE.replace('0,0-1418,135', '0,0-1672,135'), NATIVE_INLINE.replace('7f092126', '7f092125'),
                    NATIVE_INLINE.replace('7f09521b', '7f09521a'), NATIVE_INLINE.replace('0,55-1672,190', '0,54-1672,190'))

    def test_reject_module_views_and_wrong_focused_process(self):
        extra = '        com.redstar.redefinencm.internal.yn{b0ea321 VFE...C.. ........ 0,2129-1080,2400}\n'
        self.reject(NATIVE + extra, NATIVE + extra.replace('.internal.', '.debug.'),
                    NATIVE.replace('pid=42', 'pid=420'), NATIVE.replace('true', 'false'), NATIVE + NATIVE,
                    NATIVE.replace('redstar.redefinencm.music', 'netease.cloudmusic'),
                    NATIVE.replace('IconChangeDefaultAlias', 'PlayerActivity'))
        other = NATIVE.replace('true', 'false') + extra
        self.assertTrue(check_dock(other + NATIVE.replace('IconChangeDefaultAlias', 'MainActivity'), '42').mini)

    def test_cli_native_without_device_or_dump_output(self):
        for options, dump, expected in [(['--require-mini'], NATIVE_INLINE, 'tabs=4, selected=2 (1-based), mini=visible'),
                                         (['--native'], HOME + native_tabs(), 'mini=hidden'),
                                         ([], NATIVE, 'native home dock 1080x271')]:
            results = ['42', 'versionCode=9006043 versionName=9.6.43', dump + 'private text', '42']
            with self.subTest(options=options), patch('sys.argv', ['check_dock', '-s', 'fixture', *options]), \
                    patch('check_dock.subprocess.run', side_effect=[SimpleNamespace(returncode=0, stdout=s) for s in results]), \
                    patch('sys.stdout', new_callable=io.StringIO) as output:
                main()
                self.assertIn(expected, output.getvalue())
                self.assertNotIn('private text', output.getvalue())
