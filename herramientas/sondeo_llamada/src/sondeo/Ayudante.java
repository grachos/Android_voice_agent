// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · ayudante SIN ROOT del audio de llamadas (ver LEEME.md). Uso no comercial.
package sondeo;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Corre con los permisos de `adb shell` (uid 2000, que tiene CALL_AUDIO_INTERCEPTION) y le pasa a la app el audio de la
 * llamada por un socket en 127.0.0.1. Lo arranca `iniciar_ayudante.sh` (o .ps1) y sigue vivo hasta que se apaga el celular.
 *
 * Protocolo (un solo cliente a la vez; la app es el cliente):
 *   app → ayudante : línea «HOLA <token>\n». El token lo crea la app y lo deja en su carpeta de /sdcard/Android/data
 *                    (solo el usuario shell y la app lo pueden leer). Sin token válido no se hace nada.
 *   ayudante → app : «OK\n», o «NO …\n» (token) / «ERR …\n» (p. ej. no hay llamada activa). Con OK ya hay pista y grabadora.
 *   luego, tramas [tipo:1][largo:2 big-endian][datos]:
 *     app → ayudante  'U' PCM 16 bit mono a 24 kHz (voz de Aria hacia la llamada) · 'F' vaciar lo pendiente · 'X' terminar
 *     ayudante → app  'D' PCM 16 bit mono a 16 kHz (lo que dice la otra persona), tramas de 20 ms
 * La subida se convierte a 48 kHz estéreo (el único formato probado en el A07); la bajada se pide a 16 kHz mono.
 * Identidad: ver Sondeo.audioManager() (sin ella, AudioFlinger rechaza con «invalid attr … packageName: android»).
 */
public final class Ayudante {
    static final int PUERTO = 47653;
    static final int RATE_BAJADA = 16000, RATE_SUBIDA = 24000, RATE_PISTA = 48000;
    static final int TRAMA_BAJADA = RATE_BAJADA / 50 * 2; // 20 ms = 640 bytes
    static final String ARCHIVO_TOKEN = "/sdcard/Android/data/com.grachos.voiceagent/files/ayudante_token.txt";

    public static void main(String[] args) throws Exception {
        int puerto = args.length > 0 ? Integer.parseInt(args[0]) : PUERTO;
        if (Looper.getMainLooper() == null) Looper.prepareMainLooper();
        Object am = Sondeo.audioManager();
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), puerto));
        Sondeo.p("ayudante escuchando en 127.0.0.1:" + puerto + " (uid " + android.os.Process.myUid() + "). Ctrl+C o apagar el cel para terminar.");
        while (true) {
            Socket s = ss.accept();
            try {
                atender(am, s);
            } catch (Exception e) {
                Sondeo.p("conexión terminó con error: " + e);
            } finally {
                try { s.close(); } catch (Exception ignorado) {}
                Sondeo.p("conexión cerrada; espero la siguiente");
            }
        }
    }

    static void atender(Object am, Socket s) throws Exception {
        s.setTcpNoDelay(true);
        s.setSoTimeout(5000);
        DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 8192));
        final DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 8192));
        String hola = linea(in);
        String token = leerToken();
        String[] palabras = hola == null ? new String[0] : hola.split(" ");
        if (token == null || palabras.length < 2 || !palabras[0].equals("HOLA")
                || !MessageDigest.isEqual(palabras[1].getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            responder(out, "NO token");
            return;
        }
        // «HOLA token» = llamada por chip · «HOLA token voip [paquete]» = llamada de WhatsApp u otra app VoIP (políticas de audio)
        final String[] partes = hola.split(" ");
        final boolean voip = partes.length > 2 && partes[2].equals("voip");
        final AudioTrack pista; final AudioRecord grab;
        final Object[] politicas = new Object[2];
        if (voip) {
            String paquete = partes.length > 3 ? partes[3] : "com.whatsapp";
            if (!paquete.matches("[A-Za-z0-9._]{3,100}")) { responder(out, "ERR paquete inválido"); return; }
            int uid = Voip.uidDe(paquete);
            if (uid < 0) { responder(out, "ERR no encuentro la app " + paquete); return; }
            AudioRecord g = null; AudioTrack t = null;
            try {
                Object[] c = Voip.abrirCaptura(am, uid); politicas[0] = c[0]; g = (AudioRecord) c[1];
                Object[] i = Voip.abrirInyeccion(am, uid); politicas[1] = i[0]; t = (AudioTrack) i[1];
            } catch (Throwable e) {
                if (g != null) g.release();
                Voip.cerrarPolitica(am, politicas[0]); Voip.cerrarPolitica(am, politicas[1]);
                responder(out, "ERR política de audio: " + e);
                return;
            }
            grab = g; pista = t;
        } else {
            pista = crearPista(am);
            if (pista == null) { responder(out, "ERR no pude crear la pista de subida (¿hay una llamada activa?)"); return; }
            grab = crearGrabadora(am);
            if (grab == null) { pista.release(); responder(out, "ERR no pude crear la grabadora de bajada (¿hay una llamada activa?)"); return; }
            politicas[0] = politicas[1] = null;
        }
        responder(out, "OK");
        Sondeo.p("app conectada (" + (voip ? "VoIP" : "llamada por chip") + "): pista y grabadora listas");
        s.setSoTimeout(0);

        final ArrayBlockingQueue<short[]> cola = new ArrayBlockingQueue<>(200); // ~ 4 s a tramas de 20 ms
        final boolean[] vivo = {true};

        Thread subida = new Thread(() -> {
            try {
                pista.play();
                while (vivo[0]) {
                    short[] b = cola.poll(100, TimeUnit.MILLISECONDS);
                    if (b == null) continue;
                    int o = 0;
                    while (o < b.length && vivo[0]) {
                        int n = pista.write(b, o, b.length - o);
                        if (n < 0) { Sondeo.p("pista.write error " + n); return; }
                        o += n;
                    }
                }
            } catch (Exception e) { Sondeo.p("hilo de subida: " + e); }
        }, "ayudante-subida");
        Thread bajada = new Thread(() -> {
            try {
                grab.startRecording();
                byte[] t = new byte[voip ? TRAMA_BAJADA * 6 : TRAMA_BAJADA]; // VoIP: 48 kHz estéreo = 6 veces más bytes por 20 ms
                byte[] mono = new byte[TRAMA_BAJADA];
                while (vivo[0]) {
                    int leidos = 0;
                    while (leidos < t.length && vivo[0]) {
                        int n = grab.read(t, leidos, t.length - leidos);
                        if (n <= 0) { Sondeo.p("grabadora.read devolvió " + n); vivo[0] = false; return; }
                        leidos += n;
                    }
                    if (leidos < t.length) return;
                    byte[] enviar = t;
                    if (voip) { // promedio de 3 muestras y de los 2 canales → 16 kHz mono
                        for (int i = 0; i < TRAMA_BAJADA / 2; i++) {
                            int suma = 0;
                            for (int k = 0; k < 3; k++) {
                                int base = (i * 3 + k) * 4;
                                suma += (short) ((t[base] & 0xff) | (t[base + 1] << 8)) + (short) ((t[base + 2] & 0xff) | (t[base + 3] << 8));
                            }
                            short v = (short) (suma / 6);
                            mono[2 * i] = (byte) v; mono[2 * i + 1] = (byte) (v >> 8);
                        }
                        enviar = mono;
                    }
                    out.writeByte('D'); out.writeShort(enviar.length); out.write(enviar); out.flush();
                }
            } catch (Exception e) { if (vivo[0]) Sondeo.p("hilo de bajada: " + e); vivo[0] = false; }
        }, "ayudante-bajada");
        subida.start();
        bajada.start();
        try {
            short anterior = 0;
            byte[] datos = new byte[65535];
            while (vivo[0]) {
                int tipo = in.read();
                if (tipo < 0 || tipo == 'X') break;
                int largo = in.readUnsignedShort();
                in.readFully(datos, 0, largo);
                if (tipo == 'U') {
                    int muestras = largo / 2;
                    short[] dos = new short[muestras * (voip ? 2 : 4)]; // 24 kHz mono → 48 kHz (estéreo por chip, mono VoIP; interpolación lineal)
                    for (int i = 0; i < muestras; i++) {
                        short x = (short) ((datos[2 * i] & 0xff) | (datos[2 * i + 1] << 8));
                        short medio = (short) ((anterior + x) / 2);
                        if (voip) { dos[2 * i] = medio; dos[2 * i + 1] = x; }
                        else { dos[4 * i] = medio; dos[4 * i + 1] = medio; dos[4 * i + 2] = x; dos[4 * i + 3] = x; }
                        anterior = x;
                    }
                    if (!cola.offer(dos, 1, TimeUnit.SECONDS)) Sondeo.p("cola de subida llena: descarto una trama");
                } else if (tipo == 'F') {
                    cola.clear();
                    try { pista.pause(); pista.flush(); pista.play(); } catch (Exception e) { Sondeo.p("vaciar: " + e); }
                }
            }
        } finally {
            vivo[0] = false;
            try { subida.join(500); bajada.join(500); } catch (InterruptedException ignorado) {}
            try { grab.stop(); } catch (Exception ignorado) {}
            grab.release();
            try { pista.pause(); pista.flush(); pista.stop(); } catch (Exception ignorado) {}
            pista.release();
            Voip.cerrarPolitica(am, politicas[0]); Voip.cerrarPolitica(am, politicas[1]);
        }
    }

    static AudioTrack crearPista(Object am) {
        AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(RATE_PISTA).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
        Object r = Sondeo.invocar(am, "getCallUplinkInjectionAudioTrack", f);
        if (r instanceof AudioTrack) return (AudioTrack) r;
        Sondeo.p("getCallUplinkInjectionAudioTrack → " + r);
        return null;
    }

    static AudioRecord crearGrabadora(Object am) {
        AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(RATE_BAJADA).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
        Object r = Sondeo.invocar(am, "getCallDownlinkExtractionAudioRecord", f);
        if (r instanceof AudioRecord) return (AudioRecord) r;
        Sondeo.p("getCallDownlinkExtractionAudioRecord → " + r);
        return null;
    }

    static String leerToken() {
        try (FileInputStream in = new FileInputStream(new File(ARCHIVO_TOKEN))) {
            byte[] b = new byte[256];
            int n = in.read(b);
            if (n < 16) return null;
            return new String(b, 0, n, StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return null;
        }
    }

    static String linea(DataInputStream in) throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            int c = in.read();
            if (c < 0) return null;
            if (c == '\n') return sb.toString();
            sb.append((char) c);
        }
        return null;
    }

    static void responder(DataOutputStream out, String texto) throws java.io.IOException {
        Sondeo.p("respondo: " + texto);
        out.write((texto.replace('\n', ' ') + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }
}
