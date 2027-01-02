#!/usr/bin/env python3
"""Check the separately built first-party archive and its local debug pin."""
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile
import re
import sys

root = Path(__file__).resolve().parents[1]
apk = root / 'app/build/outputs/apk/debug/app-debug.apk'
pack = root / 'ui-packs/original/native/build/distributions/Original.vesperui'
src = root / 'app/src'
host = Path('java/in/nishantapps/vesper/sandbox/OriginalComposeHost.kt')
debug = (src / 'debug' / host).read_text()
release = (src / 'release' / host).read_text()
pin = re.search(r'const val digest = "([a-f0-9]{64})"', debug).group(1)
assert 'val digest: String? = null' in release and 'ClassLoader' not in release
assert 'verifiedPack(NATIVE_ORIGINAL, archive)' in debug
assert 'NATIVE_ORIGINAL !in sdkUiPacks' in debug
assert 'type.classLoader === loader' in debug
assert 'method.returnType == Function4::class.java' in debug
assert 'screenType.cast(' in debug and 'screen is Function4' not in debug
assert 'name != NATIVE_ORIGINAL' in (src / 'main' / host.parent / 'UiWorker.kt').read_text()
for path in src.rglob('*.kt'):
    if 'InMemoryDexClassLoader' in path.read_text():
        assert path in {src/'debug'/host, src/'main'/host.parent/'UiWorker.kt'}, path
if '--source-only' in sys.argv:
    print('PASS: debug-only Original loader, isolated SDK worker')
    sys.exit()
assert sha256(pack.read_bytes()).hexdigest() == pin, 'Pack differs from the approved digest'
with ZipFile(pack) as z:
    assert z.namelist() == ['classes.dex']
    dex = z.read('classes.dex')
assert dex.startswith(b'dex\n') and len(dex) <= 4194304
# Check method definitions, not references (the host and pack share model types).
# Read the class_data method lists from each DEX to detect stale host implementations.
def methods(dex, adapters=False, references=False):
    import struct
    def word(offset):
        return struct.unpack_from('<I', dex, offset)[0]
    def leb():
        nonlocal cursor
        value = 0
        for shift in range(0, 35, 7):
            byte = dex[cursor]
            cursor += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value
        raise ValueError('Malformed DEX integer')
    def string(index):
        nonlocal cursor
        saved = cursor
        cursor = word(word(60) + index * 4)
        leb()
        value = dex[cursor:dex.index(b'\0', cursor)]
        cursor = saved
        return value
    def type_name(index):
        return string(word(word(68) + 4 * index))
    def short(offset):
        return struct.unpack_from('<H', dex, offset)[0]
    def signature(method):
        offset = word(92) + 8 * method
        proto = word(76) + short(offset + 2) * 12
        args = word(proto + 8)
        params = tuple(type_name(short(args + 4 + 2*i)) for i in range(word(args))) if args else ()
        return type_name(short(offset)), string(word(offset + 4)), params, type_name(word(proto + 4))
    if references:
        cursor = 0
        for method in range(word(88)):
            if type_name(short(word(92) + 8*method)) in adapter_types:
                yield signature(method)
        return
    for index in range(word(96)):
        entry = word(100) + 32 * index
        cursor = word(entry + 24)
        if not cursor:
            continue
        owner = string(word(word(68) + 4 * word(entry)))
        if not (owner in adapter_types if adapters else owner.startswith(b'Lin/nishantapps/vesper/ui/')):
            continue
        static, instance, direct, virtual = (leb() for _ in range(4))
        for _ in range(static + instance):
            leb()
            leb()
        for count in (direct, virtual):
            method = 0
            for _ in range(count):
                method += leb()
                leb()
                leb()
                yield signature(method) if adapters else string(word(word(92) + method * 8 + 4)).split(b'-')[0]

owned = set(b"""
    MiniPlayerSurface SwipeableMiniPlayer MiniPlayerStyleOptions
    VesperSheet GlassConfirmContent rememberGlassRefraction smokyChrome frostedChrome
    TrackArtworkExchange TrackTextExchange VinylSeekFace playerGestureSurface
    immersiveFooterSmoke PlaybackOptions SleepTimerControl SongMenuContent
    SongShareSheet MoodSessionDialog AppBackground InkFluidBackground rememberFluidMotion
    matchingSettingsCategories PlayerLyrics KaraokeLine TimedLyricViewport
    GlassActionButton GlassChoiceChip GlassTextField GlassSlider GlassIcon glass
    LiquidGlassSwitch LiquidGlassSeekBar rememberSwitchLens EqualizerRoom EqResponseChart
    DeviceEqualizerOptions PlayerLayoutOptions BackgroundSettings LyricsAppearanceOptions
    QualityDetailsContent Vinyl BackgroundPalette EditableQueue rememberPreparedFluid
""".split())
# Material still has native fallback surfaces. Original must supply its own
# implementations and cannot link back to those fallback functions.
pack_surfaces = set(b"""
    VesperWordmarkEmblem Cover ProviderIcon Headline QualityTag MusicVideoSurface
    ReorderableQueueList QueueTrackLine QueueSongPicker CastSheet DeviceMusicControls
    ChangelogContent ReleaseTimeline GoogleFontPicker LanguagePicker InsightsContent
    FeedbackSheet YoutubeAccountSettingsPage UpdateOptions
""".split())
packed = set(methods(dex))
assert not pack_surfaces - packed, f'Missing pack surfaces: {pack_surfaces - packed}'
print(f'PASS: {len(pack_surfaces)} shared surfaces implemented in Original')
assert not owned - packed, f'Original missing implementations: {owned - packed}'
if '--pack-only' in sys.argv:
    print(f'PASS: {len(owned)} UI methods and archive digest verified')
    sys.exit()

with ZipFile(apk) as z:
    core = b''.join(z.read(x) for x in z.namelist() if x.endswith('.dex'))
assert pin.encode() in core
adapter_types = (b'Lvesper/compose/NativeArtwork;', b'Lvesper/compose/NativeSession;', b'Lvesper/compose/NativeUpdates;', b'Lvesper/compose/model/SdkPlaybackState;')
required = set(methods(dex, references=True))
with ZipFile(apk) as z:
    provided = {sig for name in z.namelist() if name.endswith('.dex')
                for sig in methods(z.read(name), adapters=True)}
assert required and not required - provided, list(required - provided)[:8]
print(f'PASS: {len(required)} Compose adapter method signatures resolve in the APK')
for model in ('SdkAlbum', 'SdkTrack', 'SdkScreen', 'SdkDownload', 'SdkAccount', 'SdkPlaybackState'):
    descriptor = ('Lvesper/compose/model/' + model + ';').encode()
    assert descriptor in dex and descriptor in core, model
for adapter in adapter_types:
    assert adapter in dex and adapter in core, adapter
for raw in (b'Lin/nishantapps/vesper/core/state/RoomModel;', b'Lin/nishantapps/vesper/data/updates/UpdateController;'):
    assert raw not in dex, raw
for name in ['OriginalMainActivityKt','ui/player/OriginalPlayerScreenKt','ui/home/OriginalHomeShowcaseKt',
             'ui/settings/OriginalSettingsScreenKt','ui/library/OriginalLibraryScreenKt',
             'ui/search/OriginalSearchScreenKt','ui/album/OriginalAlbumScreenKt']:
    descriptor = ('Lin/nishantapps/vesper/'+name+';').encode()
    assert descriptor in dex and descriptor not in core, name
print('PASS: debug pin matches Original.vesperui and Compose screen classes are external to Core')

with ZipFile(apk) as z:
    hosted = {method for name in z.namelist() if name.endswith('.dex')
              for method in methods(z.read(name))}
assert not owned & hosted, f'Original implementations still in Core: {owned & hosted}'
print(f'PASS: {len(owned)} Original UI methods defined only in pack')

