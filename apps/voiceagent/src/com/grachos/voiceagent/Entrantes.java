// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

/** Reglas de las llamadas ENTRANTES que Aria puede contestar (sin red ni Android: se prueban en la Mac). */
final class Entrantes {
    /** Cuánto dura aproximadamente un timbre; «contestar tras N timbres» espera N × esto desde que empieza a sonar. */
    static final int TIMBRE_MS = 4000;
    static final int TIMBRES_DEFECTO = 3, TIMBRES_MAX = 10;
    static final int MAX_DIA_DEFECTO = 5, MAX_DIA_TOPE = 100;

    private Entrantes() {}

    static String digitos(String s) {
        return s == null ? "" : s.replaceAll("[^0-9]", "");
    }

    /** Dos números son el mismo si coinciden sus últimos 10 dígitos (sin importar +57, 0057, espacios o guiones). */
    static boolean mismoNumero(String a, String b) {
        String x = digitos(a), y = digitos(b);
        if (x.length() < 7 || y.length() < 7) return false;
        int n = Math.min(10, Math.min(x.length(), y.length()));
        return x.substring(x.length() - n).equals(y.substring(y.length() - n));
    }

    /**
     * ¿Contesta Aria a este número? Con la lista (números separados por coma, punto y coma o salto de línea; un número puede llevar espacios): solo a
     * los de la lista. Un número oculto o que no se lee solo se contesta con «cualquiera». Sin lista y sin «cualquiera»: a nadie.
     */
    static boolean permitido(String llamante, String lista, boolean cualquiera) {
        if (cualquiera) return true;
        if (digitos(llamante).length() < 7) return false;
        if (lista == null) return false;
        for (String item : lista.split("[,;\\r\\n]+")) {
            if (!item.isEmpty() && mismoNumero(llamante, item)) return true;
        }
        return false;
    }

    /** Botón de la notificación de WhatsApp que contesta la llamada (español e inglés). */
    static boolean esAccionContestar(CharSequence titulo) {
        return titulo != null && titulo.toString().trim().matches("(?iu)(contestar|responder|atender|aceptar|answer|accept|pick up)");
    }

    /** Botón de la notificación de llamada en curso (o saliendo) de WhatsApp que la termina. No incluye «Rechazar»: eso es de las que suenan. */
    static boolean esAccionColgar(CharSequence titulo) {
        return titulo != null && titulo.toString().trim().matches("(?iu)(colgar|finalizar|finalizar llamada|terminar|terminar llamada|cancelar|cancelar llamada|hang up|end call|end|cancel)");
    }

    /** Título de una notificación de llamada de WhatsApp → lo que se compara con la lista (número o nombre). Quita adornos de WhatsApp. */
    static String llamanteDeTitulo(CharSequence titulo) {
        if (titulo == null) return "";
        return titulo.toString().replaceAll("[\\u200e\\u200f\\u202a-\\u202e]", "").trim();
    }

    static int limitarTimbres(int n) {
        return Math.max(1, Math.min(TIMBRES_MAX, n));
    }

    static int limitarMaxDia(int n) {
        return Math.max(1, Math.min(MAX_DIA_TOPE, n));
    }
}
