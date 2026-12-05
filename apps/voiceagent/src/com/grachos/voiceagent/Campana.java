// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Campaña de llamadas: lee un Excel (.xlsx) o CSV con teléfonos y datos por fila, y arma una cola de llamadas con el
 * prompt (la «tarea») de cada una, donde {{columna}} se sustituye por el dato de esa fila. Java puro: se prueba en la
 * computadora. Solo lee; no marca nada. Marcar es cosa del servicio, y solo a números que aceptaron recibir la llamada.
 */
public final class Campana {
    private Campana() {}

    public static final int MAX_FILAS = 200;
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    public static final int TAREA_MAX = 1500; // el mismo tope que el Worker

    public static final class Tabla {
        public final List<String> columnas = new ArrayList<>();
        public final List<List<String>> filas = new ArrayList<>();
        public int ignoradasPorTope; // filas de más allá de MAX_FILAS
    }

    public static final class Item {
        public final String numero, tarea, etiqueta;
        public Item(String numero, String tarea, String etiqueta) { this.numero = numero; this.tarea = tarea; this.etiqueta = etiqueta; }
    }

    public static final class Cola {
        public final List<Item> items = new ArrayList<>();
        public int invalidos, repetidos;
        public final Set<String> placeholdersSinColumna = new LinkedHashSet<>();
    }

    // ---------------------------------------------------------------- lectura
    /** Lee un .xlsx o un .csv (se distingue por los primeros bytes: un .xlsx es un zip). */
    public static Tabla leer(byte[] datos) throws IOException {
        if (datos == null || datos.length == 0) throw new IOException("El archivo está vacío.");
        if (datos.length > MAX_BYTES) throw new IOException("El archivo es muy grande (máximo 8 MB).");
        boolean zip = datos.length > 3 && datos[0] == 'P' && datos[1] == 'K';
        List<List<String>> filas = zip ? leerXlsx(datos) : leerCsv(new String(quitarBom(datos), StandardCharsets.UTF_8));
        return aTabla(filas);
    }

    private static byte[] quitarBom(byte[] d) {
        if (d.length >= 3 && (d[0] & 0xff) == 0xEF && (d[1] & 0xff) == 0xBB && (d[2] & 0xff) == 0xBF) {
            byte[] r = new byte[d.length - 3];
            System.arraycopy(d, 3, r, 0, r.length);
            return r;
        }
        return d;
    }

    private static Tabla aTabla(List<List<String>> filas) throws IOException {
        List<List<String>> utiles = new ArrayList<>();
        for (List<String> f : filas) {
            boolean vacia = true;
            for (String c : f) if (!c.trim().isEmpty()) { vacia = false; break; }
            if (!vacia) utiles.add(f);
        }
        if (utiles.size() < 2) throw new IOException("Hace falta una fila de títulos y al menos una fila de datos.");
        Tabla t = new Tabla();
        int ancho = 0;
        for (List<String> f : utiles) ancho = Math.max(ancho, f.size());
        List<String> cab = utiles.get(0);
        for (int i = 0; i < ancho; i++) t.columnas.add(i < cab.size() && !cab.get(i).trim().isEmpty() ? cab.get(i).trim() : "columna" + (i + 1));
        for (int r = 1; r < utiles.size(); r++) {
            if (t.filas.size() >= MAX_FILAS) { t.ignoradasPorTope++; continue; }
            List<String> f = new ArrayList<>(utiles.get(r));
            while (f.size() < ancho) f.add("");
            t.filas.add(f);
        }
        return t;
    }

    // ---- CSV (comas, punto y coma o tabulador; comillas dobles)
    static List<List<String>> leerCsv(String texto) {
        char sep = ',';
        String primera = texto.indexOf('\n') >= 0 ? texto.substring(0, texto.indexOf('\n')) : texto;
        int comas = cuenta(primera, ','), puntos = cuenta(primera, ';'), tabs = cuenta(primera, '\t');
        if (puntos > comas && puntos >= tabs) sep = ';'; else if (tabs > comas && tabs > puntos) sep = '\t';
        List<List<String>> filas = new ArrayList<>();
        List<String> fila = new ArrayList<>();
        StringBuilder c = new StringBuilder();
        boolean comillas = false;
        for (int i = 0; i < texto.length(); i++) {
            char ch = texto.charAt(i);
            if (comillas) {
                if (ch == '"') {
                    if (i + 1 < texto.length() && texto.charAt(i + 1) == '"') { c.append('"'); i++; } else comillas = false;
                } else c.append(ch);
            } else if (ch == '"') comillas = true;
            else if (ch == sep) { fila.add(c.toString()); c.setLength(0); }
            else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < texto.length() && texto.charAt(i + 1) == '\n') i++;
                fila.add(c.toString()); c.setLength(0);
                filas.add(fila); fila = new ArrayList<>();
            } else c.append(ch);
        }
        if (c.length() > 0 || !fila.isEmpty()) { fila.add(c.toString()); filas.add(fila); }
        return filas;
    }

    private static int cuenta(String s, char ch) { int n = 0; for (int i = 0; i < s.length(); i++) if (s.charAt(i) == ch) n++; return n; }

    // ---- XLSX (zip de XML): primera hoja, textos compartidos y en línea, números
    static List<List<String>> leerXlsx(byte[] datos) throws IOException {
        Map<String, byte[]> partes = new TreeMap<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(datos))) {
            ZipEntry e;
            long total = 0;
            while ((e = z.getNextEntry()) != null) {
                String n = e.getName();
                if (!n.equals("xl/sharedStrings.xml") && !(n.startsWith("xl/worksheets/") && n.endsWith(".xml"))) continue;
                byte[] b = leerTope(z, 16 * 1024 * 1024 - total);
                total += b.length;
                partes.put(n, b);
            }
        }
        String hoja = null;
        for (String n : partes.keySet()) if (n.startsWith("xl/worksheets/")) { hoja = n; break; }
        if (partes.containsKey("xl/worksheets/sheet1.xml")) hoja = "xl/worksheets/sheet1.xml";
        if (hoja == null) throw new IOException("No encuentro ninguna hoja en el Excel.");
        try {
            List<String> compartidas = new ArrayList<>();
            if (partes.containsKey("xl/sharedStrings.xml")) {
                NodeList sis = documento(partes.get("xl/sharedStrings.xml")).getElementsByTagName("si");
                for (int i = 0; i < sis.getLength(); i++) compartidas.add(textoDeT((Element) sis.item(i)));
            }
            NodeList filasXml = documento(partes.get(hoja)).getElementsByTagName("row");
            List<List<String>> filas = new ArrayList<>();
            for (int r = 0; r < filasXml.getLength() && filas.size() < MAX_FILAS + 50; r++) {
                List<String> fila = new ArrayList<>();
                NodeList celdas = ((Element) filasXml.item(r)).getElementsByTagName("c");
                for (int k = 0; k < celdas.getLength(); k++) {
                    Element c = (Element) celdas.item(k);
                    int col = columnaDe(c.getAttribute("r"), fila.size());
                    while (fila.size() < col && fila.size() < 200) fila.add("");
                    fila.add(valorDeCelda(c, compartidas));
                }
                filas.add(fila);
            }
            return filas;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("No pude leer el Excel (" + e.getMessage() + "). Prueba guardarlo como CSV.");
        }
    }

    private static byte[] leerTope(InputStream in, long tope) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        long n = 0;
        for (int l; (l = in.read(b)) > 0; ) {
            n += l;
            if (n > tope) throw new IOException("El Excel es demasiado grande por dentro.");
            o.write(b, 0, l);
        }
        return o.toByteArray();
    }

    private static Document documento(byte[] xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception ignorado) { /* Android no lo soporta */ }
        f.setExpandEntityReferences(false);
        DocumentBuilder b = f.newDocumentBuilder();
        return b.parse(new ByteArrayInputStream(xml));
    }

    private static String textoDeT(Element e) {
        StringBuilder sb = new StringBuilder();
        NodeList ts = e.getElementsByTagName("t");
        for (int i = 0; i < ts.getLength(); i++) sb.append(ts.item(i).getTextContent());
        return sb.toString();
    }

    private static String valorDeCelda(Element c, List<String> compartidas) {
        String t = c.getAttribute("t");
        if ("inlineStr".equals(t)) return textoDeT(c);
        NodeList vs = c.getElementsByTagName("v");
        String v = vs.getLength() > 0 ? vs.item(0).getTextContent().trim() : "";
        if ("s".equals(t)) {
            try { int i = Integer.parseInt(v); return i >= 0 && i < compartidas.size() ? compartidas.get(i) : ""; } catch (NumberFormatException e) { return ""; }
        }
        if ("b".equals(t)) return "1".equals(v) ? "sí" : "no";
        if ("str".equals(t) || "e".equals(t)) return v;
        // número: un teléfono guardado como número puede venir como 5.73117257953E11
        try {
            BigDecimal d = new BigDecimal(v);
            return d.stripTrailingZeros().scale() <= 0 ? d.toBigInteger().toString() : d.toPlainString();
        } catch (NumberFormatException e) { return v; }
    }

    /** «B7» → 1 (columna base 0). Sin referencia, la siguiente columna. */
    private static int columnaDe(String ref, int siguiente) {
        if (ref == null || ref.isEmpty()) return siguiente;
        int n = 0, i = 0;
        for (; i < ref.length() && Character.isLetter(ref.charAt(i)); i++) n = n * 26 + (Character.toUpperCase(ref.charAt(i)) - 'A' + 1);
        return i == 0 ? siguiente : n - 1;
    }

    // ---------------------------------------------------------------- teléfonos y plantillas
    private static final Pattern TITULO_TEL = Pattern.compile("(?i)(tel|cel|phone|n[uú]mero|numero|whatsapp|m[oó]vil|movil|contacto)");

    /** Índice de la columna de teléfono: por su título, o la primera cuyos valores parecen teléfonos. -1 si no hay. */
    public static int columnaTelefono(Tabla t) {
        for (int i = 0; i < t.columnas.size(); i++) if (TITULO_TEL.matcher(t.columnas.get(i)).find()) return i;
        for (int i = 0; i < t.columnas.size(); i++) {
            int buenos = 0, total = 0;
            for (List<String> f : t.filas) { if (f.get(i).trim().isEmpty()) continue; total++; if (normalizarNumero(f.get(i), "") != null) buenos++; }
            if (total > 0 && buenos * 2 >= total) return i;
        }
        return -1;
    }

    /** Solo dígitos, con código de país. Un número de 10 dígitos recibe codigoPais (ej. «57»). Null si no sirve (8 a 15 dígitos). */
    public static String normalizarNumero(String crudo, String codigoPais) {
        if (crudo == null) return null;
        String d = crudo.replaceAll("[^0-9]", "");
        if (d.startsWith("00")) d = d.substring(2);
        String cp = codigoPais == null ? "" : codigoPais.replaceAll("[^0-9]", "");
        if (!cp.isEmpty() && d.length() == 10) d = cp + d;
        return d.length() >= 8 && d.length() <= 15 ? d : null;
    }

    private static String clave(String s) {
        String n = Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "_");
    }

    private static final Pattern MARCA = Pattern.compile("\\{\\{\\s*([^{}]+?)\\s*\\}\\}");

    /** Sustituye {{columna}} (sin importar mayúsculas ni acentos) por el dato de la fila; lo que no existe queda vacío. */
    public static String aplicarPlantilla(String tarea, Map<String, String> fila) {
        Matcher m = MARCA.matcher(tarea);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(fila.getOrDefault(clave(m.group(1)), "")));
        m.appendTail(sb);
        return sb.toString().replaceAll("[ \\t]{2,}", " ").trim();
    }

    /** Arma la cola: una llamada por fila válida, sin repetir números. */
    public static Cola armar(Tabla t, int colTelefono, String tarea, String codigoPais) {
        Cola cola = new Cola();
        Set<String> claves = new LinkedHashSet<>();
        for (String c : t.columnas) claves.add(clave(c));
        Matcher m = MARCA.matcher(tarea);
        while (m.find()) if (!claves.contains(clave(m.group(1)))) cola.placeholdersSinColumna.add(m.group(1).trim());
        Set<String> vistos = new LinkedHashSet<>();
        for (List<String> f : t.filas) {
            String num = normalizarNumero(f.get(colTelefono), codigoPais);
            if (num == null) { cola.invalidos++; continue; }
            if (!vistos.add(num)) { cola.repetidos++; continue; }
            Map<String, String> datos = new HashMap<>();
            String etiqueta = "";
            for (int i = 0; i < t.columnas.size(); i++) {
                datos.put(clave(t.columnas.get(i)), f.get(i).trim());
                if (i != colTelefono && etiqueta.isEmpty() && !f.get(i).trim().isEmpty()) etiqueta = f.get(i).trim();
            }
            String tareaFila = aplicarPlantilla(tarea, datos);
            if (tareaFila.length() > TAREA_MAX) tareaFila = tareaFila.substring(0, TAREA_MAX);
            cola.items.add(new Item(num, tareaFila, etiqueta));
        }
        return cola;
    }

    // ---------------------------------------------------------------- cola en archivo y resultados
    /** Una línea por llamada: numero \t etiqueta \t tarea, con etiqueta y tarea codificadas (así caben saltos de línea y tabuladores). */
    public static String guardar(List<Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items) sb.append(i.numero).append('\t').append(cod(i.etiqueta)).append('\t').append(cod(i.tarea)).append('\n');
        return sb.toString();
    }

    public static List<Item> cargar(String texto) {
        List<Item> r = new ArrayList<>();
        for (String l : texto.split("\n")) {
            String[] p = l.split("\t", -1);
            if (p.length < 3 || p[0].isEmpty() || normalizarNumero(p[0], "") == null) continue;
            r.add(new Item(p[0], dec(p[2]), dec(p[1])));
            if (r.size() >= MAX_FILAS) break;
        }
        return r;
    }

    private static String cod(String s) {
        try { return java.net.URLEncoder.encode(s, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { return ""; }
    }

    private static String dec(String s) {
        try { return java.net.URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return ""; }
    }

    /** Campo de CSV: entre comillas si hace falta; sin saltos de línea. Evita que una celda se ejecute como fórmula al abrir el CSV en Excel. */
    public static String campoCsv(String s) {
        String v = s == null ? "" : s.replace('\n', ' ').replace('\r', ' ');
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        return v.indexOf(',') >= 0 || v.indexOf('"') >= 0 ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }

    public static String filaResultado(Item i, String resultado, String hora, long segundos) {
        return campoCsv(i.numero) + "," + campoCsv(i.etiqueta) + "," + campoCsv(resultado) + "," + campoCsv(hora) + "," + segundos;
    }
}
