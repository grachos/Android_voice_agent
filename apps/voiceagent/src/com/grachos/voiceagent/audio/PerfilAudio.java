// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
// Modificado para Android Voice Agent (grachos, 2026): perfil de audio configurable (ver docs/CAMBIOS.md).
package com.grachos.voiceagent.audio;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Las rutas de audio del modo raíz (mezcladores de tinymix y números de PCM de tinyplay/tinycap) dependen del celular.
 * Un perfil las describe; el de fábrica es el del Galaxy A72 (Qualcomm). Java puro, sin android.*: se prueba en la Mac.
 *
 * Todo lo que sale de aquí se ejecuta como ROOT con `su -c`, así que la validación es estricta y rechaza el perfil
 * ENTERO ante cualquier carácter fuera de la lista (comillas, `;`, `$`, comillas inversas, saltos de línea…).
 *
 * JSON: {"nombre","tarjeta","pcm_up","pcm_dn","mixer_up","mixer_dn","abrir":["control=valor"],"cerrar":["control=valor"],
 *        "verificado":false,"fuente":"texto"}
 */
public final class PerfilAudio {
    public static final int MAX_EXTRAS = 8;
    private static final Pattern CONTROL = Pattern.compile("[A-Za-z0-9 _.,:+()/-]{1,80}");
    private static final Pattern VALOR = Pattern.compile("[A-Za-z0-9 _.-]{1,32}");
    private static final Pattern TEXTO = Pattern.compile("[\\p{L}\\p{N} _.,:()/-]{0,80}");

    public final String nombre, mixerUp, mixerDn, fuente;
    public final int tarjeta, pcmUp, pcmDn;
    public final List<String> abrir, cerrar;      // cada uno «control=valor»
    public final boolean verificado;

    /** Galaxy A72 (Qualcomm), los valores que usaba el original. */
    public static final PerfilAudio DEFECTO_A72 = new PerfilAudio("Galaxy A72 (Qualcomm)", 0, 1, 23,
            "Incall_Music Audio Mixer MultiMedia2", "MultiMedia9 Mixer VOC_REC_DL",
            Collections.<String>emptyList(), Collections.<String>emptyList(), true, "A72 de fábrica");

    private static volatile PerfilAudio activo = DEFECTO_A72;

    private PerfilAudio(String nombre, int tarjeta, int pcmUp, int pcmDn, String mixerUp, String mixerDn,
                        List<String> abrir, List<String> cerrar, boolean verificado, String fuente) {
        this.nombre = nombre; this.tarjeta = tarjeta; this.pcmUp = pcmUp; this.pcmDn = pcmDn;
        this.mixerUp = mixerUp; this.mixerDn = mixerDn;
        this.abrir = Collections.unmodifiableList(abrir); this.cerrar = Collections.unmodifiableList(cerrar);
        this.verificado = verificado; this.fuente = fuente;
    }

    /** El perfil que usan FuenteRaiz, SumideroRaiz y RaizUtil. LlamadaService lo fija antes de cada llamada. */
    public static PerfilAudio activo() { return activo; }
    public static void activar(PerfilAudio p) { activo = p == null ? DEFECTO_A72 : p; }

    /** Valida y construye; lanza IllegalArgumentException con el motivo si algo no cumple. */
    public static PerfilAudio parse(String json) {
        if (json == null || json.trim().isEmpty() || json.length() > 4096) throw new IllegalArgumentException("vacío o muy largo");
        JSONObject o;
        try { o = new JSONObject(json); } catch (Exception e) { throw new IllegalArgumentException("no es JSON"); }
        String nombre = texto(o, "nombre");
        String fuente = texto(o, "fuente");
        int tarjeta = numero(o, "tarjeta"), pcmUp = numero(o, "pcm_up"), pcmDn = numero(o, "pcm_dn");
        String up = control(o.optString("mixer_up", ""), "mixer_up");
        String dn = control(o.optString("mixer_dn", ""), "mixer_dn");
        List<String> abrir = extras(o.optJSONArray("abrir"), "abrir");
        List<String> cerrar = extras(o.optJSONArray("cerrar"), "cerrar");
        return new PerfilAudio(nombre.isEmpty() ? "sin nombre" : nombre, tarjeta, pcmUp, pcmDn, up, dn, abrir, cerrar,
                o.optBoolean("verificado", false), fuente);
    }

    public String aJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("nombre", nombre); o.put("tarjeta", tarjeta); o.put("pcm_up", pcmUp); o.put("pcm_dn", pcmDn);
            o.put("mixer_up", mixerUp); o.put("mixer_dn", mixerDn);
            JSONArray a = new JSONArray(); for (String s : abrir) a.put(s); o.put("abrir", a);
            JSONArray c = new JSONArray(); for (String s : cerrar) c.put(s); o.put("cerrar", c);
            o.put("verificado", verificado); o.put("fuente", fuente);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    /** Una línea para la bitácora. */
    public String resumen() {
        return nombre + " · hw:" + tarjeta + ",up " + pcmUp + " / dn " + pcmDn + " · mixers «" + mixerUp + "» y «" + mixerDn + "»"
                + (abrir.isEmpty() ? "" : " · +" + abrir.size() + " extras") + (verificado ? " · verificado" : " · SIN verificar")
                + " · " + fuente;
    }

    // ---- comandos de shell (ya validados; solo letras, números y signos inocuos) ----

    /** `tinymix 'control' 'valor'`. */
    public static String cmdMixer(String control, String valor) {
        return "tinymix '" + control + "' '" + valor + "'";
    }

    /** Los extras «control=valor» como cadena `a && b`; vacío si no hay. */
    public static String cmdExtras(List<String> extras) {
        StringBuilder sb = new StringBuilder();
        for (String e : extras) {
            int i = e.lastIndexOf('=');
            if (sb.length() > 0) sb.append(" && ");
            sb.append(cmdMixer(e.substring(0, i), e.substring(i + 1)));
        }
        return sb.toString();
    }

    // ---- validación ----

    private static String texto(JSONObject o, String k) {
        String v = o.optString(k, "");
        if (!TEXTO.matcher(v).matches()) throw new IllegalArgumentException(k + " tiene caracteres no permitidos");
        return v;
    }

    private static int numero(JSONObject o, String k) {
        int n = o.optInt(k, -1);
        if (n < 0 || n > 99) throw new IllegalArgumentException(k + " debe estar entre 0 y 99");
        return n;
    }

    private static String control(String v, String k) {
        if (!CONTROL.matcher(v).matches()) throw new IllegalArgumentException(k + " vacío o con caracteres no permitidos");
        return v;
    }

    private static List<String> extras(JSONArray a, String k) {
        List<String> r = new ArrayList<String>();
        if (a == null) return r;
        if (a.length() > MAX_EXTRAS) throw new IllegalArgumentException(k + " tiene más de " + MAX_EXTRAS + " entradas");
        for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i);
            int j = s.lastIndexOf('=');
            if (j <= 0 || !CONTROL.matcher(s.substring(0, j)).matches() || !VALOR.matcher(s.substring(j + 1)).matches())
                throw new IllegalArgumentException(k + "[" + i + "] no es «control=valor» válido");
            r.add(s);
        }
        return r;
    }
}
