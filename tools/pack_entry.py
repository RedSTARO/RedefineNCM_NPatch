"""Build the validated NPatch build-876 entry-hook APK.

NPatch build 876 is the development artifact from 7723mod/NPatch commit 624973e. It is not a
public Release asset yet, so the JAR must be supplied locally. Build tools and JDK 21 are
required; the module and final APK are signed with the supplied keystore.
"""

import argparse
import hashlib
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path
from zipfile import ZIP_STORED, ZipFile


ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / '.local/integration'
NPATCH_SHA = '3131020aa5c78485bf6a6671d2d20d938a82a67b77830583b5a1c0277a46df32'
HOST = 'com.netease.cloudmusic'
VERSION = '9.6.43'
CODE = '9006043'
OFFICIAL_SHA = '4740f70fa2fa0c48641bf727fb1db530312292a8316f981132d8a185a041954b'
HOST_CERT = '54254d2be09daef48dedc2b4a4f497d153e14ed9d70814fc9c360ee9240827f7'
MODULE = 'com.redstar.redefinencm'
TARGET = MODULE + '.music'
RELEASE = '0.2.0'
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
    return next((Path(os.environ[key]).resolve() for key in envs if os.environ.get(key)), local)


def check_origin(apk, entry, host):
    # The signed original is stored with other ZIP records linked into it. Reading the whole
    # APK through zipfile would reject that overlap; compare the bounded stored bytes instead.
    require(entry.compress_type == ZIP_STORED and entry.file_size == entry.compress_size == host.stat().st_size,
            'Unexpected embedded original APK entry')
    with apk.open('rb') as outer, host.open('rb') as original:
        outer.seek(entry.header_offset)
        header = outer.read(30)
        require(header[:4] == b'PK\x03\x04', 'Invalid embedded original APK header')
        name_len, extra_len = struct.unpack_from('<HH', header, 26)
        require(outer.read(name_len) == entry.filename.encode(), 'Embedded original APK name mismatch')
        outer.seek(extra_len, 1)
        while chunk := original.read(1024 * 1024):
            require(outer.read(len(chunk)) == chunk, 'Embedded original APK changed')


class Builder:
    def __init__(self, tmp, password, target):
        self.tmp = tmp
        self.target = target
        self.bt = tool_home(ROOT / '.local/sdk', 'ANDROID_HOME', 'ANDROID_SDK_ROOT') / 'build-tools/37.0.0'
        jdk = tool_home(WORK / 'jdk21', 'JAVA21_HOME', 'JAVA_HOME')
        java = jdk / 'bin' / ('java' + EXE)
        javac = jdk / 'bin' / ('javac' + EXE)
        require(java.is_file() and javac.is_file(), f'Missing JDK 21: {jdk}')
        require((self.bt / ('aapt2' + EXE)).is_file(), f'Missing Android Build Tools 37.0.0: {self.bt}')
        self.java = [str(java), f'-Djava.io.tmpdir={tmp}', '-Duser.language=en', '-Dfile.encoding=UTF-8']
        self.javac = str(javac)
        self.env = dict(os.environ, RNCM_STORE_PASS=password,
                        TMP=str(tmp), TEMP=str(tmp), TMPDIR=str(tmp),
                        PATH=str(self.bt) + os.pathsep + os.environ.get('PATH', ''))

    def run(self, *args, sensitive=False):
        result = subprocess.run(args, cwd=self.tmp, env=self.env, stdin=subprocess.DEVNULL,
                                capture_output=True)
        if result.returncode:
            detail = '' if sensitive else (result.stdout + result.stderr).decode('utf-8', 'replace')[-1800:]
            raise SystemExit(f'{Path(args[0]).name} failed ({result.returncode}). {detail}')
        return result.stdout

    def badging(self, path):
        return self.run(self.bt / ('aapt2' + EXE), 'dump', 'badging', path).decode('utf-8', 'replace')

    def signers(self, path):
        verified = self.run(*self.java, '-jar', self.bt / 'lib/apksigner.jar', 'verify', '--verbose',
                            '--print-certs', path).decode('utf-8', 'replace')
        return set(re.findall(r'(?i)signer(?: #\d+)?:? certificate SHA-256 digest: ([0-9a-f]{64})', verified))

    def check_apk(self, path, label):
        info = self.badging(path)
        package = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", info)
        require(package, f'Unexpected {label} package')
        expected = {'host': HOST, 'module': MODULE, 'output': self.target}[label]
        require(package[1] == expected, f'Wrong {label} package')
        if label != 'module':
            require(package[2] == CODE and package[3] == VERSION, f'Wrong {label} version')
        else:
            require(package[3] == RELEASE, f'Wrong {label} version')
        return info, package


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--npatch-jar', type=Path, default=WORK / 'jar-v1.1.0-876-release.jar', required=False,
                        help='NPatch build-876 JAR (SHA-256 ' + NPATCH_SHA + ')')
    parser.add_argument('--host', type=Path, default=WORK / 'official.apk')
    parser.add_argument('--module', type=Path, default=WORK / 'RedefineNCM-0.2.0-module-release.apk')
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--keystore', type=Path, default=ROOT / '.local/signing/release.p12')
    parser.add_argument('--alias', default='redefinencm')
    parser.add_argument('--original-package', action='store_true',
                        help=f'Keep {HOST} instead of using the coexistence ID {TARGET}')
    parser.add_argument('--hard-slim', action='store_true', help='Trim the embedded host; requires a -PhardSlim=true module')
    parser.add_argument('--overwrite', action='store_true')
    args = parser.parse_args()
    target = HOST if args.original_package else TARGET

    password = os.environ.get('RNCM_STORE_PASS')
    require(password, 'Set RNCM_STORE_PASS for the signing keystore')
    npatch = args.npatch_jar.resolve()
    host = args.host.resolve()
    module = args.module.resolve()
    output = args.output.resolve()
    require(npatch.is_file() and sha(npatch) == NPATCH_SHA, f'Expected NPatch build-876 JAR: {npatch}')
    require(host.is_file() and sha(host) == OFFICIAL_SHA, f'Expected official 9.6.43 host APK: {host}')
    require(module.is_file(), f'Missing module APK: {module}')
    require(args.keystore.resolve().is_file(), f'Missing signing keystore: {args.keystore}')
    require(not output.exists() or args.overwrite, f'Refusing to overwrite {output}; use --overwrite')
    output.parent.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(dir=WORK, prefix='entry-') as tmp_name:
        tmp = Path(tmp_name)
        builder = Builder(tmp, password, target)
        host_info, _ = builder.check_apk(host, 'host')
        require('application-debuggable' not in host_info and 'arm64-v8a' in host_info, 'Unexpected host build')
        require(builder.signers(host) == {HOST_CERT}, 'Unexpected host signing certificate')

        module_info, _ = builder.check_apk(module, 'module')
        require('application-debuggable' not in module_info, 'Release module must not be debuggable')
        builder.run(sys.executable, '-B', ROOT / 'tools/check_module.py', module)
        module_signers = builder.signers(module)
        require(len(module_signers) == 1, 'Expected one module signing certificate')
        require(module_signers != {HOST_CERT}, 'Module must use an independent signing certificate')

        stage = tmp / 'stage'
        stage.mkdir()
        builder.run(*builder.java, '-jar', npatch, '--hidelibs', '--sigbypasslv', '4',
                     '--embed', module, '--newpackage', target, '--name', 'RedefineNCM',
                     '--npatch-keystore', '--output', stage, host)
        staged = list(stage.glob('*.apk'))
        require(len(staged) == 1, 'Expected one NPatch stage APK')

        classes = tmp / 'tools'
        classes.mkdir()
        deps = [classes, npatch]
        sources = [ROOT / 'tools/CoexistEntry.java']
        if args.hard_slim:
            for name, digest in [('dexlib2-2.5.2.jar', '5a5c8982d8bd7d6e3bb1a0713049e3c78b719ec32b20f6b619885cec30a0dd61'),
                                 ('guava-33.4.6-jre.jar', '958a035b74ff6c7d0cdff9c384524b645eb618f7117b60e1ee915f9cffd0e716')]:
                jar = WORK / name
                require(jar.is_file() and sha(jar) == digest, f'Missing or incorrect {jar}')
                deps.append(jar)
            sources.append(ROOT / 'tools/HardSlim.java')
        cp = os.pathsep.join(map(str, deps))
        builder.run(builder.javac, '-proc:none', '-encoding', 'UTF-8', '-cp', cp, '-d', classes, *sources)
        if args.hard_slim:
            raw = tmp / 'raw.apk'
            print(builder.run(*builder.java, '-Xmx800m', '-cp', cp, 'HardSlim', host, raw,
                              staged[0], tmp / 'trim.xml').decode().strip(), flush=True)
            host = tmp / 'slim.apk'
            builder.run(builder.bt / ('zipalign' + EXE), '4', raw, host)
            builder.check_apk(host, 'host')
        final = tmp / 'signed.apk'
        builder.run(*builder.java, '-cp', cp, 'CoexistEntry', host, staged[0], final,
                     args.keystore.resolve(), args.alias, target,
                     *([tmp / 'trim.xml'] if args.hard_slim else []), sensitive=True)

        output_info, output_package = builder.check_apk(final, 'output')
        require(output_package[2] == CODE and output_package[3] == VERSION, 'Unexpected output version')
        require('application-debuggable' not in output_info, 'Output must not be debuggable')
        require(builder.signers(final) == module_signers, 'Output signer differs from module signer')
        with ZipFile(final) as z:
            names = set(z.namelist())
            require('assets/npatch/config.json' in names and 'assets/npatch/loader.bin' in names,
                    'Missing NPatch entry-hook assets')
            require({n for n in names if re.fullmatch(r'classes\d*\.dex', n)} == {'classes.dex', 'classes2.dex'},
                    'Expected only NPatch entry-hook outer DEX files')
            config = json.loads(z.read('assets/npatch/config.json'))
            require(config.get('newPackage') == target and config.get('sigBypassLevel') == 4,
                     'Wrong NPatch package or signature bypass level')
            require(config.get('hideLibs') is True and config.get('debuggable') is False,
                    'Expected hideLibs and a non-debuggable NPatch configuration')
            require(config.get('appComponentFactory') == 'androidx.core.app.CoreComponentFactory',
                    'Expected the original host appComponentFactory')
            require(config.get('originalSignature') and config.get('useManager') is False,
                    'Unexpected NPatch signature or manager configuration')
            embedded = z.read('assets/npatch/modules/' + MODULE + '.apk')
            require(hashlib.sha256(embedded).hexdigest() == sha(module), 'Embedded module changed')
            check_origin(final, z.getinfo('assets/npatch/origin.apk'), host)
        tree = builder.run(builder.bt / ('aapt2' + EXE), 'dump', 'xmltree', final,
                           '--file', 'AndroidManifest.xml').decode('utf-8', 'replace')
        require(re.search(r'appComponentFactory[^\n]*"androidx\.core\.app\.CoreComponentFactory"', tree),
                'Entry-hook manifest did not keep the original component factory name')
        builder.run(builder.bt / ('zipalign' + EXE), '-c', '4', final)

        shutil.copy2(final, output)
        print('PASS: NPatch build-876 entry-hook APK written to', output)
        print('sha256', sha(output), flush=True)
        print('signer', next(iter(module_signers)), flush=True)


if __name__ == '__main__':
    try:
        main()
    except (OSError, ValueError) as error:
        raise SystemExit(f'Entry-hook build failed: {error}') from None
