#!/usr/bin/env python3
"""
Fixa a versão de um núcleo: guarda o zip do buildbot no site e aponta o nucleos.json para ele.
O app passa a baixar SEMPRE esta versão (testada por nós), não a do dia do buildbot.

Como usar (depois de testar o núcleo atual do buildbot no aparelho):
    python3 tools/cores/fixar_nucleo.py armsx2 arm64-v8a ../site

- Baixa <núcleo>_libretro_android.so.zip do buildbot oficial (HTTPS).
- Confere que é uma biblioteca ELF e calcula o SHA-256 do .so (o mesmo que o app calcula).
- Copia o zip para site/nucleos/<núcleo>-<abi>-<sha12>.zip (sem alterar o conteúdo).
- Põe a versão no topo da lista do núcleo no site/nucleos.json, com "url" relativo.
Para trocar de versão, rode de novo com o núcleo novo já testado; para voltar, apague a
entrada nova (o app pega a próxima que tiver "url").
"""
import datetime
import hashlib
import io
import json
import sys
import urllib.request
import zipfile
from pathlib import Path

BUILDBOT = "https://buildbot.libretro.com/nightly/android/latest"


def main():
    if len(sys.argv) != 4:
        print(__doc__)
        sys.exit(1)
    core, abi, site = sys.argv[1], sys.argv[2], Path(sys.argv[3])
    url = f"{BUILDBOT}/{abi}/{core}_libretro_android.so.zip"
    with urllib.request.urlopen(url, timeout=300) as resp:
        version = (resp.headers.get("ETag") or resp.headers.get("Last-Modified") or "").strip('"')
        data = resp.read()
    with zipfile.ZipFile(io.BytesIO(data)) as zf:
        so = zf.read(f"{core}_libretro_android.so")
    if so[:4] != b"\x7fELF":
        sys.exit("não é uma biblioteca ELF")
    sha = hashlib.sha256(so).hexdigest()
    name = f"nucleos/{core}-{abi}-{sha[:12]}.zip"
    (site / "nucleos").mkdir(parents=True, exist_ok=True)
    (site / name).write_bytes(data)

    out = site / "nucleos.json"
    current = json.loads(out.read_text(encoding="utf-8")) if out.exists() else {"formato": 1, "nucleos": {}, "bloqueados": []}
    today = datetime.date.today().isoformat()
    entries = [e for e in current.setdefault("nucleos", {}).setdefault(core, {}).get(abi, []) if e["sha256"] != sha]
    entries.insert(0, {"sha256": sha, "versao": version, "tamanho": len(so), "aprovado": today, "url": name})
    current["nucleos"][core][abi] = entries
    current["nucleos"] = {k: current["nucleos"][k] for k in sorted(current["nucleos"])}
    current["atualizado"] = today
    ordered = {"formato": current.get("formato", 1), "atualizado": today, "nucleos": current["nucleos"], "bloqueados": current.get("bloqueados", [])}
    out.write_text(json.dumps(ordered, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"{core} {abi}: {sha[:16]}… ({len(so) // 1024} KB) fixado em {name}")


if __name__ == "__main__":
    main()
