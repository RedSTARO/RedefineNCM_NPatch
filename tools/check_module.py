"""Check the packaged APK, not just the source tree. Requires Android Build Tools on PATH."""

import hashlib
import re
import subprocess
import sys
import tempfile
from pathlib import Path
from zipfile import ZipFile

PACKAGE = "com.redstar.redefinencm"
KMP_UI = "com/leejlredstar/redefinencm/kmp/"
KMP_CLASS = re.compile(re.escape(KMP_UI) + (
    r'(?:ui/(?:adaptive|amll|component|icon|screen|theme)/[^/]+|'
    r'(?:i18n/AppStrings(?:Kt)?|'
    r'player/(?:MediaInfo|PlatformPlayer(?:Kt)?))(?:\$[^/]+)?)'
))


def require(condition, reason):
    if not condition:
        raise SystemExit(reason)


def check_class_namespace(cls):
    if 'leejl' in cls.lower():
        require(KMP_CLASS.fullmatch(cls), f'Unexpected class outside KMP presentation: {cls}')


def check_xposed_metadata(archive):
    def resource(name):
        return archive.read("META-INF/xposed/" + name).decode("utf-8").strip()

    entry = resource("java_init.list")
    require(entry == f"{PACKAGE}.NcmModule", "Unexpected module entry")
    require("META-INF/xposed/scope.list" not in archive.namelist(), "Unexpected fixed module scope")
    props = dict(line.split("=", 1) for line in resource("module.prop").splitlines())
    require(props == {"minApiVersion": "102", "targetApiVersion": "102", "staticScope": "false"},
            "Unexpected Xposed metadata")
    return entry


def verify(apk):
    with ZipFile(apk) as archive, tempfile.TemporaryDirectory() as tmp:
        entry = check_xposed_metadata(archive)
        expected = {name.replace('.', '/') for name in (
            entry, f'{PACKAGE}.HostRuntime', f'{PACKAGE}.ui.PlayerScreenKt',
            f'{PACKAGE}.lyrics.LyricsRepository', f'{PACKAGE}.amll.AmllLyricViewportKt',
            f'{PACKAGE}.playback.AndroidPlaybackPort',
        )}
        expected.update(KMP_UI + name for name in (
            'ui/screen/NowPlayingScreenKt',
            'ui/screen/LandscapeNowPlayingKt', 'ui/amll/NativeAmllScreenKt',
            'ui/component/AutoHideMiniPlayerControllerKt',
        ))
        for interface, implementation in (
            ('internal.MainDispatcherFactory', 'AndroidDispatcherFactory'),
            ('CoroutineExceptionHandler', 'AndroidExceptionPreHandler'),
        ):
            service = 'META-INF/services/kotlinx.coroutines.' + interface
            provider = 'kotlinx.coroutines.android.' + implementation
            require(service in archive.namelist() and archive.read(service).decode().strip() == provider,
                    'Missing Android coroutine provider: ' + provider)
            expected.add(provider.replace('.', '/'))
        require('lib/arm64-v8a/libandroidx.graphics.path.so' in archive.namelist(), 'Missing ARM64 path renderer')
        require(not any(n.startswith(('assets/npatch/', 'assets/xposed_init')) for n in archive.namelist()),
                'An embedded host or a legacy module entry is not allowed')
        for name in archive.namelist():
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            dex = Path(tmp) / name
            content = archive.read(name)
            # Vendored KMP UI retains its upstream namespace; no other legacy module IDs are valid.
            remaining = content.replace(KMP_UI.encode(), b'').replace(KMP_UI.replace('/', '.').encode(), b'')
            require(b'leejl' not in remaining.lower(), 'Unexpected legacy namespace outside KMP UI')
            dex.write_bytes(content)
            dump = subprocess.check_output(["dexdump", str(dex)]).decode("utf-8", errors="replace")
            for block in re.split(r"(?m)^Class #\d+\s+-", dump):
                match = re.search(r"Class descriptor\s+: 'L([^;]+);'", block)
                if not match:
                    continue
                cls = match[1]
                check_class_namespace(cls)
                require(not cls.startswith(("io/github/libxposed/", PACKAGE.replace(".", "/") + "/demo/",
                                            "androidx/compose/ui/test/")), f"Unexpected class in module: {cls}")
                expected.discard(cls)
                if cls == entry.replace(".", "/"):
                    require("'Lio/github/libxposed/api/XposedModule;'" in block, "Wrong superclass")
                    methods = set(re.findall(r"name\s+: '([^']+)'", block))
                    require({"<init>", "onModuleLoaded", "onPackageReady"} <= methods, "Missing API 102 callbacks")
        require(not expected, f"Missing production code: {sorted(expected)}")
    manifest = subprocess.check_output(["aapt2", "dump", "badging", str(apk)])
    require(f"package: name='{PACKAGE}'".encode() in manifest, "Unexpected module application ID")
    permissions = set(re.findall(rb"uses-permission[^:]*: name='([^']+)'", manifest))
    require(not permissions, f"Unexpected module permission: {permissions}")
    require(b"launchable-activity" not in manifest, "No standalone activity may ship in the module")
    tree = subprocess.check_output(["aapt2", "dump", "xmltree", str(apk), "--file", "AndroidManifest.xml"])
    require(not re.search(rb"\bE: (?:activity(?:-alias)?|receiver|provider|service|permission)\s", tree),
            "The module must not publish Android components or custom permissions")
    print(hashlib.sha256(apk.read_bytes()).hexdigest(), apk)


if __name__ == "__main__":
    require(len(sys.argv) > 1, "Usage: python tools/check_module.py module.apk [...]")
    for arg in sys.argv[1:]:
        verify(Path(arg))
