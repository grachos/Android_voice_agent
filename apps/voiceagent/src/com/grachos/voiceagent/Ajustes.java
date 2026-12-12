// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import android.content.Context;
import android.content.SharedPreferences;

import com.grachos.voiceagent.audio.PerfilAudio;

/**
 * Ajustes que sobreviven entre llamadas (el servicio muere al colgar): la URL del Worker de tokens, el
 * techo por llamada, el tope de timbre y el modo del preámbulo de Aria. Solo `--es cmd config` los
 * guarda; en los demás comandos valen para esa vez.
 * El número NO se guarda a propósito: cada orden dice a quién se marca (pruebas solo a números de David).
 */
final class Ajustes {
    private static final String CLAVE_WORKER = "worker_url";
    private static final String CLAVE_MAXMIN = "max_min";
    private static final String CLAVE_MAXTIMBRE = "max_timbre_s";
    private static final String CLAVE_MODO = "modo";
    private static final String CLAVE_PERFIL_AUDIO = "perfil_audio";
    static final int MAXMIN_DEFECTO = 3, MAXMIN_TOPE = 5;
    // Tope de timbre (ruta InCallService): de 5 a 60 s, contado desde DIALING. En la llamada 1, ALERTING llegó 4.7 s
    // después de marcar: con 20 s desde DIALING suenan unos 15 s (lo que `llamar.sh --timbre 15` quería). El buzón de
    // la red suele contestar a los ~20 s de timbre.
    static final int MAXTIMBRE_DEFECTO = 20, MAXTIMBRE_MINIMO = 5, MAXTIMBRE_TOPE = 60;
    // Modo del preámbulo de Aria que acuña el Worker (`?modo=`, decisión de David 21:58): servicios = David y sus
    // servicios (el amarrado de la prueba 0b), persona = la persona pública del sitio, flexible = contesta lo razonable.
    static final String MODO_DEFECTO = "servicios";
    static final String[] MODOS = {"servicios", "persona", "flexible"};

    private Ajustes() {}

    static String worker(Context ctx) {
        return prefs(ctx).getString(CLAVE_WORKER, "");
    }

    static boolean guardarWorker(Context ctx, String url) {
        return prefs(ctx).edit().putString(CLAVE_WORKER, url).commit();
    }

    static int maxMin(Context ctx) {
        return limitar(prefs(ctx).getInt(CLAVE_MAXMIN, MAXMIN_DEFECTO));
    }

    static boolean guardarMaxMin(Context ctx, int minutos) {
        return prefs(ctx).edit().putInt(CLAVE_MAXMIN, limitar(minutos)).commit();
    }

    static int limitar(int minutos) {
        return Math.max(1, Math.min(MAXMIN_TOPE, minutos));
    }

    static int maxTimbre(Context ctx) {
        return limitarTimbre(prefs(ctx).getInt(CLAVE_MAXTIMBRE, MAXTIMBRE_DEFECTO));
    }

    static boolean guardarMaxTimbre(Context ctx, int segundos) {
        return prefs(ctx).edit().putInt(CLAVE_MAXTIMBRE, limitarTimbre(segundos)).commit();
    }

    static int limitarTimbre(int segundos) {
        return Math.max(MAXTIMBRE_MINIMO, Math.min(MAXTIMBRE_TOPE, segundos));
    }

    static String modo(Context ctx) {
        return modoOPorDefecto(prefs(ctx).getString(CLAVE_MODO, MODO_DEFECTO));
    }

    static boolean guardarModo(Context ctx, String modo) {
        String m = normalizarModo(modo);
        return m != null && prefs(ctx).edit().putString(CLAVE_MODO, m).commit();
    }

    /** «Flexible » → «flexible»; null si no es uno de los tres. */
    static String normalizarModo(String modo) {
        if (modo == null) return null;
        String m = modo.trim().toLowerCase(java.util.Locale.ROOT);
        for (String valido : MODOS) if (valido.equals(m)) return m;
        return null;
    }

    static String modoOPorDefecto(String modo) {
        String m = normalizarModo(modo);
        return m != null ? m : MODO_DEFECTO;
    }

    /** El Worker de producción: https:// con host. */
    static boolean esWorkerValido(String url) {
        try {
            java.net.URI u = java.net.URI.create(url);
            return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && !u.getHost().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /** Perfil de audio del modo raíz guardado; el del A72 si no hay uno o no pasa la validación. */
    static PerfilAudio perfilAudio(Context ctx) {
        String json = prefs(ctx).getString(CLAVE_PERFIL_AUDIO, "");
        if (json.isEmpty()) return PerfilAudio.DEFECTO_A72;
        try { return PerfilAudio.parse(json); } catch (IllegalArgumentException e) { return PerfilAudio.DEFECTO_A72; }
    }

    /** Valida y guarda el perfil (JSON). Lanza IllegalArgumentException con el motivo si no es válido. */
    static boolean guardarPerfilAudio(Context ctx, String json) {
        PerfilAudio p = PerfilAudio.parse(json);
        return prefs(ctx).edit().putString(CLAVE_PERFIL_AUDIO, p.aJson()).commit();
    }

    /** Vuelve al perfil de fábrica (A72). */
    static boolean borrarPerfilAudio(Context ctx) {
        return prefs(ctx).edit().remove(CLAVE_PERFIL_AUDIO).commit();
    }

    // ---- Llamadas entrantes que contesta Aria (apagado por defecto) ----
    static boolean entrantesActivo(Context ctx) {
        return prefs(ctx).getBoolean("ent_activo", false);
    }

    static String entrantesLista(Context ctx) {
        return prefs(ctx).getString("ent_lista", "");
    }

    static boolean entrantesCualquiera(Context ctx) {
        return prefs(ctx).getBoolean("ent_cualquiera", false);
    }

    static int entrantesTimbres(Context ctx) {
        return Entrantes.limitarTimbres(prefs(ctx).getInt("ent_timbres", Entrantes.TIMBRES_DEFECTO));
    }

    static int entrantesMaxDia(Context ctx) {
        return Entrantes.limitarMaxDia(prefs(ctx).getInt("ent_maxdia", Entrantes.MAX_DIA_DEFECTO));
    }

    static boolean guardarEntrantes(Context ctx, boolean activo, String lista, boolean cualquiera, int timbres, int maxDia) {
        return prefs(ctx).edit().putBoolean("ent_activo", activo).putString("ent_lista", lista == null ? "" : lista.trim())
                .putBoolean("ent_cualquiera", cualquiera).putInt("ent_timbres", Entrantes.limitarTimbres(timbres))
                .putInt("ent_maxdia", Entrantes.limitarMaxDia(maxDia)).commit();
    }

    /** También contestar llamadas de WhatsApp (experimental; necesita acceso a notificaciones). */
    static boolean entrantesWhatsapp(Context ctx) {
        return prefs(ctx).getBoolean("ent_wa", false);
    }

    static boolean guardarEntrantesWhatsapp(Context ctx, boolean activo) {
        return prefs(ctx).edit().putBoolean("ent_wa", activo).commit();
    }

    static final String WA_NORMAL = "com.whatsapp", WA_BUSINESS = "com.whatsapp.w4b";

    /** Qué WhatsApp usa Aria (el celular puede tener los dos): para entrantes, salientes y campañas. */
    static String whatsappPaquete(Context ctx) {
        return WA_BUSINESS.equals(prefs(ctx).getString("wa_paquete", WA_NORMAL)) ? WA_BUSINESS : WA_NORMAL;
    }

    static boolean guardarWhatsappPaquete(Context ctx, String paquete) {
        return prefs(ctx).edit().putString("wa_paquete", WA_BUSINESS.equals(paquete) ? WA_BUSINESS : WA_NORMAL).commit();
    }

    // ---- Mensaje escrito de WhatsApp cuando una llamada no se concreta (apagado por defecto) ----
    static boolean mensajeWaSaliente(Context ctx) { return prefs(ctx).getBoolean("msgwa_sal", false); }
    static boolean mensajeWaEntrante(Context ctx) { return prefs(ctx).getBoolean("msgwa_ent", false); }
    static String mensajeWaTextoSaliente(Context ctx) { return prefs(ctx).getString("msgwa_txt_sal", ""); }
    static String mensajeWaTextoEntrante(Context ctx) { return prefs(ctx).getString("msgwa_txt_ent", ""); }

    static boolean guardarMensajesWa(Context ctx, boolean sal, boolean ent, String txtSal, String txtEnt) {
        return prefs(ctx).edit().putBoolean("msgwa_sal", sal).putBoolean("msgwa_ent", ent)
                .putString("msgwa_txt_sal", txtSal == null ? "" : txtSal.trim()).putString("msgwa_txt_ent", txtEnt == null ? "" : txtEnt.trim()).commit();
    }

    /** Si el celular está bloqueado cuando Aria quiere escribir, dejar el mensaje en espera hasta que se desbloquee (por defecto sí). */
    static boolean mensajeWaEsperarDesbloqueo(Context ctx) { return prefs(ctx).getBoolean("msgwa_esperar", true); }
    static boolean guardarMensajeWaEsperar(Context ctx, boolean v) { return prefs(ctx).edit().putBoolean("msgwa_esperar", v).commit(); }

    /** «Quién es quién»: líneas «nombre = número» con los nombres tal como los muestra WhatsApp en la llamada. */
    static String agendaWa(Context ctx) { return prefs(ctx).getString("msgwa_agenda", ""); }
    static boolean guardarAgendaWa(Context ctx, String texto) { return prefs(ctx).edit().putString("msgwa_agenda", texto == null ? "" : texto.trim()).commit(); }

    /** Mensaje si cuelgan en medio de la llamada (cualquier dirección). */
    static boolean mensajeWaCorte(Context ctx) { return prefs(ctx).getBoolean("msgwa_cor", false); }
    static String mensajeWaTextoCorte(Context ctx) { return prefs(ctx).getString("msgwa_txt_cor", ""); }

    static boolean guardarMensajeWaCorte(Context ctx, boolean activo, String texto) {
        return prefs(ctx).edit().putBoolean("msgwa_cor", activo).putString("msgwa_txt_cor", texto == null ? "" : texto.trim()).commit();
    }

    /** Contestar entrantes de WhatsApp Y de WhatsApp Business (si no, solo del que se eligió). */
    static boolean entrantesAmbosWa(Context ctx) { return prefs(ctx).getBoolean("ent_wa_ambos", false); }

    static boolean guardarEntrantesAmbosWa(Context ctx, boolean ambos) { return prefs(ctx).edit().putBoolean("ent_wa_ambos", ambos).commit(); }

    /** ¿Se puede escribir a este número ahora? Si Aria contacta: 20 al día y uno por número cada 12 h. Si responde a una entrante: casi sin límite. */
    static boolean mensajeWaPermitido(Context ctx, String digitos, long ahoraMs) { return mensajeWaPermitido(ctx, digitos, ahoraMs, false); }

    /** `respuesta`: la persona llamó primero (entrante). Cuentas y topes aparte de los mensajes que Aria inicia. */
    static boolean mensajeWaPermitido(Context ctx, String digitos, long ahoraMs, boolean respuesta) {
        SharedPreferences p = prefs(ctx);
        String sfx = respuesta ? "r" : "";
        int hoyN = hoy().equals(p.getString("msgwa_" + sfx + "dia", "")) ? p.getInt("msgwa_" + sfx + "n", 0) : 0;
        long ultimo;
        try { ultimo = Long.parseLong(p.getString("msgwa_" + sfx + "ult_" + digitos, "0")); } catch (NumberFormatException e) { ultimo = 0; }
        return MensajeWa.pasa(hoyN, ultimo, ahoraMs, respuesta);
    }

    static void anotarMensajeWa(Context ctx, String digitos, long ahoraMs) { anotarMensajeWa(ctx, digitos, ahoraMs, false); }

    static void anotarMensajeWa(Context ctx, String digitos, long ahoraMs, boolean respuesta) {
        SharedPreferences p = prefs(ctx);
        String sfx = respuesta ? "r" : "";
        int hoyN = hoy().equals(p.getString("msgwa_" + sfx + "dia", "")) ? p.getInt("msgwa_" + sfx + "n", 0) : 0;
        p.edit().putString("msgwa_" + sfx + "dia", hoy()).putInt("msgwa_" + sfx + "n", hoyN + 1)
                .putString("msgwa_" + sfx + "ult_" + digitos, String.valueOf(ahoraMs)).commit();
    }

    private static String hoy() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
    }

    /** Entrantes que Aria ya contestó hoy (día del celular). */
    static int entrantesHoy(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return hoy().equals(p.getString("ent_dia", "")) ? p.getInt("ent_n", 0) : 0;
    }

    static void sumarEntranteHoy(Context ctx) {
        int n = entrantesHoy(ctx) + 1;
        prefs(ctx).edit().putString("ent_dia", hoy()).putInt("ent_n", n).commit();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(Tokens.PREFS, Context.MODE_PRIVATE);
    }
}
