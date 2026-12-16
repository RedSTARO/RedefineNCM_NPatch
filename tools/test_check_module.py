from io import BytesIO
import unittest
from zipfile import ZipFile

from check_module import KMP_UI, check_class_namespace, check_xposed_metadata


class ModuleMetadataTest(unittest.TestCase):
    def check(self, static_scope='false', scope=None):
        with ZipFile(BytesIO(), 'w') as archive:
            archive.writestr('META-INF/xposed/java_init.list', 'com.redstar.redefinencm.NcmModule\n')
            archive.writestr('META-INF/xposed/module.prop',
                             f'minApiVersion=102\ntargetApiVersion=102\nstaticScope={static_scope}\n')
            if scope is not None:
                archive.writestr('META-INF/xposed/scope.list', scope)
            return check_xposed_metadata(archive)

    def test_dynamic_scope_without_list(self):
        self.assertEqual('com.redstar.redefinencm.NcmModule', self.check())

    def test_reject_static_scope_or_packaged_list(self):
        with self.assertRaises(SystemExit):
            self.check(static_scope='true')
        for scope in ['', 'com.redstar.redefinencm.music\n']:
            with self.subTest(scope=scope), self.assertRaises(SystemExit):
                self.check(scope=scope)


class ModuleNamespaceTest(unittest.TestCase):
    def test_vendored_presentation_and_generated_classes(self):
        for name in ('ui/screen/NowPlayingScreenKt', 'ui/component/AutoHideMiniPlayerControllerKt',
                     'player/PlatformPlayer$canSeek$1', 'i18n/AppStringsKt'):
            with self.subTest(name=name):
                check_class_namespace(KMP_UI + name)

    def test_old_application_and_unrelated_kmp_services_are_not_ui(self):
        for name in ('com/leejlredstar/redefinencm/NcmModule', KMP_UI + 'NcmModule',
                     KMP_UI + 'player/PlatformPlayerService', KMP_UI + 'ui/other/Activity',
                     'other/' + KMP_UI + 'ui/amll/NativeAmllScreenKt'):
            with self.subTest(name=name), self.assertRaises(SystemExit):
                check_class_namespace(name)
