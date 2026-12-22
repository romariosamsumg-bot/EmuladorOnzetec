#!/usr/bin/env python3
"""
Gera (ou atualiza) o site/nucleos.json: a lista de núcleos aprovados com a impressão digital
(SHA-256) de cada um. O app só troca um núcleo que já funciona por um que esteja nesta lista.

Como usar (depois de testar os núcleos atuais do buildbot no aparelho):
    python3 tools/cores/gerar_nucleos.py ../site/nucleos.json

- Baixa os núcleos de cada console direto do buildbot oficial do libretro (por HTTPS).
- Calcula o SHA-256 do .so (o mesmo que o app calcula ao instalar).
- Junta com a lista que já existe: mantém as 3 versões aprovadas mais recentes de cada núcleo.
- Núcleo com defeito conhecido: coloque o SHA-256 em "bloqueados" (o app nunca instala).
- Versões fixas (com "url", criadas por fixar_nucleo.py) são mantidas sempre.
"""
import datetime
import hashlib
import io
import json
import re
import sys
import urllib.request
import zipfile
from pathlib import Path

BUILDBOT = "https://buildbot.libretro.com/nightly/android/latest"
ABIS = ["arm64-v8a", "armeabi-v7a"]
KEEP = 3
REGISTRY = Path(__file__).resolve().parents[2] / "domain/src/main/kotlin/com/retroplay/domain/system/SystemRegistry.kt"


def core_ids():
    text = REGISTRY.read_text(encoding="utf-8")
    ids = set(re.findall(r'CoreDescriptor\(\s*(?:id\s*=\s*)?"([a-z0-9_]+)"', text))
    return sorted(ids)


def fetch(core, abi):
    url = f"{BUILDBOT}/{abi}/{core}_libretro_android.so.zip"
    with urllib.request.urlopen(url, timeout=120) as resp:
        version = (resp.headers.get("ETag") or resp.headers.get("Last-Modified") or "").strip('"')
        data = resp.read()
    with zipfile.ZipFile(io.BytesIO(data)) as zf:
        so = zf.read(f"{core}_libretro_android.so")
    if so[:4] != b"\x7fELF":
        raise ValueError("não é uma biblioteca ELF")
    return hashlib.sha256(so).hexdigest(), version, len(so)


def main():
    out = Path(sys.argv[1] if len(sys.argv) > 1 else "nucleos.json")
    current = json.loads(out.read_text(encoding="utf-8")) if out.exists() else {}
    cores = current.get("nucleos", {})
    today = datetime.date.today().isoformat()
    for core in core_ids():
        for abi in ABIS:
            try:
                sha, version, size = fetch(core, abi)
            except Exception as e:  # núcleo fora do ar: mantém o que já estava aprovado
                print(f"  {core} {abi}: falhou ({e})", file=sys.stderr)
                continue
            old = cores.setdefault(core, {}).get(abi, [])
            same = next((e for e in old if e["sha256"] == sha), None)
            entries = [e for e in old if e["sha256"] != sha]
            entry = {"sha256": sha, "versao": version, "tamanho": size, "aprovado": today}
            if same and same.get("url"):
                entry["url"] = same["url"]
            entries.insert(0, entry)
            # As versões fixas (com "url", guardadas no site) nunca saem da lista.
            pinned = [e for e in entries if e.get("url")]
            rest = [e for e in entries if not e.get("url")]
            keep = rest[:max(KEEP - len(pinned), 1)]
            cores[core][abi] = [e for e in entries if e in pinned or e in keep]
            print(f"  {core} {abi}: {sha[:16]}… ({size // 1024} KB)")
    result = {
        "formato": 1,
        "atualizado": today,
        "nucleos": {k: cores[k] for k in sorted(cores)},
        "bloqueados": current.get("bloqueados", []),
    }
    out.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Lista salva em {out}")


if __name__ == "__main__":
    main()
