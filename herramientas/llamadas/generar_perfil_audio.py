#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): descubrimiento de perfil de audio (ver docs/CAMBIOS.md).
"""Genera un perfil de audio (JSON) para el modo raíz a partir de lo que el celular dice de sí mismo.

Entrada (carpeta --dir, la deja descubrir_perfil_audio.sh): mixers.txt (salida de `tinymix`), asound.txt
(/proc/asound/pcm, ---, /proc/asound/cards) y modelo.txt (getprop). Solo lee texto: no toca el celular.

Solo entiende la familia Qualcomm (mezcladores «Incall_Music … MultiMediaN» y «MultiMediaM Mixer VOC_REC_DL»).
Si algo falta o es ambiguo NO inventa: lista los candidatos y sale con 1. El perfil sale siempre con
"verificado": false; se marca verdadero a mano solo después de pasar prueba_0r.sh --perfil.
Uso: generar_perfil_audio.py --dir CARPETA [--salida perfil.json]
"""
import argparse, json, re, sys
from datetime import date


def nombres_mixers(texto):
    r = []
    for ln in texto.splitlines():
        cols = ln.rstrip("\r").split("\t")
        if len(cols) >= 4 and cols[0].strip().isdigit():
            r.append(re.sub(r"\s{3,}.*$", "", cols[3]).strip())
    return r


def dispositivos(texto):
    """[(tarjeta, dispositivo, nombre, tiene_playback, tiene_capture)] de /proc/asound/pcm."""
    r = []
    for ln in texto.split("---")[0].splitlines():
        m = re.match(r"\s*(\d+)-(\d+):\s*([^:]*?)\s*(?:\(\*\))?\s*:(.*)$", ln)
        if m:
            resto = m.group(4).lower()
            r.append((int(m.group(1)), int(m.group(2)), m.group(3).strip(), "playback" in resto, "capture" in resto))
    return r


def unico(candidatos, que):
    if len(candidatos) == 1:
        return candidatos[0]
    print("%s: %s" % (que, "no encontrado" if not candidatos else "ambiguo, candidatos:"), file=sys.stderr)
    for c in candidatos:
        print("   - %s" % (c,), file=sys.stderr)
    return None


def generar(mixers, asound, modelo):
    ups = [n for n in mixers if re.search(r"Incall.?Music.*Mixer.*MultiMedia\d+", n, re.I)]
    dns = [n for n in mixers if re.search(r"MultiMedia\d+ Mixer VOC_REC_DL$", n, re.I)] or \
          [n for n in mixers if re.search(r"MultiMedia\d+ Mixer VOC_REC_UL$", n, re.I)]
    up = unico(ups, "mixer de subida (Incall_Music)")
    dn = unico(dns, "mixer de bajada (VOC_REC_DL)")
    if not up or not dn:
        return None
    n_up = re.search(r"MultiMedia(\d+)", up, re.I).group(1)
    n_dn = re.search(r"MultiMedia(\d+)", dn, re.I).group(1)
    disp = dispositivos(asound)
    pu = unico([d for d in disp if d[2].lower() == "multimedia" + n_up and d[3]], "PCM de subida MultiMedia" + n_up)
    pd = unico([d for d in disp if d[2].lower() == "multimedia" + n_dn and d[4]], "PCM de bajada MultiMedia" + n_dn)
    if not pu or not pd:
        return None
    if pu[0] != pd[0]:
        print("La subida y la bajada están en tarjetas distintas (%d y %d): no lo resuelvo solo." % (pu[0], pd[0]), file=sys.stderr)
        return None
    return {"nombre": modelo or "descubierto", "tarjeta": pu[0], "pcm_up": pu[1], "pcm_dn": pd[1],
            "mixer_up": up, "mixer_dn": dn, "abrir": [], "cerrar": [], "verificado": False,
            "fuente": "descubierto %s %s" % (modelo or "?", date.today().isoformat())}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", required=True)
    ap.add_argument("--salida")
    a = ap.parse_args()
    leer = lambda f: open("%s/%s" % (a.dir, f), encoding="utf-8", errors="replace").read()
    try:
        modelo = re.sub(r"[^A-Za-z0-9 _.-]", "", leer("modelo.txt").splitlines()[0])[:40]
    except (OSError, IndexError):
        modelo = ""
    perfil = generar(nombres_mixers(leer("mixers.txt")), leer("asound.txt"), modelo)
    if perfil is None:
        print("No pude armar el perfil: este celular no parece Qualcomm o hay que investigar sus mezcladores a mano "
              "(revisa mixers.txt y asound.txt).", file=sys.stderr)
        return 1
    salida = json.dumps(perfil, ensure_ascii=False, indent=2)
    if a.salida:
        open(a.salida, "w", encoding="utf-8").write(salida + "\n")
        print("Perfil escrito en %s (verificado=false: pruébalo con prueba_0r.sh --perfil)" % a.salida)
    else:
        print(salida)
    return 0


if __name__ == "__main__":
    sys.exit(main())
