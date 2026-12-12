"""Bundle a successfully built JAR into the existing CurseForge pack, without replacing its files."""
from pathlib import Path
import json, zipfile
ROOT = Path(__file__).resolve().parents[1]
jar = ROOT / 'build/libs/construct-for-space-1.21.1-3.0.0-alpha.1.jar'
base = ROOT / 'packaging/base-pack.zip'
out = ROOT / 'build/Create_Aeronautics_Nichirin_Expanded_v0.4-alpha_CurseForge.zip'
required = {'META-INF/neoforge.mods.toml','com/constructforspace/ConstructForSpace.class','com/constructforspace/client/CatalogScreen.class'}
with zipfile.ZipFile(jar) as j:
    assert required.issubset(j.namelist()), 'Incomplete JAR'
    for name in required:
        if name.endswith('.class'):
            assert j.read(name)[:4] == b'\xca\xfe\xba\xbe', 'Invalid bytecode'
with zipfile.ZipFile(base) as src:
    m = json.loads(src.read('manifest.json'))
    assert m['minecraft']['version'] == '1.21.1'
    assert len(m['files']) == 78
    m['version'] = '0.4-alpha-cfs'
    override = m['overrides'].rstrip('/')
    jar_name = override + '/mods/' + jar.name
    assert jar_name not in src.namelist()
    with zipfile.ZipFile(out, 'w', compression=zipfile.ZIP_DEFLATED) as dst:
        for entry in src.infolist():
            if entry.filename == 'manifest.json':
                dst.writestr(entry, json.dumps(m, indent=2, ensure_ascii=False))
            else:
                dst.writestr(entry, src.read(entry))
        dst.write(jar, jar_name)
        dst.writestr(override + '/Construct-for-Space-RU.txt', 'Construct for Space 3.0.0 alpha. Обычная палка + Alt+F. Исходная сборка v0.3.1 (78 записей CurseForge) сохранена, добавлен один локальный JAR. Проверьте запуск в новом мире. На сервере мод также должен быть установлен.\n')
with zipfile.ZipFile(out) as check:
    assert check.testzip() is None
    assert check.read(jar_name) == jar.read_bytes()
print(out)
