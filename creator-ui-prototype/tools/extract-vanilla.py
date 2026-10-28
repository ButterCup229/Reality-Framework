"""Extract local Minecraft 1.21.1 resources for the offline editor preview.
Usage: python tools/extract-vanilla.py [path/to/minecraft_client.jar]
Resources remain Mojang/Microsoft assets, not covered by the viewer MIT license.
"""
import base64
import json
import pathlib
import sys
import zipfile

root = pathlib.Path(__file__).resolve().parent.parent
source = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else pathlib.Path.home() / '.gradle/caches/neoformruntime/artifacts/minecraft_1.21.1_client.jar'
data = dict(version='1.21.1', models={}, textures={}, states={}, names={})
with zipfile.ZipFile(source) as archive:
    if json.loads(archive.read('version.json')).get('id') != '1.21.1':
        raise ValueError('Expected Minecraft Java Edition 1.21.1 client resources')
    for name in archive.namelist():
        for folder, key in [('models', 'models'), ('blockstates', 'states')]:
            prefix = f'assets/minecraft/{folder}/'
            if name.startswith(prefix) and name.endswith('.json'):
                data[key]['minecraft:' + name[len(prefix):-5]] = json.loads(archive.read(name))
        prefix = 'assets/minecraft/textures/'
        if name.startswith((prefix + 'item/', prefix + 'block/')) and name.endswith('.png'):
            data['textures']['minecraft:' + name[len(prefix):-4]] = 'data:image/png;base64,' + base64.b64encode(archive.read(name)).decode('ascii')
    names = json.loads(archive.read('assets/minecraft/lang/en_us.json'))
    data['names'] = {k: v for k, v in names.items() if k.startswith(('item.minecraft.', 'block.minecraft.', 'entity.minecraft.'))}
assets = pathlib.Path.home() / '.gradle/caches/neoformruntime/assets'
index = assets / 'indexes/17.json'
if index.exists():
    entry = json.loads(index.read_text(encoding='utf-8')).get('objects', {}).get('minecraft/lang/zh_cn.json')
    if entry:
        digest = entry['hash']
        language = assets / 'objects' / digest[:2] / digest
        if language.exists():
            data['names'].update({k: v for k, v in json.loads(language.read_text(encoding='utf-8')).items() if k.startswith(('item.minecraft.', 'block.minecraft.', 'entity.minecraft.'))})
(root / 'vanilla-resources.json').write_text(json.dumps(data, ensure_ascii=False, separators=(',', ':')), encoding='utf-8')
print(f'Extracted Minecraft {data["version"]}: {len(data["models"])} models, {len(data["textures"])} textures, {len(data["states"])} blockstates')
