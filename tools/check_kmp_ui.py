#!/usr/bin/env python3
"""Compare the vendored Compose sources against the pinned KMP git objects (no checkout needed)."""
import argparse
import difflib
import subprocess
from pathlib import Path

REV = '8c2cc52c9f6f945b81a0add0782a288f32aba30d'
PACKAGE = 'com/leejlredstar/redefinencm/kmp'
ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / 'app/src/main/kotlin' / PACKAGE
MOVED = {
    'player/MediaInfo.kt': 'player/PlatformPlayer.kt',
    'ui/amll/LyricStateOverlay.kt': 'lyric/LyricStateOverlay.kt',
    'ui/theme/BitmapTheme.kt': 'util/CoilImageTheme.android.kt',
    'ui/theme/MaterialArtworkSeeds.kt': 'util/MaterialArtworkSeeds.kt',
}
# Neither the Android session adapter nor generated copy is an upstream UI file.
LOCAL = {'player/PlatformPlayer.kt', 'i18n/AppStrings.kt'}
EXACT = {'PlaybackClock.kt', 'PlaybackReflow.kt', 'PlaybackSeekBar.kt', 'PlaybackViewport.kt', 'WindowFold.kt'}
ENTRIES = {'ui/component/AutoHideMiniPlayerController.kt',
           'ui/amll/NativeAmllScreen.kt', 'ui/screen/NowPlayingScreen.kt', 'ui/screen/LandscapeNowPlaying.kt',
           'ui/theme/Theme.kt'}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('upstream', type=Path, nargs='?', default=ROOT.parent / 'RedefineNCM_KMP')
    parser.add_argument('--diff', help='Show the full diff for one relative KMP file, e.g. ui/screen/NowPlayingScreen.kt')
    args = parser.parse_args()
    files = {p.relative_to(DEST).as_posix(): p for p in DEST.rglob('*.kt')}
    missing = (ENTRIES - files.keys()) | (EXACT - {p.name for p in files.values()})
    if missing:
        parser.error(f'Missing KMP sources: {sorted(missing)}')
    if args.diff and args.diff not in files.keys() - LOCAL:
        parser.error('Choose a relative path to an imported KMP file')
    total = matched = count = 0
    for rel in sorted(files.keys() - LOCAL):
        if args.diff and rel != args.diff:
            continue
        path = files[rel]
        name = MOVED.get(rel, rel)
        source_set = 'androidMain' if name.endswith('.android.kt') else 'commonMain'
        original = f'shared/src/{source_set}/kotlin/{PACKAGE}/{name}'
        data = subprocess.check_output(['git', '-C', str(args.upstream), 'show', f'{REV}:{original}'])
        if path.name in EXACT and data != path.read_bytes():
            parser.error(f'Expected byte-identical copy: {rel}')
        before = data.decode().splitlines()
        after = path.read_text(encoding='utf-8').splitlines()
        if args.diff:
            print('\n'.join(difflib.unified_diff(before, after, original, rel, lineterm='')))
            return
        same = sum(block.size for block in difflib.SequenceMatcher(None, before, after, autojunk=False).get_matching_blocks())
        print(f'{same:4d}/{len(after):4d} {rel}')
        matched += same
        total += len(after)
        count += 1
    print(f'{count} sources: {matched}/{total} matching lines (including comments and whitespace); {REV}')


if __name__ == '__main__':
    main()
