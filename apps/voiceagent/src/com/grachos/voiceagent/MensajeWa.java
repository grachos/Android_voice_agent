// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

/**
 * Mensaje ESCRITO de WhatsApp que Aria deja cuando una llamada no se concreta (no le contestaron, o colgaron antes de que
 * ella contestara). Reglas puras, sin Android: se prueban en la Mac. El mensaje siempre dice que viene de una inteligencia
 * artificial (si la plantilla no lo dice, se antepone), nunca pasa de 500 caracteres y se manda a lo más una vez por número
 * cada 12 horas y 20 al día (ver Ajustes).
 */
final class MensajeWa {
    static final int MAX = 500;
    static final int MAX_DIA = 20;
    static final long ENTRE_MENSAJES_MS = 12L * 60 * 60 * 1000;
    // Respuestas a quien llamó PRIMERO a la persona (entrantes): no es contactar a alguien que no escribió, así que casi sin límite;
    // solo un respiro de 1 min por persona (evita un doble envío por un fallo) y un tope enorme por si algo se descontrola.
    static final int MAX_DIA_RESPUESTAS = 200;
    static final long ENTRE_RESPUESTAS_MS = 60_000L;

    /** ¿Toca dejar pasar este mensaje? `respuesta` = la persona llamó primero (entrante); si no, Aria contacta: tope estricto. */
    static boolean pasa(int enviadosHoy, long ultimoMs, long ahoraMs, boolean respuesta) {
        if (enviadosHoy >= (respuesta ? MAX_DIA_RESPUESTAS : MAX_DIA)) return false;
        return ahoraMs - ultimoMs >= (respuesta ? ENTRE_RESPUESTAS_MS : ENTRE_MENSAJES_MS);
    }
    static final String AVISO_IA = "Soy Aria, agente artificial. ";
    static final String DEFECTO_SALIENTE = "Hola {nombre}, soy Aria, agente artificial. Te llamé hace un momento y no pude hablar contigo. "
            + "Cuando puedas, responde este mensaje y te atiendo.";
    static final String DEFECTO_ENTRANTE = "Hola, soy Aria, agente artificial. Vi tu llamada y no alcancé a contestar. "
            + "Cuéntame por aquí en qué te puedo ayudar.";

    static final String DEFECTO_CORTE = "Hola {nombre}, soy Aria, agente artificial. Parece que se cortó la llamada. "
            + "Si quedó algo pendiente, escríbeme por aquí y te ayudo.";

    private MensajeWa() {}

    /** Plantilla con {nombre} → texto final. Sin nombre, se quita «{nombre}» y el espacio que lo precede (queda «Hola, soy…»). */
    static String armar(String plantilla, String nombre, boolean entrante) {
        return armar(plantilla, nombre, entrante ? DEFECTO_ENTRANTE : DEFECTO_SALIENTE);
    }

    /** `defecto`: el texto de fábrica que se usa si la plantilla está vacía. */
    static String armar(String plantilla, String nombre, String defecto) {
        String base = plantilla == null || plantilla.trim().isEmpty() ? defecto : plantilla.trim();
        String n = nombre == null ? "" : nombre.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (n.length() > 40) n = n.substring(0, 40).trim();
        String t = n.isEmpty() ? base.replaceAll(" *\\{nombre\\}", "") : base.replace("{nombre}", n);
        t = t.replaceAll("[ \\t]+", " ").trim();
        String bajo = t.toLowerCase(java.util.Locale.ROOT);
        if (!bajo.contains("artificial")) t = AVISO_IA + t;
        return t.length() > MAX ? t.substring(0, MAX).trim() : t;
    }

    /** Si el título de la notificación ES un número («+57 300 123 4567»), sus dígitos; si es un nombre, «». */
    static String numeroDeTitulo(String titulo) {
        if (titulo == null) return "";
        String t = titulo.trim();
        if (t.isEmpty() || !t.matches("[+0-9\\s\\-().]+")) return "";
        String d = t.replaceAll("[^0-9]", "");
        return d.length() >= 8 && d.length() <= 15 ? d : "";
    }

    /** Nombre para comparar: sin tildes, en minúsculas y con los espacios (también los raros) normalizados. */
    static String normalizarNombre(String n) {
        if (n == null) return "";
        String d = java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return d.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s\\u00a0\\u200b-\\u200f\\u202a-\\u202e]+", " ").trim();
    }

    /** 2 = mismo nombre (sin tildes ni mayúsculas); 1 = uno es parte del otro («Graziany» y «Graziany Gómez»); 0 = distintos. */
    static int coincideNombre(String aviso, String contacto) {
        String a = normalizarNombre(aviso), b = normalizarNombre(contacto);
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 2;
        java.util.Set<String> pa = new java.util.HashSet<>(java.util.Arrays.asList(a.split(" ")));
        java.util.Set<String> pb = new java.util.HashSet<>(java.util.Arrays.asList(b.split(" ")));
        return pa.containsAll(pb) || pb.containsAll(pa) ? 1 : 0;
    }

    /**
     * Busca en la «agenda» de la persona (líneas «nombre = número», «nombre: número» o «nombre, número») el número de ese nombre.
     * Prefiere el nombre igual; si no, uno parecido; solo si resulta UN número. «» si no hay o hay dudas.
     */
    static String buscarEnAgenda(String agenda, String titulo) {
        if (agenda == null || titulo == null) return "";
        java.util.Map<String, String> iguales = new java.util.LinkedHashMap<>(), parecidos = new java.util.LinkedHashMap<>();
        for (String linea : agenda.split("\\r?\\n")) {
            int i = -1;
            for (char c : new char[]{'=', ':', ','}) { int k = linea.indexOf(c); if (k > 0 && (i < 0 || k < i)) i = k; }
            if (i <= 0) continue;
            String num = linea.substring(i + 1).replaceAll("[^0-9]", "");
            if (num.length() < 8 || num.length() > 15) continue;
            int k = coincideNombre(titulo, linea.substring(0, i));
            String clave = num.length() > 10 ? num.substring(num.length() - 10) : num;
            if (k == 2) iguales.put(clave, num);
            else if (k == 1) parecidos.put(clave, num);
        }
        java.util.Map<String, String> u = iguales.isEmpty() ? parecidos : iguales;
        return u.size() == 1 ? u.values().iterator().next() : "";
    }

    /** Número de WhatsApp (con país, solo dígitos) a partir de lo que llegó; «» si no es un número usable. */
    static String destino(String quien, String pais) {
        String d = quien == null ? "" : quien.replaceAll("[^0-9]", "");
        String p = pais == null ? "" : pais.replaceAll("[^0-9]", "");
        if (d.length() == 10 && !p.isEmpty()) d = p + d;
        return d.length() >= 8 && d.length() <= 15 ? d : "";
    }

    /** Enlace SIN número: WhatsApp abre su selector de chats con el texto ya escrito (se elige el chat a mano o, aquí, por nombre). */
    static String urlSinNumero(String mensaje) { return url("", mensaje).replace("https://wa.me//", "https://wa.me/"); }

    /** Para teclear en el buscador de WhatsApp con `input text` (solo ASCII): sin tildes ni símbolos, espacios como %s. */
    static String paraTeclear(String nombre) {
        return normalizarNombre(nombre).replaceAll("[^a-z0-9 ]", "").trim().replace(" ", "%s");
    }

    /** Enlace que abre el chat con el texto ya escrito (WhatsApp lo deja listo para «Enviar»). */
    static String url(String digitos, String mensaje) {
        String codificado;
        try {
            codificado = java.net.URLEncoder.encode(mensaje, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            codificado = ""; // UTF-8 siempre existe
        }
        return "https://wa.me/" + digitos + "?text=" + codificado;
    }
}
