// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lee el volcado de pantalla de `uiautomator dump` (lo corre el ADB local de la app, no el servicio de accesibilidad) y
 * encuentra los botones de WhatsApp para marcar y colgar una llamada de voz. Java puro: se prueba con volcados reales.
 * Los textos están en español e inglés; si WhatsApp cambia sus etiquetas, se ajustan aquí.
 */
public final class UiWhatsapp {
    private UiWhatsapp() {}

    public static final class Nodo {
        public final String texto, desc;
        public final int izq, arr, der, aba;
        Nodo(String texto, String desc, int izq, int arr, int der, int aba) {
            this.texto = texto; this.desc = desc; this.izq = izq; this.arr = arr; this.der = der; this.aba = aba;
        }
        public int cx() { return (izq + der) / 2; }
        public int cy() { return (arr + aba) / 2; }
        public String etiqueta() { return !desc.isEmpty() ? desc : texto; }
    }

    /** Botón de la barra del chat (teléfono): abre el menú Llamada / Videollamada / Enviar enlace. */
    public static final Pattern BOTON_LLAMAR = Pattern.compile("(?i)^(llamar|call)$");
    /** Opción de llamada de voz del menú (no la videollamada ni el enlace). */
    public static final Pattern OPCION_VOZ = Pattern.compile("(?i)^(llamada|llamada de voz|llamada de audio|llamada de whatsapp|voice call|audio call|whatsapp call|call)$");
    /** Cronómetro de la llamada en curso: solo aparece cuando contestaron. */
    public static final Pattern CRONOMETRO = Pattern.compile("^\\d{1,2}:\\d{2}(:\\d{2})?$");
    /** Botón de enviar del chat (con el texto ya escrito por el enlace wa.me). */
    public static final Pattern ENVIAR = Pattern.compile("(?i)^(enviar|send)$");
    /** Lupa de búsqueda del selector de chats. */
    public static final Pattern BUSCAR = Pattern.compile("(?i)^(buscar|search)(\\.\\.\\.|…)?$");
    public static final Pattern COLGAR = Pattern.compile("(?i)^(finalizar llamada|terminar llamada|colgar|cancelar|cancelar llamada|end call|hang up|cancel)$");

    private static final Pattern NODO = Pattern.compile("<node\\s([^>]*?)/?>");
    private static final Pattern ATRIBUTO = Pattern.compile("([\\w-]+)=\"([^\"]*)\"");
    private static final Pattern CAJA = Pattern.compile("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]");

    public static List<Nodo> parsear(String xml) {
        List<Nodo> lista = new ArrayList<>();
        if (xml == null) return lista;
        Matcher m = NODO.matcher(xml);
        while (m.find()) {
            String texto = "", desc = "", cajaTxt = "";
            Matcher a = ATRIBUTO.matcher(m.group(1));
            while (a.find()) {
                switch (a.group(1)) {
                    case "text": texto = deshacer(a.group(2)); break;
                    case "content-desc": desc = deshacer(a.group(2)); break;
                    case "bounds": cajaTxt = a.group(2); break;
                    default: break;
                }
            }
            Matcher c = CAJA.matcher(cajaTxt);
            if (!c.matches() || (texto.isEmpty() && desc.isEmpty())) continue;
            lista.add(new Nodo(texto.trim(), desc.trim(), Integer.parseInt(c.group(1)), Integer.parseInt(c.group(2)),
                    Integer.parseInt(c.group(3)), Integer.parseInt(c.group(4))));
        }
        return lista;
    }

    private static String deshacer(String s) {
        return s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }

    public static final Pattern ENLACE_LLAMADA = Pattern.compile("(?i)^(enviar enlace de llamada|send call link)$");
    public static final Pattern VIDEOLLAMADA = Pattern.compile("(?i)^(videollamada|video call)$");

    /**
     * Algunos chats traen en la barra DOS botones sueltos («Videollamada» y «Llamada») en vez de uno «Llamar» con menú.
     * Devuelve el de voz (que se toca directo) si ambos están en la barra de arriba; null si no es ese caso.
     */
    public static Nodo llamadaDirecta(List<Nodo> nodos) {
        Nodo video = buscar(nodos, VIDEOLLAMADA, 0, 400);
        if (video == null) return null;
        if (buscar(nodos, ENLACE_LLAMADA) != null) return null; // es el menú ya abierto, no la barra
        return buscar(nodos, OPCION_VOZ, 0, 400);
    }

    /**
     * La fila del selector de chats cuyo nombre es EXACTAMENTE el buscado (sin tildes ni mayúsculas); la de más arriba si sale en
     * dos secciones (recientes y contactos). null si no hay ninguna: nunca se toca uno «parecido».
     */
    public static Nodo buscarNombre(List<Nodo> nodos, String nombre) {
        Nodo mejor = null;
        for (Nodo n : nodos) {
            if (n.arr < 250) continue; // la barra de arriba (título «Enviar a…», buscador)
            if (MensajeWa.coincideNombre(nombre, n.etiqueta()) != 2) continue;
            if (mejor == null || n.arr < mejor.arr) mejor = n;
        }
        return mejor;
    }

    private static Map<String, String> atributos(String attrs) {
        Map<String, String> r = new LinkedHashMap<>();
        Matcher a = ATRIBUTO.matcher(attrs);
        while (a.find()) r.put(a.group(1), deshacer(a.group(2)));
        return r;
    }

    private static Nodo nodoDeCaja(String bounds) {
        Matcher c = CAJA.matcher(bounds == null ? "" : bounds);
        return c.matches() ? new Nodo("", "", Integer.parseInt(c.group(1)), Integer.parseInt(c.group(2)), Integer.parseInt(c.group(3)), Integer.parseInt(c.group(4))) : null;
    }

    /**
     * Nodo cuyo identificador interno termina en «:id/<idCorto>», aunque no tenga texto ni descripción (el botón de enviar de WhatsApp
     * es una flecha sin etiqueta). null si no hay.
     */
    public static Nodo buscarPorId(String xml, String idCorto) {
        if (xml == null) return null;
        Matcher m = NODO.matcher(xml);
        while (m.find()) {
            Map<String, String> a = atributos(m.group(1));
            String id = a.get("resource-id");
            if (id != null && id.endsWith(":id/" + idCorto)) {
                Nodo n = nodoDeCaja(a.get("bounds"));
                if (n != null) return n;
            }
        }
        return null;
    }

    /** ¿Es la pantalla de bloqueo? Hay ventanas del sistema (reloj, teclado del PIN) y ninguna de WhatsApp. */
    public static boolean pantallaBloqueada(String xml, String paquete) {
        if (xml == null || xml.isEmpty() || paquete == null) return false;
        return xml.contains("package=\"com.android.systemui\"") && !xml.contains("package=\"" + paquete + "\"");
    }

    /** ¿Hay un cuadro de escritura (EditText) que empiece con ese texto? Es el mensaje aún sin enviar; ya enviado es una burbuja (TextView). */
    public static boolean hayBorrador(String xml, String inicio) {
        if (xml == null || inicio == null || inicio.isEmpty()) return false;
        Matcher m = NODO.matcher(xml);
        while (m.find()) {
            Map<String, String> a = atributos(m.group(1));
            String clase = a.getOrDefault("class", "");
            if (clase.endsWith("EditText") && a.getOrDefault("text", "").trim().startsWith(inicio)) return true;
        }
        return false;
    }

    /** Diagnóstico: los elementos tocables del cuarto inferior de la pantalla (id corto, descripción, clase), sin textos de chats. */
    public static String tocablesAbajo(String xml) {
        if (xml == null) return "(sin volcado)";
        List<String[]> filas = new ArrayList<>();
        int alto = 0;
        Matcher m = NODO.matcher(xml);
        while (m.find()) {
            Map<String, String> a = atributos(m.group(1));
            Nodo n = nodoDeCaja(a.get("bounds"));
            if (n == null) continue;
            alto = Math.max(alto, n.aba);
            if ("true".equals(a.get("clickable"))) {
                String id = a.getOrDefault("resource-id", "");
                filas.add(new String[]{String.valueOf(n.arr), id.contains("/") ? id.substring(id.indexOf('/') + 1) : id, a.getOrDefault("content-desc", ""), a.getOrDefault("class", "")});
            }
        }
        StringBuilder b = new StringBuilder();
        for (String[] f : filas) {
            if (Integer.parseInt(f[0]) < alto * 0.75) continue;
            if (b.length() > 500) break;
            b.append('«').append(f[1]).append('|').append(f[2].length() > 25 ? f[2].substring(0, 25) : f[2]).append('|').append(f[3].substring(f[3].lastIndexOf('.') + 1)).append("» ");
        }
        return b.length() == 0 ? "(nada tocable abajo)" : b.toString().trim();
    }

    /** Primer nodo cuya descripción o texto coincide por completo con el patrón y que está dentro de [yMin, yMax] (alto de pantalla). */
    public static Nodo buscar(List<Nodo> nodos, Pattern p, int yMin, int yMax) {
        for (Nodo n : nodos) {
            if (n.cy() < yMin || n.cy() > yMax) continue;
            if ((!n.desc.isEmpty() && p.matcher(n.desc).matches()) || (!n.texto.isEmpty() && p.matcher(n.texto).matches())) return n;
        }
        return null;
    }

    public static Nodo buscar(List<Nodo> nodos, Pattern p) { return buscar(nodos, p, 0, Integer.MAX_VALUE); }

    /** Las etiquetas visibles (para la bitácora cuando no se encuentra lo que se buscaba). */
    public static String resumen(List<Nodo> nodos) {
        StringBuilder b = new StringBuilder();
        for (Nodo n : nodos) {
            String e = n.etiqueta();
            if (e.length() > 40) e = e.substring(0, 40) + "…";
            if (b.length() > 0) b.append(" | ");
            b.append(e);
            if (b.length() > 400) break;
        }
        return b.toString();
    }

    private static final Pattern LLAMADA_TELECOM = Pattern.compile("state=(\\w+),\\s*tpac=ComponentInfo\\{com\\.whatsapp");

    /** Estado de la llamada del WhatsApp normal (com.whatsapp). */
    public static String estadoTelecom(String salida) {
        return estadoTelecom(salida, "com.whatsapp");
    }

    static boolean terminal(String e) { return "DISCONNECTED".equals(e) || "DISCONNECTING".equals(e) || "ABORTED".equals(e); }

    /** Todas las llamadas del paquete en `dumpsys telecom` (id → estado), también las terminadas. */
    public static Map<String, String> llamadas(String salida, String paquete) {
        Map<String, String> r = new LinkedHashMap<>();
        if (salida == null || paquete == null) return r;
        Matcher m = Pattern.compile("id=([^,\\s]+),\\s*state=(\\w+),\\s*tpac=ComponentInfo\\{" + Pattern.quote(paquete) + "/").matcher(salida);
        while (m.find()) r.put(m.group(1), m.group(2));
        return r;
    }

    /**
     * Ids de llamadas que NO hay que confundir con la de ahora: WhatsApp Business deja «llamadas fantasma» (se quedan en CONNECTING
     * para siempre) y con ellas Telecom nunca dice que la llamada terminó. En una entrante, la que suena (RINGING) es la de ahora.
     */
    public static Set<String> idsPrevios(String salida, String paquete, boolean dejarLasQueSuenan) {
        Set<String> r = new LinkedHashSet<>();
        for (Map.Entry<String, String> e : llamadas(salida, paquete).entrySet())
            if (!(dejarLasQueSuenan && "RINGING".equals(e.getValue()))) r.add(e.getKey());
        return r;
    }

    /**
     * La llamada que sigo: si ya tengo su id, solo esa (terminada o desaparecida = null); si no, la viva más nueva que no esté en
     * `previos` (ACTIVE primero). Devuelve {id, estado}, o null si no hay ninguna. Si la salida no trae ids (otro formato), cae al
     * método viejo con id vacío.
     */
    public static String[] seguir(String salida, String paquete, Set<String> previos, String idActual) {
        Map<String, String> todas = llamadas(salida, paquete);
        if (todas.isEmpty()) {
            String e = estadoTelecom(salida, paquete);
            return e == null || (idActual != null && !idActual.isEmpty()) ? null : new String[]{"", e};
        }
        if (idActual != null && !idActual.isEmpty()) {
            String e = todas.get(idActual);
            return e == null || terminal(e) ? null : new String[]{idActual, e};
        }
        String[] mejor = null;
        for (Map.Entry<String, String> e : todas.entrySet()) {
            if (terminal(e.getValue()) || (previos != null && previos.contains(e.getKey()))) continue;
            if (mejor == null || "ACTIVE".equals(e.getValue())) mejor = new String[]{e.getKey(), e.getValue()};
        }
        return mejor;
    }

    /**
     * Estado (DIALING, ACTIVE…) de la llamada del WhatsApp indicado en la salida de `dumpsys telecom`; null si no hay ninguna viva.
     * Distingue «com.whatsapp» de «com.whatsapp.w4b» (Business): el componente va seguido de «/».
     */
    public static String estadoTelecom(String salida, String paquete) {
        String mejor = null;
        if (salida == null || paquete == null) return null;
        Matcher m = Pattern.compile("state=(\\w+),\\s*tpac=ComponentInfo\\{" + Pattern.quote(paquete) + "/").matcher(salida);
        while (m.find()) {
            String e = m.group(1);
            if (e.equals("DISCONNECTED") || e.equals("DISCONNECTING") || e.equals("ABORTED")) continue;
            if (mejor == null || e.equals("ACTIVE")) mejor = e;
        }
        return mejor;
    }
}
