// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;

/**
 * Mantiene la pantalla encendida (y, si estaba desbloqueada, sin que se bloquee sola) mientras la persona lo pida,
 * con un tope de horas. Usa un wake lock de pantalla (permiso WAKE_LOCK, normal: no pide nada) y, si
 * configurar_app concedió WRITE_SECURE_SETTINGS, también «Mantener activo» con cualquier cargador (se devuelve al
 * valor anterior al apagar). No quita ningún PIN: si alguien bloquea con el botón de encendido o se reinicia el
 * celular, el bloqueo sigue ahí.
 */
final class PantallaActiva {
    private static final String CLAVE_FIN = "pa_fin_ms", CLAVE_PREV = "pa_prev_stayon", CLAVE_HORAS = "pa_horas";
    private static final String STAYON = "stay_on_while_plugged_in";
    static final int HORAS_DEFECTO = 8, HORAS_MAX = 24;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static PowerManager.WakeLock cerrojo;
    private static Runnable vence;

    private PantallaActiva() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(Tokens.PREFS, Context.MODE_PRIVATE);
    }

    static int horas(Context ctx) { return Math.max(1, Math.min(HORAS_MAX, prefs(ctx).getInt(CLAVE_HORAS, HORAS_DEFECTO))); }
    static void guardarHoras(Context ctx, int h) { prefs(ctx).edit().putInt(CLAVE_HORAS, Math.max(1, Math.min(HORAS_MAX, h))).apply(); }

    /** Milisegundos que le quedan (0 si está apagada o ya venció). */
    static long restanteMs(Context ctx) { return Math.max(0, prefs(ctx).getLong(CLAVE_FIN, 0) - System.currentTimeMillis()); }
    static boolean activa(Context ctx) { return restanteMs(ctx) > 0; }

    static synchronized void encender(Context ctx, int horas) {
        Context app = ctx.getApplicationContext();
        guardarHoras(app, horas);
        long fin = System.currentTimeMillis() + Math.max(1, Math.min(HORAS_MAX, horas)) * 3600_000L;
        SharedPreferences p = prefs(app);
        SharedPreferences.Editor ed = p.edit().putLong(CLAVE_FIN, fin);
        // Valor anterior de «Mantener activo» (solo la primera vez, para no pisarlo con nuestro propio 7).
        if (!p.contains(CLAVE_PREV)) {
            try { ed.putInt(CLAVE_PREV, Settings.Global.getInt(app.getContentResolver(), STAYON, 0)); }
            catch (RuntimeException e) { ed.putInt(CLAVE_PREV, 0); }
        }
        ed.commit();
        aplicar(app);
    }

    /** Pone el wake lock y el «mantener activo» según lo guardado; si ya venció, lo apaga. */
    static synchronized void aplicar(Context ctx) {
        Context app = ctx.getApplicationContext();
        long resta = restanteMs(app);
        if (resta <= 0) { apagarInterno(app, prefs(app).contains(CLAVE_PREV) || prefs(app).getLong(CLAVE_FIN, 0) != 0); return; }
        try {
            if (cerrojo == null) {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                // SCREEN_BRIGHT_WAKE_LOCK está «deprecado», pero sigue siendo la única forma de mantener la pantalla desde
                // un servicio sin una actividad delante (FLAG_KEEP_SCREEN_ON solo vale con la actividad visible).
                @SuppressWarnings("deprecation")
                PowerManager.WakeLock w = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE, "persona:pantalla");
                w.setReferenceCounted(false);
                cerrojo = w;
            }
            if (cerrojo.isHeld()) cerrojo.release();
            cerrojo.acquire(resta + 1000);
        } catch (RuntimeException e) {
            Bitacora.log("Pantalla activa: no pude tomar el wake lock (" + e.getClass().getSimpleName() + ").");
        }
        try {
            Settings.Global.putInt(app.getContentResolver(), STAYON, 7); // con cargador de pared, USB o inalámbrico
        } catch (RuntimeException e) {
            Bitacora.log("Pantalla activa: sin permiso para «Mantener activo» con cargador (corre configurar_app); sigo solo con el wake lock.");
        }
        if (vence != null) H.removeCallbacks(vence);
        vence = () -> apagar(app);
        H.postDelayed(vence, resta + 500);
        Bitacora.log("Pantalla activa: encendida por " + (resta / 60000) + " min más.");
    }

    static synchronized void apagar(Context ctx) { apagarInterno(ctx.getApplicationContext(), true); }

    private static void apagarInterno(Context app, boolean avisar) {
        if (vence != null) { H.removeCallbacks(vence); vence = null; }
        try { if (cerrojo != null && cerrojo.isHeld()) cerrojo.release(); } catch (RuntimeException ignorado) { /* ya no estaba */ }
        SharedPreferences p = prefs(app);
        if (p.contains(CLAVE_PREV)) {
            try { Settings.Global.putInt(app.getContentResolver(), STAYON, p.getInt(CLAVE_PREV, 0)); }
            catch (RuntimeException e) { Bitacora.log("Pantalla activa: no pude devolver «Mantener activo» a su valor anterior."); }
        }
        p.edit().remove(CLAVE_FIN).remove(CLAVE_PREV).apply();
        if (avisar) Bitacora.log("Pantalla activa: apagada; el celular vuelve a apagar la pantalla como antes.");
    }
}
