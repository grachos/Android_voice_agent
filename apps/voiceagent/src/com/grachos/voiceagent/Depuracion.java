// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import android.content.Context;
import android.provider.Settings;

/**
 * Enciende la «Depuración inalámbrica» si el celular la apagó (p. ej. tras reiniciar). Solo funciona si la persona
 * concedió una vez, por adb, el permiso WRITE_SECURE_SETTINGS (lo hace configurar_app). Sin él no hace nada.
 * Lo que sigue (reactivar el puerto 5555) lo hace el vigilante de Termux: herramientas/termux/.
 */
final class Depuracion {
    private static final String CLAVE = "adb_wifi_enabled";

    private Depuracion() {}

    /** @return true si ya estaba encendida o se encendió ahora; false si no se pudo (sin permiso, etc.). */
    static boolean encender(Context ctx) {
        try {
            if (Settings.Global.getInt(ctx.getContentResolver(), CLAVE, 0) == 1) return true;
            boolean ok = Settings.Global.putInt(ctx.getContentResolver(), CLAVE, 1);
            Bitacora.log("Depuración inalámbrica estaba apagada: " + (ok ? "la encendí." : "no pude encenderla."));
            return ok;
        } catch (SecurityException e) {
            Bitacora.log("Depuración inalámbrica apagada y sin permiso para encenderla (falta pm grant WRITE_SECURE_SETTINGS; corre configurar_app).");
            return false;
        } catch (RuntimeException e) {
            Bitacora.log("Depuración inalámbrica: " + e.getClass().getSimpleName());
            return false;
        }
    }
}
