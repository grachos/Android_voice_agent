// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent.audio;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Conexión de la app con el ayudante sin root (herramientas/sondeo_llamada, clase sondeo.Ayudante), que corre como «shell»
 * y es el único que puede tocar el audio de la llamada en un celular sin root. Java puro: se prueba en la computadora
 * contra un ayudante falso. La comparten FuenteAyudante (bajada: 16 kHz mono) y SumideroAyudante (subida: 24 kHz mono);
 * se cierra cuando se sueltan las dos. Protocolo: ver la documentación de sondeo.Ayudante.
 */
public final class ConexionAyudante {
    public static final int PUERTO = 47653;
    public static final String ARCHIVO_TOKEN = "ayudante_token.txt";
    private static final int TRAMA_MAX = 4096;
    private static final byte[] FIN = new byte[0]; // centinela: la conexión se cayó

    /** Quien anota lo que pasa (la app usa Bitacora; las pruebas, la consola). */
    public interface Diario { void log(String s); }

    private static ConexionAyudante actual;
    private static int usos;

    private final Socket socket;
    private final DataOutputStream out;
    private final ArrayBlockingQueue<byte[]> bajada = new ArrayBlockingQueue<>(100); // ~2 s de tramas de 20 ms
    private final Diario diario;
    private final String modo;
    private volatile boolean viva = true;
    private byte[] resto = new byte[0];
    private int restoPos;

    private ConexionAyudante(Socket s, DataOutputStream out, Diario diario, String modo) {
        this.socket = s; this.out = out; this.diario = diario; this.modo = modo;
    }

    /** Token de la app: se crea una vez en su carpeta externa, donde solo la app y «shell» pueden leerlo. */
    public static String asegurarToken(File dirExterna) throws IOException {
        File f = new File(dirExterna, ARCHIVO_TOKEN);
        if (f.isFile() && f.length() >= 32) {
            byte[] b = new byte[(int) Math.min(f.length(), 128)];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int n = in.read(b);
                if (n >= 32) return new String(b, 0, n, StandardCharsets.US_ASCII).trim();
            }
        }
        byte[] r = new byte[24];
        new SecureRandom().nextBytes(r);
        StringBuilder sb = new StringBuilder();
        for (byte x : r) sb.append(String.format("%02x", x));
        dirExterna.mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(sb.toString().getBytes(StandardCharsets.US_ASCII)); }
        return sb.toString();
    }

    /** Toma (o abre) la conexión. Lanza IOException con la razón si el ayudante no responde o dice que no. */
    public static synchronized ConexionAyudante tomar(String token, int puerto, Diario diario) throws IOException {
        return tomar(token, puerto, diario, "");
    }

    /** modo: "" = llamada por chip; "voip" = llamada de WhatsApp (el ayudante usa políticas de audio). */
    public static synchronized ConexionAyudante tomar(String token, int puerto, Diario diario, String modo) throws IOException {
        if (actual != null && actual.viva) {
            if (!actual.modo.equals(modo)) throw new IOException("ya hay una conexión abierta en otro modo (" + actual.modo + ")");
            usos++; return actual;
        }
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), puerto), 1500);
            s.setTcpNoDelay(true);
            s.setSoTimeout(5000);
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 8192));
            out.write(("HOLA " + token + (modo.isEmpty() ? "" : " " + modo) + "\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 8192));
            String r = linea(in);
            if (r == null) throw new IOException("el ayudante cerró sin responder");
            if (!r.equals("OK")) throw new IOException("el ayudante dijo: " + r);
            s.setSoTimeout(0);
            final ConexionAyudante c = new ConexionAyudante(s, out, diario, modo);
            Thread t = new Thread(() -> c.leerBajada(in), "ayudante-lee");
            t.setDaemon(true);
            t.start();
            actual = c; usos = 1;
            return c;
        } catch (IOException e) {
            try { s.close(); } catch (IOException ignorado) {}
            throw e;
        }
    }

    private static String linea(DataInputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            int c = in.read();
            if (c < 0) return null;
            if (c == '\n') return sb.toString();
            sb.append((char) c);
        }
        return null;
    }

    private void leerBajada(DataInputStream in) {
        try {
            while (viva) {
                int tipo = in.read();
                if (tipo < 0) break;
                int largo = in.readUnsignedShort();
                byte[] d = new byte[largo];
                in.readFully(d);
                if (tipo == 'D') {
                    if (!bajada.offer(d)) { bajada.poll(); bajada.offer(d); } // si la app va lenta, se pierde lo más viejo
                }
            }
        } catch (IOException e) {
            if (viva && diario != null) diario.log("Ayudante: la conexión se cayó: " + e.getMessage());
        } finally {
            viva = false;
            bajada.clear();
            bajada.offer(FIN);
        }
    }

    public boolean viva() { return viva; }

    /** Llena b[off..off+len) con audio de la bajada; bloquea hasta tenerlo. Devuelve len, o -1 si la conexión terminó. */
    public int leer(byte[] b, int off, int len) {
        int total = 0;
        try {
            while (total < len) {
                if (restoPos >= resto.length) {
                    byte[] d = bajada.poll(500, TimeUnit.MILLISECONDS);
                    if (d == null) { if (!viva) return total > 0 ? total : -1; continue; }
                    if (d == FIN) { bajada.offer(FIN); return total > 0 ? total : -1; }
                    resto = d; restoPos = 0;
                }
                int n = Math.min(len - total, resto.length - restoPos);
                System.arraycopy(resto, restoPos, b, off + total, n);
                restoPos += n; total += n;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return total > 0 ? total : -1;
        }
        return total;
    }

    /** Manda voz de Aria (24 kHz mono) hacia la llamada. Devuelve len, o -1 si la conexión terminó. */
    public int escribir(byte[] b, int off, int len) {
        if (!viva) return -1;
        try {
            synchronized (out) {
                int hecho = 0;
                while (hecho < len) {
                    int n = Math.min(TRAMA_MAX, len - hecho) & ~1; // muestras enteras
                    if (n == 0) break;
                    out.writeByte('U'); out.writeShort(n); out.write(b, off + hecho, n);
                    hecho += n;
                }
                out.flush();
            }
            return len;
        } catch (IOException e) {
            viva = false;
            return -1;
        }
    }

    /** Descarta lo que Aria tenía pendiente de decir (si la persona la interrumpe). */
    public void vaciar() {
        if (!viva) return;
        try { synchronized (out) { out.writeByte('F'); out.writeShort(0); out.flush(); } } catch (IOException e) { viva = false; }
    }

    /** Cada pieza que tomó la conexión la suelta una vez; al soltar la última se cierra. */
    public static synchronized void soltar(ConexionAyudante c) {
        if (c == null || c != actual) return;
        if (--usos > 0) return;
        actual = null;
        c.viva = false;
        try { synchronized (c.out) { c.out.writeByte('X'); c.out.writeShort(0); c.out.flush(); } } catch (IOException ignorado) {}
        try { c.socket.close(); } catch (IOException ignorado) {}
    }
}
