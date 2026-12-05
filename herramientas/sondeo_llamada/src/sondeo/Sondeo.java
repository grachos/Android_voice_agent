// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · sonda de la ruta SIN ROOT para el audio de llamadas (ver LEEME.md). Uso no comercial.
package sondeo;

import android.content.Context;
import android.content.ContextWrapper;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.os.Looper;

import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Corre con los permisos de `adb shell` (uid 2000), que tiene CALL_AUDIO_INTERCEPTION:
 *   adb shell "CLASSPATH=/data/local/tmp/sondeo.jar app_process /system/bin sondeo.Sondeo <modo> [segundos]"
 * Modos: info (solo pregunta), tono (inyecta un tono de 1 kHz hacia la persona que contesta),
 *        captura (graba lo que dice la otra persona en /data/local/tmp/bajada.wav y mide el nivel).
 * Hacer SOLO con una llamada a TU otro teléfono. No marca nada ni toca otra cosa.
 */
public final class Sondeo {
    private static final String PAQUETE_SHELL = "com.android.shell";

    /** Contexto con la identidad de «shell»: lo que AudioManager y los permisos esperan. */
    static final class FalsoShell extends ContextWrapper {
        FalsoShell(Context base) { super(base); }
        @Override public String getPackageName() { return PAQUETE_SHELL; }
        @Override public String getOpPackageName() { return PAQUETE_SHELL; }
        @Override public String getAttributionTag() { return null; }
        @Override public Context getApplicationContext() { return this; }
        @Override public android.content.AttributionSource getAttributionSource() {
            return new android.content.AttributionSource.Builder(2000).setPackageName(PAQUETE_SHELL).build();
        }
    }

    private static Context contexto;
    /** El contexto con identidad shell que usa audioManager(); lo necesita Voip para crear la política de audio. */
    static Context contextoShell() { return contexto; }

    public static void main(String[] args) throws Exception {
        String modo = args.length > 0 ? args[0] : "info";
        int seg = args.length > 1 ? Integer.parseInt(args[1]) : 5;
        String paquete = args.length > 2 ? args[2] : "com.whatsapp";
        if (Looper.getMainLooper() == null) Looper.prepareMainLooper();
        Object am = audioManager();
        p("Android SDK " + android.os.Build.VERSION.SDK_INT + " · " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                + " · uid " + android.os.Process.myUid());
        p("isPstnCallAudioInterceptable = " + invocar(am, "isPstnCallAudioInterceptable"));
        p("modo de audio = " + invocar(am, "getMode") + " (0 normal, 1 timbrando, 2 en llamada de red, 3 en llamada de voz/VoIP; sin llamada activa sale 0)");
        if (modo.startsWith("voip")) Voip.correr(am, modo, seg, paquete);
        else if (modo.equals("tono")) tono(am, seg);
        else if (modo.equals("captura")) captura(am, seg);
        else if (!modo.equals("info")) p("Modo desconocido: " + modo + " (info | tono | captura | voip-info | voip-captura | voip-tono | voip-todos)");
    }

    static Object audioManager() throws Exception {
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object hilo = at.getMethod("systemMain").invoke(null);
        Context sistema = (Context) at.getMethod("getSystemContext").invoke(hilo);
        FalsoShell yo = new FalsoShell(sistema);
        contexto = yo;
        // AudioTrack/AudioRecord toman su identidad de ActivityThread.currentOpPackageName(), que tras systemMain()
        // es «android» (uid 1000). El servicio de audio exige que el paquete pertenezca al uid 2000: sin esto
        // rechaza con «invalid attr … packageName: android». Se la sustituimos por una Application con identidad shell.
        try {
            android.app.Application app = new android.app.Application();
            Method adjuntar = ContextWrapper.class.getDeclaredMethod("attachBaseContext", Context.class);
            adjuntar.setAccessible(true);
            adjuntar.invoke(app, yo);
            java.lang.reflect.Field campo = at.getDeclaredField("mInitialApplication");
            campo.setAccessible(true);
            campo.set(hilo, app);
            p("identidad ante el audio = " + at.getMethod("currentOpPackageName").invoke(null));
        } catch (Exception e) {
            p("No pude cambiar la identidad de la aplicación: " + e);
        }
        Constructor<?> c = android.media.AudioManager.class.getDeclaredConstructor(Context.class);
        c.setAccessible(true);
        return c.newInstance(yo);
    }

    static Object invocar(Object am, String metodo, Object... a) {
        try {
            for (Method m : am.getClass().getMethods()) {
                if (m.getName().equals(metodo) && m.getParameterTypes().length == a.length) return m.invoke(am, a);
            }
            return "NO EXISTE el método " + metodo;
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause();
            StringBuilder b = new StringBuilder("FALLÓ: " + c);
            for (Throwable x = c.getCause(); x != null; x = x.getCause()) b.append(" ← ").append(x);
            StackTraceElement[] st = c.getStackTrace();
            for (int i = 0; i < Math.min(4, st.length); i++) b.append("\n    en ").append(st[i]);
            return b.toString();
        } catch (Exception e) {
            return "FALLÓ: " + e;
        }
    }

    /** Inyecta un tono de 1 kHz en la subida: la otra persona debe oír un pitido continuo. */
    static void tono(Object am, int seg) throws Exception {
        int[][] formatos = {{48000, 2}, {48000, 1}, {16000, 1}, {8000, 1}};
        for (int[] fm : formatos) {
            int hz = fm[0], canales = fm[1];
            AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(hz)
                    .setChannelMask(canales == 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO).build();
            Object r = invocar(am, "getCallUplinkInjectionAudioTrack", f);
            if (!(r instanceof AudioTrack)) { p("formato " + hz + " Hz x" + canales + " → " + r); continue; }
            AudioTrack t = (AudioTrack) r;
            p("AudioTrack creado: estado=" + t.getState() + " (1 = listo) · formato " + hz + " Hz x" + canales);
            t.play();
            p("play(): estado de reproducción=" + t.getPlayState() + " (3 = sonando). Suena " + seg + " s: ¿lo oyes en tu otro teléfono?");
            short[] bloque = new short[hz * canales / 10]; // 100 ms
            long n = 0;
            for (int i = 0; i < seg * 10; i++) {
                for (int j = 0; j < bloque.length; j += canales, n++) {
                    short v = (short) (Math.sin(2 * Math.PI * 1000 * n / (double) hz) * 6000);
                    for (int c = 0; c < canales; c++) bloque[j + c] = v;
                }
                int e = t.write(bloque, 0, bloque.length);
                if (e < 0) { p("write devolvió error " + e); break; }
            }
            t.stop(); t.release();
            p("Listo. Si la otra persona NO oyó el tono, la API respondió «éxito» pero este teléfono no deja pasar el audio.");
            return;
        }
        p("Ningún formato funcionó para la inyección.");
    }

    /** Graba lo que dice la otra persona y reporta el nivel. */
    static void captura(Object am, int seg) throws Exception {
        int[] tasas = {16000, 48000, 8000};
        for (int hz : tasas) {
            AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(hz).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
            Object r = invocar(am, "getCallDownlinkExtractionAudioRecord", f);
            if (!(r instanceof AudioRecord)) { p("captura " + hz + " Hz mono → " + r); continue; }
            AudioRecord g = (AudioRecord) r;
            p("AudioRecord creado: estado=" + g.getState() + " (1 = listo) · " + hz + " Hz mono");
            g.startRecording();
            p("grabando " + seg + " s: pídele a quien contesta que hable");
            byte[] pcm = new byte[hz * 2 * seg];
            int leidos = 0;
            while (leidos < pcm.length) {
                int e = g.read(pcm, leidos, Math.min(3200, pcm.length - leidos));
                if (e <= 0) { p("read devolvió " + e); break; }
                leidos += e;
            }
            g.stop(); g.release();
            long suma = 0; int pico = 0, ms = leidos / 2;
            for (int i = 0; i + 1 < leidos; i += 2) {
                int v = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
                suma += (long) v * v; pico = Math.max(pico, Math.abs(v));
            }
            double rms = ms == 0 ? 0 : Math.sqrt((double) suma / ms);
            p(String.format("muestras=%d · RMS=%.0f · pico=%d (0 o casi 0 = silencio: no llega audio; voz típica: RMS 300–3000)", ms, rms, pico));
            try (FileOutputStream o = new FileOutputStream("/data/local/tmp/bajada.wav")) {
                o.write(cabeza(leidos, hz)); o.write(pcm, 0, leidos);
            }
            p("Guardado en /data/local/tmp/bajada.wav (bájalo con adb pull para oírlo).");
            return;
        }
        p("Ningún formato funcionó para la captura.");
    }

    static byte[] cabeza(int datos, int hz) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + datos).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(hz).putInt(hz * 2).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(datos);
        return b.array();
    }

    static void p(String s) { System.out.println("[sondeo] " + s); }
}
