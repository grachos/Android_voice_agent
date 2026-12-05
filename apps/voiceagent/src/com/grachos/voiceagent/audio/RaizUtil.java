// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent.audio;

import com.grachos.voiceagent.Bitacora;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/**
 * Util compartido por FuenteRaiz y SumideroRaiz: ejecutar un comando por `su -c`, poner un mixer,
 * y sondear que el modo raíz es viable (binarios + mixers presentes).
 */
public final class RaizUtil {
    /** Mezcladores del A72, solo como valor de fábrica; los que se usan son los del PerfilAudio activo. */
    public static final String MIXER_UP = PerfilAudio.DEFECTO_A72.mixerUp;
    public static final String MIXER_DN = PerfilAudio.DEFECTO_A72.mixerDn;

    private RaizUtil() {}

    /** Ejecuta `su -c <cmd>` sincrónico; devuelve exit code (-1 si no se pudo lanzar). */
    public static int suSync(String cmd) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            StringBuilder salida = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String ln;
                while ((ln = br.readLine()) != null) salida.append(ln).append('\n');
            }
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                Bitacora.log("RaizUtil: timeout en `" + cmd + "`");
                return -1;
            }
            int rc = p.exitValue();
            if (rc != 0 && salida.length() > 0) {
                Bitacora.log("RaizUtil: `" + cmd + "` rc=" + rc + " · " + salida.toString().trim());
            }
            return rc;
        } catch (Exception e) {
            Bitacora.log("RaizUtil: no pude ejecutar `" + cmd + "`: " + e.getMessage());
            return -1;
        }
    }

    /** Pone un mixer booleano a 0/1 (control del tipo BOOL con 2 canales). */
    public static boolean setMixer(String nombre, int valor) {
        int rc = suSync("tinymix '" + nombre.replace("'", "'\\''") + "' " + valor);
        return rc == 0;
    }

    /** Cierra ambos mixers y los extras del perfil activo; defensa de profundidad frente a crashes previos. */
    public static void cerrarAmbosMixers() {
        PerfilAudio p = PerfilAudio.activo();
        setMixer(p.mixerUp, 0);
        setMixer(p.mixerDn, 0);
        if (!p.cerrar.isEmpty()) suSync(PerfilAudio.cmdExtras(p.cerrar));
    }

    /** Pone los extras de «abrir» del perfil (nada si no tiene). Devuelve el prefijo `a && b && ` para el comando. */
    public static String prefijoAbrir() {
        PerfilAudio p = PerfilAudio.activo();
        return p.abrir.isEmpty() ? "" : PerfilAudio.cmdExtras(p.abrir) + " && ";
    }

    /**
     * Sonda que valida que el modo raíz es viable AQUÍ Y AHORA:
     *  - su funciona (uid 0)
     *  - tinymix, tinyplay y tinycap existen (en /system/bin o /vendor/bin)
     *  - los dos mixers del perfil activo están presentes en la lista de controles
     */
    public static boolean sondearRaiz() {
        PerfilAudio p = PerfilAudio.activo();
        String bins = "for b in tinymix tinyplay tinycap; do [ -x /system/bin/$b ] || [ -x /vendor/bin/$b ] || exit 1; done";
        if (suSync(bins) != 0) {
            Bitacora.log("RaizUtil: faltan binarios tinymix/tinyplay/tinycap");
            return false;
        }
        String lista = "L=$( (tinymix; tinymix contents) 2>/dev/null )";
        String busca = "echo \"$L\" | grep -F -q -- '" + p.mixerUp + "' && echo \"$L\" | grep -F -q -- '" + p.mixerDn + "'";
        if (suSync(lista + "; " + busca) != 0) {
            Bitacora.log("RaizUtil: no veo los mixers del perfil (" + p.mixerUp + ", " + p.mixerDn + ")");
            return false;
        }
        return true;
    }

    /** Lanza un hilo daemon que drena un InputStream (típicamente stderr) a Bitácora con un prefijo. */
    public static Thread drenarAEntropia(final java.io.InputStream in, final String prefijo) {
        Thread t = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in))) {
                String ln;
                while ((ln = br.readLine()) != null) {
                    Bitacora.log(prefijo + ln);
                }
            } catch (Exception ignorado) {}
        }, "raiz-" + prefijo);
        t.setDaemon(true);
        t.start();
        return t;
    }
}
