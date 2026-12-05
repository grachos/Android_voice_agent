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

    public static void main(String[] args) throws Exception {
        String modo = args.length > 0 ? args[0] : "info";
        int seg = args.length > 1 ? Integer.parseInt(args[1]) : 5;
        if (Looper.getMainLooper() == null) Looper.prepareMainLooper();
        Object am = audioManager();
        p("Android SDK " + android.os.Build.VERSION.SDK_INT + " · " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                + " · uid " + android.os.Process.myUid());
        p("isPstnCallAudioInterceptable = " + invocar(am, "isPstnCallAudioInterceptable"));
        if (modo.equals("tono")) tono(am, seg);
        else if (modo.equals("captura")) captura(am, seg);
        else if (!modo.equals("info")) p("Modo desconocido: " + modo + " (info | tono | captura)");
    }

    static Object audioManager() throws Exception {
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object hilo = at.getMethod("systemMain").invoke(null);
        Context sistema = (Context) at.getMethod("getSystemContext").invoke(hilo);
        Constructor<?> c = android.media.AudioManager.class.getDeclaredConstructor(Context.class);
        c.setAccessible(true);
        return c.newInstance(new FalsoShell(sistema));
    }

    static Object invocar(Object am, String metodo, Object... a) {
        try {
            for (Method m : am.getClass().getMethods()) {
                if (m.getName().equals(metodo) && m.getParameterTypes().length == a.length) return m.invoke(am, a);
            }
            return "NO EXISTE el método " + metodo;
        } catch (InvocationTargetException e) {
            return "FALLÓ: " + e.getCause();
        } catch (Exception e) {
            return "FALLÓ: " + e;
        }
    }

    /** Inyecta un tono de 1 kHz en la subida: la otra persona debe oír un pitido continuo. */
    static void tono(Object am, int seg) throws Exception {
        AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
        Object r = invocar(am, "getCallUplinkInjectionAudioTrack", f);
        if (!(r instanceof AudioTrack)) { p("getCallUplinkInjectionAudioTrack → " + r); return; }
        AudioTrack t = (AudioTrack) r;
        p("AudioTrack creado: estado=" + t.getState() + " (1 = listo) · formato 48 kHz estéreo");
        t.play();
        p("play(): estado de reproducción=" + t.getPlayState() + " (3 = sonando). Habla el tono " + seg + " s: ¿lo oyes en tu otro teléfono?");
        short[] bloque = new short[48000 * 2 / 10]; // 100 ms estéreo
        long n = 0;
        for (int i = 0; i < seg * 10; i++) {
            for (int j = 0; j < bloque.length; j += 2, n++) {
                short v = (short) (Math.sin(2 * Math.PI * 1000 * n / 48000.0) * 6000);
                bloque[j] = v; bloque[j + 1] = v;
            }
            int e = t.write(bloque, 0, bloque.length);
            if (e < 0) { p("write devolvió error " + e); break; }
        }
        t.stop(); t.release();
        p("Listo. Si la otra persona NO oyó el tono, la API respondió «éxito» pero este teléfono no deja pasar el audio.");
    }

    /** Graba lo que dice la otra persona (16 kHz mono) y reporta el nivel. */
    static void captura(Object am, int seg) throws Exception {
        AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
        Object r = invocar(am, "getCallDownlinkExtractionAudioRecord", f);
        if (!(r instanceof AudioRecord)) { p("getCallDownlinkExtractionAudioRecord → " + r); return; }
        AudioRecord g = (AudioRecord) r;
        p("AudioRecord creado: estado=" + g.getState() + " (1 = listo)");
        g.startRecording();
        p("grabando " + seg + " s: pídele a quien contesta que hable");
        byte[] pcm = new byte[16000 * 2 * seg];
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
            o.write(cabeza(leidos, 16000)); o.write(pcm, 0, leidos);
        }
        p("Guardado en /data/local/tmp/bajada.wav (bájalo con adb pull para oírlo).");
    }

    static byte[] cabeza(int datos, int hz) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + datos).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(hz).putInt(hz * 2).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(datos);
        return b.array();
    }

    static void p(String s) { System.out.println("[sondeo] " + s); }
}
