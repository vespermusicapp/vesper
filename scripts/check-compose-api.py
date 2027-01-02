#!/usr/bin/env python3
"""Check the local first-party Compose build, without loading any UI code."""
from pathlib import Path
from zipfile import ZipFile
import os
from struct import unpack_from

def runtime_types(dex):
    """DEX type_ids are runtime dependencies. Kotlin type aliases in d2 are strings only."""
    def word(pos):
        return unpack_from('<I', dex, pos)[0]
    def descriptor(index):
        pos = word(word(60) + 4 * index)
        while dex[pos] & 128:
            pos += 1
        return dex[pos+1:dex.index(b'\0', pos+1)].lstrip(b'[')
    return {descriptor(word(word(68) + 4 * i)) for i in range(word(64))}


root = Path(__file__).resolve().parents[1]
build = root / 'build/original-compose'
native = root / 'ui-packs/original/native'
sdk = build / 'sdk-v2'
host = Path((build / 'host').read_text())
for name in ('cp', 'plugin', 'compiler'):
    for path in (sdk / name).read_text().strip().split(os.pathsep):
        p = Path(path).resolve()
        assert p.is_file() and not p.is_relative_to(root), p

adapters = ('vesper/compose/NativeArtwork', 'vesper/compose/NativeSession', 'vesper/compose/NativeUpdates')
blocked = ('in/nishantapps/vesper/core/state/RoomModel', 'in/nishantapps/vesper/data/updates/UpdateController')
models = tuple('vesper/compose/model/' + n for n in (
    'SdkAlbum', 'SdkTrack', 'SdkScreen', 'SdkDownload', 'SdkAccount', 'SdkPlaybackState'))
legacy = tuple('in/nishantapps/vesper/' + n for n in (
    'core/model/Record', 'core/model/Track', 'core/model/Screen', 'data/downloads/DownloadTask',
    'data/catalog/YouTubeAccountInfo'))
host_surfaces = tuple('in/nishantapps/vesper/ui/' + path for path in (
    'components/VisualsKt', 'components/QualityBadgesKt', 'navigation/NavigationChromeKt',
    'player/EditableQueueKt', 'player/CastSheetKt', 'player/MusicVideoSurfaceKt',
    'settings/GoogleFontPickerKt', 'settings/LanguagePickerKt', 'settings/ChangelogContentKt',
    'library/DeviceMusicControlsKt', 'settings/FeedbackSheetKt', 'settings/UpdateOptionsKt',
    'settings/YoutubeAccountSettingsPageKt', 'insights/InsightsScreenKt'))
with ZipFile(sdk / 'compose-models.jar') as contract:
    for model in models:
        assert model + '.class' in contract.namelist(), model
    for name in contract.namelist():
        if name.endswith('.class'):
            assert b'in/nishantapps/vesper/' not in contract.read(name), name
with ZipFile(sdk / 'compose-api.jar') as api:
    assert not any(n.startswith('in/nishantapps/vesper/R$') or n == 'in/nishantapps/vesper/R.class' for n in api.namelist())
    for model in models + legacy:
        assert model + '.class' not in api.namelist(), model
    for name in adapters:
        assert name + '.class' in api.namelist()
    for name in blocked + host_surfaces:
        assert name + '.class' not in api.namelist()
    with ZipFile(native / 'build/original-compose/screens.jar') as screens:
        classes = [n for n in screens.namelist() if n.endswith('.class')]
        for cls in classes:
            assert not (host / cls).exists() and cls not in api.namelist(), cls
            data = screens.read(cls)
            for name in blocked:
                assert name.encode() not in data, (cls, name)
with ZipFile(native / 'build/distributions/Original.vesperui') as archive:
    dex = archive.read('classes.dex')
    types = runtime_types(dex)
    for name in legacy + host_surfaces:
        assert ('L' + name + ';').encode() not in types, name
    for name in adapters + models:
        assert ('L' + name + ';').encode() in types, name
    for name in blocked:
        assert name.encode() not in dex, name
print(f'PASS: {len(classes)} pack classes, SDK-only compile inputs, no Core model or update controller references')

