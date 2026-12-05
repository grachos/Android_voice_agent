#!/data/data/com.termux/files/usr/bin/bash
# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Corre en Termux: cada 30 s comprueba el 5555 y, si está apagado, lo reactiva con reactivar_5555.sh.
# Arranque: bash ~/vigilante_5555.sh &   (o automático con Termux:Boot: ~/.termux/boot/vigilante.sh)
termux-wake-lock 2>/dev/null
while true; do
  bash "$HOME/reactivar_5555.sh" >> "$HOME/vigilante.log" 2>&1
  tail -n 200 "$HOME/vigilante.log" > "$HOME/vigilante.tmp" && mv "$HOME/vigilante.tmp" "$HOME/vigilante.log"
  sleep 30
done
