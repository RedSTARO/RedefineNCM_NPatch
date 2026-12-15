"""Local, offline-by-default NPatch integration. See docs/INTEGRATE.md (Python 3.11+)."""

import argparse
from collections import Counter
import hashlib
import html
from http.client import IncompleteRead
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
from tempfile import TemporaryDirectory
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, ProxyHandler, Request, build_opener
from zipfile import BadZipFile, ZIP_STORED, ZipFile


ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / '.local/integration'
CLI = WORK / 'npatch.jar'
CLI_URL = 'https://github.com/7723mod/NPatch/releases/download/v1.1.0/jar-v1.1.0-857-release.jar'
CLI_SHA = '903f5899f710fe920d2a48035f91d0b2a1f86eee86fcff53618ea9f9bd0b6a3d'
BOOTSTRAP_SHA = 'bea4a09ea1b799b8c738a942d3dabdeac4f5ed25d61449d1fc89ecb441985d75'
BUILD_JARS = {
    'org/smali/dexlib2/2.5.2/dexlib2-2.5.2.jar': '5a5c8982d8bd7d6e3bb1a0713049e3c78b719ec32b20f6b619885cec30a0dd61',
    'com/google/guava/guava/33.4.6-jre/guava-33.4.6-jre.jar': '958a035b74ff6c7d0cdff9c384524b645eb618f7117b60e1ee915f9cffd0e716',
}
HOST = 'com.netease.cloudmusic'
VERSION = '9.6.43'
CODE = '9006043'
CERT = '54254d2be09daef48dedc2b4a4f497d153e14ed9d70814fc9c360ee9240827f7'
OFFICIAL_URL = 'https://d1.music.126.net/dmusic/NeteaseCloudMusic_Music_official_9.6.43.261210174633_3264.apk'
NOS_URL = 'https://nos.netease.com' + urlsplit(OFFICIAL_URL).path
OFFICIAL_SHA = '4740f70fa2fa0c48641bf727fb1db530312292a8316f981132d8a185a041954b'
STORE_PAGE = 'https://m.app.so.com/detail/index?id=223472'
STORE_URL = 'https://s.shouji.qihucdn.com/261211/c539ecd334ab3d0a9222de8ccbbb8602/com.netease.cloudmusic_9006043.apk'
STORE_SHA = 'f252da4ee8c24c09a35d985ca3c9c566919d20575cf52715df81822ccd5d9c4b'
MODULE = 'com.redstar.redefinencm'
TARGET = MODULE + '.music'
RELEASE = '0.2.0'
RELEASE_CERT = '2e68e3f035a8c0e9b39bd61bba1620ee486760adc983cb05ed4d3908fb688cc2'
DEFAULT_MODULE = WORK / f'RedefineNCM-{RELEASE}-module-release.apk'
ASSETS = 'assets/npatch/'
EXE = '.exe' if os.name == 'nt' else ''


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def tool_home(local, *envs):
    if local.is_dir():
        return local
    return next((Path(os.environ[k]).resolve() for k in envs if os.environ.get(k)), local)


class TrustedRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        url = urlsplit(newurl)
        allowed = {urlsplit(req.full_url).hostname}
        if req.host == 'github.com':
            allowed.add('release-assets.githubusercontent.com')
        require(url.scheme == 'https' and url.hostname in allowed and url.port in (None, 443),
                'Unexpected redirect: ' + str(url.hostname))
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def download(url, dest, direct):
    handlers = [TrustedRedirect()]
    if direct:
        handlers.append(ProxyHandler({}))
    opener = build_opener(*handlers)
    headers = {'User-Agent': 'Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36'}
    print('Downloading', url, flush=True)
    if url == STORE_URL:
        # The store supplies a temporary query string. Never log or persist it.
        with opener.open(Request(STORE_PAGE, headers=headers), timeout=30) as r:
            page = html.unescape(r.read(2_000_000).decode('utf-8'))
        match = re.search(re.escape(STORE_URL) + r'(?:\?[^\s"<>]*)?"', page)
        require(match and '杭州乐读科技有限公司' in page and VERSION in page,
                'Store listing changed. Refusing to silently switch versions.')
        url, headers['Referer'] = match[0][:-1], STORE_PAGE
    elif url in (OFFICIAL_URL, NOS_URL):
        headers['Referer'] = 'https://music.163.com/st/download'
    with opener.open(Request(url, headers=headers), timeout=120) as r, dest.open('xb') as out:
        require(r.status == 200, 'Incomplete HTTP response')
        shutil.copyfileobj(r, out, 1024 * 1024)
        require(not r.headers.get('Content-Length') or out.tell() == int(r.headers['Content-Length']),
                'Truncated download')


class Tools:
    def __init__(self, tmp):
        self.tmp = tmp
        self.bt = tool_home(ROOT / '.local/sdk', 'ANDROID_HOME', 'ANDROID_SDK_ROOT') / 'build-tools/37.0.0'
        jdk = tool_home(WORK / 'jdk21', 'JAVA21_HOME', 'JAVA_HOME') / 'bin'
        self.java = [jdk / ('java' + EXE), f'-Djava.io.tmpdir={tmp}', '-Duser.language=en', '-Dfile.encoding=UTF-8']
        self.javac = jdk / ('javac' + EXE)
        self.env = dict(os.environ, TMP=str(tmp), TEMP=str(tmp), TMPDIR=str(tmp),
                        PATH=str(self.bt) + os.pathsep + os.environ.get('PATH', ''))
        self.password = self.env.pop('RNCM_STORE_PASS', None)

    def run(self, *args, sensitive=False):
        # Never include a signing command, keystore password or private key in diagnostics.
        env = dict(self.env, RNCM_STORE_PASS=self.password) if sensitive else self.env
        result = subprocess.run(args, cwd=self.tmp, env=env, stdin=subprocess.DEVNULL, capture_output=True)
        if result.returncode:
            detail = '' if sensitive else (result.stdout + result.stderr).decode('utf-8', 'replace')[-1800:]
            raise SystemExit(f'{Path(args[0]).name} failed ({result.returncode}). {detail}')
        return result.stdout

    def apk(self, path):
        require(path.is_file(), f'Missing APK: {path}')
        verified = self.run(*self.java, '-jar', self.bt / 'lib/apksigner.jar', 'verify', '--verbose',
                            '--print-certs', path).decode('utf-8', 'replace')
        signers = set(re.findall(r'(?i)signer(?: #\d+)?:? certificate SHA-256 digest: ([0-9a-f]{64})', verified))
        require(len(signers) == 1 and re.search(r'Verified using v[23][^\r\n]*: true', verified),
                f'Expected one Android v2/v3 signing certificate: {path}')
        badging = self.run(self.bt / ('aapt2' + EXE), 'dump', 'badging', path).decode('utf-8', 'replace')
        pkg = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
        require(pkg and " split='" not in badging and 'uses-split:' not in badging, 'Expected a single APK')
        abi = re.search(r'(?m)^native-code: (.*)$', badging)
        sdks = dict(re.findall(r"(minSdkVersion|targetSdkVersion):'(\d+)'", badging))
        return dict(package=pkg[1], code=pkg[2], version=pkg[3], cert=signers.pop().lower(), sha256=sha(path),
                    minSdk=int(sdks['minSdkVersion']), targetSdk=int(sdks['targetSdkVersion']),
                    abi=sorted(re.findall(r"'([^']+)'", abi[1])) if abi else [],
                    debug='application-debuggable' in badging,
                    permissions=sorted(line for line in badging.splitlines() if line.startswith('uses-permission')))

    def bootstrap(self):
        # With --injectdex the host wins class lookup for NPatch's R8 names a..i.
        # Run the relocator in a separate JVM, without the signing password.
        deps = [WORK / Path(path).name for path in BUILD_JARS]
        for dep, digest in zip(deps, BUILD_JARS.values()):
            require(dep.is_file() and sha(dep) == digest, f'Missing or untrusted {dep.name}; run fetch')
        cp = os.pathsep.join(map(str, [self.tmp, *deps]))
        self.run(self.javac, '-proc:none', '-encoding', 'UTF-8', '-cp', cp, '-d', self.tmp,
                 ROOT / 'tools/RelocateBootstrap.java')
        dex = self.tmp / 'bootstrap.dex'
        self.run(*self.java, '-cp', cp, 'RelocateBootstrap', CLI, dex)
        require(sha(dex) == BOOTSTRAP_SHA, 'Unexpected relocated metaloader')
        return dex

    def patch(self, host, module, key, alias):
        require(key.is_file() and self.password, 'Specify a signing key and set RNCM_STORE_PASS')
        bootstrap = self.bootstrap()
        # The CLI requires a signature on the intermediate archive. Its key is discarded;
        # the release key is used only in the final signing step and never passed to the CLI.
        out = self.tmp / 'output'
        out.mkdir()
        self.run(*self.java, '-jar', CLI, '--sigbypasslv', '0', '--injectdex', '--embed', module,
                 '--newpackage', TARGET, '--name', 'RedefineNCM', '--npatch-keystore', '--output', out, host)
        apks = list(out.glob('*.apk'))
        require(len(apks) == 1, 'Expected one NPatch output APK. No output was published.')
        self.run(self.javac, '-proc:none', '-encoding', 'UTF-8', '-cp', CLI, '-d', self.tmp,
                 ROOT / 'tools/Coexist.java')
        final = self.tmp / 'signed.apk'
        self.run(*self.java, '-cp', os.pathsep.join(map(str, (self.tmp, CLI))), 'Coexist',
                 host, apks[0], final, key, alias, bootstrap, sensitive=True)
        return final

    def manifest(self, path):
        tree = self.run(self.bt / ('aapt2' + EXE), 'dump', 'xmltree', path, '--file', 'AndroidManifest.xml')
        # Read the direct parent too: queries/provider is visibility, not a registered authority.
        stack, result = [], []
        for line in tree.decode('utf-8', 'replace').splitlines():
            if tag := re.match(r'^( *)E: (\S+)', line):
                depth = len(tag[1])
                while stack and stack[-1][0] >= depth:
                    stack.pop()
                result.append((stack[-1][1] if stack else '', tag[2], {}))
                stack.append((depth, tag[2]))
            elif attr := re.match(r'^\s*A: (?:http://schemas.android.com/apk/res/android:)?(\w+)(?:\(0x\w+\))?=(.*)', line):
                result[-1][2][attr[1]] = attr[2].split(' (Raw: ', 1)[0].strip('"')
        return result


def check_coexistence(before, after):
    def elements(nodes, parent, tag):
        return [a for p, t, a in nodes if p == parent and t == tag]

    def normalized(nodes):
        return Counter((p, t, tuple(sorted(a.items()))) for p, t, a in nodes
                       if (p == 'application' and t in {'activity', 'activity-alias', 'service', 'receiver', 'provider'})
                       or (p == 'manifest' and t in {'permission', 'uses-permission', 'uses-permission-sdk-23'})
                       or (p == 'queries' and t == 'provider'))

    perms = {a['name'] for a in elements(before, 'manifest', 'permission')}
    old = {a['authorities'] for a in elements(before, 'application', 'provider')}
    new = {a['authorities'] for a in elements(after, 'application', 'provider')}
    require(len(old) == 23 and len(perms) == 7 and old.isdisjoint(new), 'Unexpected or conflicting providers')
    require(perms.isdisjoint(a['name'] for a in elements(after, 'manifest', 'permission')),
            'Custom permission conflict with the original application')
    expected = []
    for parent, tag, attrs in before:
        a = attrs.copy()
        if parent == 'application' and tag == 'provider':
            a['authorities'] = a['authorities'].replace(HOST, TARGET)
        for k in ('permission', 'readPermission', 'writePermission', 'name'):
            if a.get(k) in perms:
                a[k] = a[k].replace(HOST, TARGET).replace('com.netease.permission.', TARGET + '.permission.')
        affinity = a.get('taskAffinity')
        if affinity and not affinity.startswith((':', '@')):
            a['taskAffinity'] = affinity.replace(HOST, TARGET) if HOST in affinity else TARGET + '.' + affinity
        if tag == 'activity-alias' and a.get('targetActivity') == HOST + '.activity.MainActivity':
            a['label'] = 'RedefineNCM'
        expected.append((parent, tag, a))
    left, right = normalized(expected), normalized(after)
    require(left == right, f'Unexpected component/permission changes: {list((left - right) or (right - left))[:1]}')
    app, = elements(after, 'manifest', 'application')
    source, = elements(before, 'manifest', 'application')
    require(app == {**source, 'label': 'RedefineNCM',
                    'appComponentFactory': 'top.nkbe.npatch.metaloader.LSPAppComponentFactoryStub'},
            'Unexpected application attributes')
    print(f'Isolated {len(new)} unique provider authorities and {len(perms)} custom permissions')


def check_host(info, source):
    require((info['package'], info['version'], info['code'], info['cert']) == (HOST, VERSION, CODE, CERT),
            'Wrong host, version or signing certificate')
    require(not info['debug'] and 'arm64-v8a' in info['abi'], 'Expected a release APK with arm64-v8a')
    expected = OFFICIAL_SHA if source == 'official' else STORE_SHA
    require(info['sha256'] == expected, f'Unexpected {source} APK digest')


def dex_classes(data):
    # Standard DEX: class_defs -> type_ids -> string_ids -> MUTF-8 descriptor. Compare
    # definitions, never references: the API types must be *used* but not bundled twice.
    require(data[:4] == b'dex\n' and len(data) >= 112, 'Expected a standard DEX')
    def word(offset):
        return struct.unpack_from('<I', data, offset)[0]

    strings, types, count, classes = word(60), word(68), word(96), word(100)
    require(classes + 32 * count <= len(data), 'Invalid DEX class table')
    for index in range(count):
        type_id = word(classes + 32 * index)
        string_id = word(types + 4 * type_id)
        start = word(strings + 4 * string_id)
        for _ in range(5):
            start += 1
            if data[start - 1] < 128:
                break
        yield data[start:data.index(b'\0', start)]


def check_loader_classes(module, bootstrap):
    # A parent-loader collision can silently redirect an R8-shortened class at startup.
    with ZipFile(CLI) as cli, ZipFile(module) as apk:
        loader = bootstrap | set(dex_classes(cli.read(ASSETS + 'loader.bin')))
        defined = {c for n in apk.namelist() if re.fullmatch(r'classes\d*\.dex', n)
                   for c in dex_classes(apk.read(n))}
        require(b'Lio/github/libxposed/api/XposedModule;' in loader, 'Missing NPatch module API')
        require(b'Lcom/redstar/redefinencm/NcmModule;' in defined, 'Missing module entry')
        conflicts = loader & defined
        require(not conflicts, f'Module/NPatch class collision: {sorted(conflicts)[:8]}')
        print(f'NPatch: {len(loader)} classes, module: {len(defined)} classes, no collisions')


def check_origin(apk, entry, host):
    # NPatch deliberately links other ZIP records inside this uncompressed entry. zipfile.open
    # rejects such overlap. Compare exactly the bounded, stored bytes without extracting a ZIP.
    require(entry.compress_type == ZIP_STORED and entry.file_size == entry.compress_size == host.stat().st_size,
            'Unexpected nested APK size or compression')
    with apk.open('rb') as outer, host.open('rb') as original:
        outer.seek(entry.header_offset)
        header = outer.read(30)
        require(header[:4] == b'PK\x03\x04', 'Invalid nested APK local header')
        name_len, extra_len = struct.unpack_from('<HH', header, 26)
        require(outer.read(name_len) == entry.filename.encode(), 'Nested APK entry mismatch')
        outer.seek(extra_len, 1)
        while chunk := original.read(1024 * 1024):
            require(outer.read(len(chunk)) == chunk, 'Embedded host APK changed')


def check_host_dex(outer, host):
    # NPatch 857 at level 0 loads classes from base.apk, not the nested original.
    def names(z):
        return Counter(n for n in z.namelist() if re.fullmatch(r'classes\d*\.dex', n))

    original = ['classes.dex'] + [f'classes{i}.dex' for i in range(2, 22)]
    require(names(host) == Counter(original), 'Unexpected 9.6.43 host DEX layout')
    require(names(outer) == Counter(original + ['classes22.dex']),
            'Missing or duplicate outer DEX: level 0 requires the complete host class path')
    meta = outer.read('classes22.dex')
    require(hashlib.sha256(meta).hexdigest() == BOOTSTRAP_SHA, 'Unexpected relocated metaloader')
    bootstrap = set(dex_classes(meta))
    for name in original:
        dex = outer.read(name)
        require(dex == host.read(name), f'Host DEX mismatch: {name}')
        conflicts = bootstrap.intersection(dex_classes(dex))
        require(not conflicts, f'Host/metaloader collision in {name}: {sorted(conflicts)[:8]}')
    return bootstrap


def check_contents(apk, host, module_sha):
    with ZipFile(apk) as z, ZipFile(CLI) as cli:
        names = [n for n in z.namelist() if n.startswith(ASSETS) or n == 'classes.dex']
        require(len(names) == len(set(names)), 'Duplicate NPatch entries')
        name = ASSETS + 'modules/' + MODULE + '.apk'
        require([n for n in names if n.startswith(ASSETS + 'modules/') and not n.endswith('/')] == [name],
                'Expected only the RedefineNCM module')
        with z.open(name) as module:
            require(hashlib.file_digest(module, 'sha256').hexdigest() == module_sha, 'Embedded module changed')
        check_origin(apk, z.getinfo(ASSETS + 'origin.apk'), host)
        with ZipFile(host) as source:
            bootstrap = check_host_dex(z, source)
        for filename in ['loader.bin', 'libnpatch.so']:
            path = ASSETS + filename
            require(z.read(path) == cli.read(path),
                    'Unexpected NPatch resource: ' + path)
        config = json.loads(z.read(ASSETS + 'config.json'))
        require(config.get('appComponentFactory') == 'androidx.core.app.CoreComponentFactory',
                'Unexpected original host component factory')
        require(config['newPackage'] == TARGET and config['lspConfig']['sigBypassLevel'] == 0,
                'Wrong NPatch package or signature mode')
        require(config.get('sigBypassLevel') == 0 and not config.get('originalSignature'),
                'Required signature mode: 0')
        for flag in ('useManager', 'debuggable', 'overrideVersionCode', 'overrideTargetSdk', 'injectProvider',
                     'useMicroG', 'hideLibs', 'usesCleartextTraffic'):
            require(config.get(flag) is False, 'Unexpected NPatch configuration: ' + flag)
        return bootstrap


def report(name, info):
    print(name, json.dumps({**info, 'permissions': len(info['permissions'])}, ensure_ascii=False), flush=True)


def integrate(args, tmp):
    tools = Tools(tmp)
    host = WORK / ('official.apk' if args.source == 'official' else 'netease.apk')
    channel = '' if args.source == 'official' else '-store'
    result = WORK / f'RedefineNCM-{RELEASE}-NCM-{VERSION}{channel}-arm64.apk'
    if args.action == 'fetch' and not CLI.exists():
        jar = tmp / CLI.name
        download(CLI_URL, jar, args.direct)
        require(sha(jar) == CLI_SHA, 'Unexpected NPatch download digest')
        jar.rename(CLI)
    require(CLI.is_file() and sha(CLI) == CLI_SHA, f'Missing or untrusted CLI: {CLI}')
    if args.action == 'fetch':
        for path, digest in BUILD_JARS.items():
            dest = WORK / Path(path).name
            if not dest.exists():
                jar = tmp / dest.name
                download('https://repo.maven.apache.org/maven2/' + path, jar, args.direct)
                require(sha(jar) == digest, f'Unexpected download digest: {dest.name}')
                jar.rename(dest)
            require(sha(dest) == digest, f'Unexpected build dependency: {dest.name}')
    help_text = tools.run(*tools.java, '-jar', CLI, '--help')
    require(all(flag in help_text for flag in (b'--embed', b'--injectdex', b'--sigbypasslv', b'--newpackage', b'--name')), 'Wrong CLI')
    print('NPatch v1.1.0 (857) SHA-256:', CLI_SHA)
    if args.action == 'fetch' and not host.exists():
        incoming = tmp / host.name
        url = NOS_URL if args.nos else OFFICIAL_URL
        download(url if args.source == 'official' else STORE_URL, incoming, args.direct)
        original = tools.apk(incoming)
        check_host(original, args.source)
        incoming.rename(host)
    else:
        original = tools.apk(host)
        check_host(original, args.source)
    report(args.source, original)
    if args.action in ('fetch', 'inspect'):
        return

    module = args.module.resolve()
    mod = tools.apk(module)
    require(mod['package'] == MODULE and mod['version'] == RELEASE and not mod['debug'], 'Wrong release module')
    require(mod['cert'] == args.cert_sha256.lower() != CERT, 'Unexpected module signing certificate')
    tools.run(sys.executable, '-B', ROOT / 'tools/check_module.py', module)
    report('module', mod)
    if args.action == 'pack':
        require(not result.exists() or args.overwrite, f'Refusing to overwrite {result}; use --overwrite')
        output = tools.patch(host, module, args.keystore.resolve(), args.alias)
    else:
        output = result
    actual = tools.apk(output)
    require(actual['cert'] == mod['cert'], 'Wrong integration signing certificate')
    require(actual['package'] == TARGET, 'Wrong Android application ID')
    for field in ('version', 'code', 'targetSdk', 'abi', 'debug'):
        require(actual[field] == original[field], 'Unexpected manifest change: ' + field)
    require(actual['minSdk'] == max(original['minSdk'], 28), 'Unexpected integrated minSdk')
    check_coexistence(tools.manifest(host), tools.manifest(output))
    tools.run(tools.bt / ('zipalign' + EXE), '-c', '4', output)
    bootstrap = check_contents(output, host, mod['sha256'])
    check_loader_classes(module, bootstrap)
    if args.action == 'pack':
        output.replace(result)
    report('verified', actual)
    print(result)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=('fetch', 'inspect', 'pack', 'verify'))
    parser.add_argument('--source', choices=('official', 'store'), default='official',
                        help='NetEase website (default) or explicitly selected 360 store release')
    parser.add_argument('--direct', action='store_true', help='do not use a proxy for fetch')
    parser.add_argument('--nos', action='store_true', help='fetch the same official object from NetEase NOS')
    parser.add_argument('--module', type=Path, default=DEFAULT_MODULE)
    parser.add_argument('--keystore', type=Path, default=ROOT / '.local/signing/release.p12',
                        help='PKCS12 signing key for pack only; set RNCM_STORE_PASS in the environment')
    parser.add_argument('--alias', default='redefinencm')
    parser.add_argument('--cert-sha256', default=RELEASE_CERT, help='Expected module and integration signer digest')
    parser.add_argument('--overwrite', action='store_true', help='replace the same verified output on pack')
    args = parser.parse_args()
    require(not args.direct or args.action == 'fetch', '--direct is only for fetch')
    require(not args.nos or (args.action == 'fetch' and args.source == 'official'),
            '--nos is only for fetch --source official')
    require(not args.overwrite or args.action == 'pack', '--overwrite is only for pack')
    WORK.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=WORK, prefix='integration-') as tmp:
        integrate(args, Path(tmp))


if __name__ == '__main__':
    try:
        main()
    except (OSError, BadZipFile, IncompleteRead, IndexError, KeyError, ValueError, struct.error) as error:
        raise SystemExit(f'Integration failed: {error}') from None
