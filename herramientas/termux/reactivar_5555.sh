#!/data/data/com.termux/files/usr/bin/bash
# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Corre DENTRO del celular, en Termux. Reactiva «adb tcpip 5555» sin la PC.
# Requisitos (una sola vez): pkg install android-tools nmap python · Depuración inalámbrica activa y ya emparejada
# (adb pair) · Termux autorizado en el 5555 («Permitir siempre»).
# Uso: bash reactivar_5555.sh [IP_del_celular]   (si no se da, usa ~/.ip_celular o la IP de wlan0)
set -u
IP="${1:-}"
# IP actual del celular (sin permisos: es el truco del socket UDP, no envía nada). Requiere: pkg install python
if [ -z "$IP" ] && command -v python3 >/dev/null; then
  IP="$(python3 -c "import socket;s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM);s.connect(('8.8.8.8',80));print(s.getsockname()[0])" 2>/dev/null)"
fi
# Solo redes locales: con datos móviles no hay Depuración inalámbrica que reactivar.
case "$IP" in 10.*|192.168.*|172.1[6-9].*|172.2[0-9].*|172.3[01].*) ;; *) IP="";; esac
[ -z "$IP" ] && [ -f "$HOME/.ip_celular" ] && IP="$(tr -d ' \n' < "$HOME/.ip_celular")"
if [ -z "$IP" ]; then echo "No encuentro la IP del celular (¿sin Wi-Fi?). Uso: bash reactivar_5555.sh 192.168.X.X"; exit 2; fi
echo "$IP" > "$HOME/.ip_celular"

ok() { adb -s "$IP:$1" shell id 2>/dev/null | grep -q 'uid=2000'; }

adb connect "$IP:5555" >/dev/null 2>&1
if ok 5555; then [ -t 1 ] && echo "El 5555 ya estaba activo. Nada que hacer."; exit 0; fi

command -v nmap >/dev/null || { echo "Falta nmap: pkg install nmap"; exit 3; }
echo "5555 apagado. Buscando el puerto de la Depuración inalámbrica en $IP …"
# Limpia conexiones viejas u «offline» del servidor adb (si no, ningún puerto conecta).
adb disconnect >/dev/null 2>&1; adb kill-server >/dev/null 2>&1; adb start-server >/dev/null 2>&1
for RANGO in 30000-50000 1024-29999 50001-65535; do
  for P in $(nmap -Pn -n -T4 --open -p "$RANGO" "$IP" 2>/dev/null | sed -n 's|^\([0-9]*\)/tcp.*|\1|p'); do
    adb connect "$IP:$P" >/dev/null 2>&1
    if ok "$P"; then
      echo "Encontrado el puerto $P. Reactivando el 5555 …"
      adb -s "$IP:$P" tcpip 5555 >/dev/null 2>&1
      sleep 5
      adb connect "$IP:5555" >/dev/null 2>&1
      if ok 5555; then echo "LISTO: 5555 activo."; exit 0; fi
      echo "Se envió tcpip pero el 5555 no responde todavía."; exit 4
    fi
    adb disconnect "$IP:$P" >/dev/null 2>&1
  done
done
echo "No encontré la Depuración inalámbrica. ¿Está activa y con Wi-Fi conectado?"; exit 5
