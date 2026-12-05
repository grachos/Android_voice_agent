# Windows

> Agente Isabella — creado por David Ruiz Duarte (viajatech) · https://viajatech.com · https://github.com/viajatech/agente-isabella
> Versión PowerShell para Windows, modificada para Android Voice Agent (ver [../docs/CAMBIOS.md](../docs/CAMBIOS.md)).

**Estado honesto:** estos scripts se escribieron sin poder ejecutarlos en Windows (el entorno de desarrollo fue Linux).
Están revisados estáticamente, pero no probados. Si algo falla, el mensaje de error dice qué archivo y qué línea; arréglalo o
pídele a tu agente que lo haga con ese mensaje.

PowerShell 5.1 (el que trae Windows) o 7. Si Windows bloquea los scripts:
`Set-ExecutionPolicy -Scope CurrentUser RemoteSigned`.

| Script | Equivale a | Para qué |
|---|---|---|
| `preparar_windows.ps1 -Verificar` / `-AceptoLicencia` | `preparar_mac.sh` | JDK 17 (Temurin) y SDK de Android a nivel de usuario, sin administrador |
| `compilar.ps1 voiceagent` | `compilar.sh` | Compila y firma el APK en `apps\voiceagent\build\` |
| `instalar.ps1 voiceagent` | `instalar.sh` | Instala por Wi-Fi o USB |
| `vincular_cel.ps1 -Codigo 123456` | `vincular_cel.sh` | Vincula la Depuración inalámbrica (una vez) |
| `configurar_app.ps1` | `configurar_app.sh` | Secreto, Worker, techo, modo y perfil de audio |
| `descubrir_perfil_audio.ps1` | `herramientas/llamadas/descubrir_perfil_audio.sh` | Lee tu celular (solo lectura) y arma el perfil de audio |

Diferencias con macOS/Linux:
- **Llave de firma:** su contraseña se guarda cifrada con DPAPI en `llaves\keystore.pass.dpapi`. Solo tu usuario de Windows,
  en ESTE equipo, la abre. Si cambias de PC copia `llaves\` y, como el archivo DPAPI no viaja, vuelve a crear la llave o
  pon la contraseña en `$env:KS_PASS`. Sin la llave original no podrás actualizar la app ya instalada.
- **Node.js y Python** se instalan aparte: `winget install OpenJS.NodeJS.LTS` y `winget install Python.Python.3.12`.
- **`prueba_0r.sh`** (la prueba con llamada) y el resto de `herramientas\llamadas\*.sh` siguen siendo bash: córrelos con
  **Git Bash** o **WSL** (con WSL, usa el `adb.exe` de Windows o `adb` dentro de WSL con el servidor compartido).
- Los `.sh` deben quedar con saltos de línea LF; el `.gitattributes` del repo ya lo fuerza.
