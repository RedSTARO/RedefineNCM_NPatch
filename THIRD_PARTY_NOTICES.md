# Source and licensing

This project incorporates code from two AGPL-3.0-only projects. The corresponding
source of the Android adaptation is in this tree; see [LICENSE](LICENSE) for the
complete GNU Affero General Public License, version 3. Modified 2026-12-14 for
RedefineNCM_NPatch. Retain the original notices in individual files.

## RedefineNCM KMP and AMLL Jetpack Compose

Copyright (c) 2026 AMLL contributors and RedefineNCM KMP contributors.

- [RedSTARO/RedefineNCM_KMP, 8c2cc52](https://github.com/RedSTARO/RedefineNCM_KMP/tree/8c2cc52c9f6f945b81a0add0782a288f32aba30d)
  — [vendored Compose source](app/src/main/kotlin/com/leejlredstar/redefinencm/kmp),
  imported/adapted 2026-12-15. Includes the playback route, playback and lyric screens,
  controls, artwork, icons, typography, theme and Chinese copy. Updated 2026-12-16
  to remove home navigation and mini player replacements. The adapter reads the
  host's artwork and timer and calls player actions directly. It doesn't own the audio player or account.
  [Source comparison](tools/check_kmp_ui.py) maps moved files
  to the upstream revision and distinguishes byte-identical copies from adaptations.
  Material Symbols path data by Google is used under Apache-2.0; see the notices
  in [AppIcons.kt](app/src/main/kotlin/com/leejlredstar/redefinencm/kmp/ui/icon/AppIcons.kt).
- [RedSTARO/AMLL_Jetpack_Compose, e838864](https://github.com/RedSTARO/AMLL_Jetpack_Compose/tree/e838864fffeb29793b3d63b9096efc8d39d26b4a)
  — the exact engine pinned by that KMP commit. See [Android port](amll/UPSTREAM.md).

## Apple Music-like Lyrics

Copyright (C) the Apple Music-like Lyrics contributors.

The engine adapts `@applemusic-like-lyrics/core` 0.5.2 and `@applemusic-like-lyrics/lyric`
1.0.2 ([fd7ec2d](https://github.com/amll-dev/applemusic-like-lyrics/tree/fd7ec2d597daa2a66a37ca5f3214d6757ec17cfa)),
and `@applemusic-like-lyrics/ttml` 1.0.1 ([36e5703](https://github.com/amll-dev/applemusic-like-lyrics/tree/36e57035a735596479abe943f78846b8d1e78afc)).
This includes the lyric parser, optimizer, timeline, layout, spring, interlude,
word-mask, emphasis, reduced-motion behavior and artwork background under
AGPL-3.0-only. The translation was produced for RedefineNCM KMP on 2026-07-27
and extracted into the standalone library on 2026-09-06. The NetEase YRC parser
follows the dialect used by the original RedefineNCM host, not generic YRC.
See [original notices](https://github.com/RedSTARO/AMLL_Jetpack_Compose/blob/e838864fffeb29793b3d63b9096efc8d39d26b4a/THIRD_PARTY_NOTICES.md).

AndroidX, MaterialKolor material-color-utilities, Kotlin, kotlinx-coroutines, xmlutil, OkHttp and the compile-only
libxposed API are dependencies under their respective licenses. Third-party
client binaries, NPatch releases, cover art and lyric databases are not distributed
with this source. The license of this module grants no rights to those materials.

## Integrated Android release

The separate GitHub Release APK includes the NetEase Cloud Music Android client
9.6.43, which remains the property of its respective rights holders. This is an
unofficial, independently signed build. The client is not licensed under the AGPL.

The loader and build-time manifest/ZIP classes come from
[NPatch v1.1.0 (857)](https://github.com/7723mod/NPatch/tree/5f616ca57b4a9180e406be91d4d8a5b9576ba731),
Copyright the NPatch contributors, [GNU GPL version 3](docs/NPatch-LICENSE.txt).
The pinned [Vector core](https://github.com/Nk-Be/Vector/tree/4bfbc75c222dd9314bb925ab2b70544f5c4c7c83)
is the `core` submodule in that tree. To obtain the matching sources, clone
`https://github.com/7723mod/NPatch.git` at `v1.1.0` and run `git submodule update --init --recursive`.
The integration copies the loader without modifying its binaries; the additional
manifest transformation is in [Coexist.java](tools/Coexist.java). See the
[build and verification instructions](docs/INTEGRATE.md) for the pinned inputs.
