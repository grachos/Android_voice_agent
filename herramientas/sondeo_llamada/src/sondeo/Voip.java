// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · sonda de audio de llamadas VoIP (p. ej. WhatsApp) SIN ROOT, por políticas de audio. Uso no comercial.
package sondeo;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.os.Looper;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Prueba si el usuario «shell» (que tiene MODIFY_AUDIO_ROUTING y CAPTURE_VOICE_COMMUNICATION_OUTPUT) puede, con una política de
 * audio dinámica (android.media.audiopolicy), (a) capturar lo que suena de una app VoIP y (b) inyectar audio como micrófono de
 * esa app. Todo por reflexión: esas clases son @SystemApi y no vienen en android.jar.
 * Modos (desde Sondeo): voip-info | voip-captura N [paquete] | voip-tono N [paquete]   (paquete por defecto: com.whatsapp)
 * Hacer SOLO con una llamada a TU otro teléfono, con su dueño enterado.
 */
final class Voip {
    private Voip() {}

    static void correr(Object am, String modo, int seg, String paquete) throws Exception {
        int uid = uidDe(paquete);
        p("paquete " + paquete + " → uid " + (uid < 0 ? "NO ENCONTRADO (¿está instalada?)" : uid));
        if (modo.equals("voip-info")) { info(); return; }
        if (uid < 0) return;
        if (modo.equals("voip-captura")) captura(am, uid, seg);
        else if (modo.equals("voip-tono")) tono(am, uid, seg);
        else if (modo.equals("voip-todos")) todos(am, uid, seg);
        else p("Modo desconocido: " + modo);
    }

    static void info() {
        String[] clases = {"android.media.audiopolicy.AudioPolicy", "android.media.audiopolicy.AudioMix",
                "android.media.audiopolicy.AudioMixingRule", "android.media.audiopolicy.AudioMixingRule$Builder"};
        for (String c : clases) {
            try { Class.forName(c); p("existe " + c); } catch (Throwable e) { p("NO existe " + c + ": " + e); }
        }
        try {
            Class<?> r = Class.forName("android.media.audiopolicy.AudioMixingRule");
            for (String f : new String[]{"MIX_ROLE_PLAYERS", "MIX_ROLE_INJECTOR", "RULE_MATCH_UID", "RULE_MATCH_ATTRIBUTE_USAGE", "RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET"})
                p(f + " = " + campo(r, f));
            Class<?> m = Class.forName("android.media.audiopolicy.AudioMix");
            for (String f : new String[]{"ROUTE_FLAG_RENDER", "ROUTE_FLAG_LOOP_BACK", "ROUTE_FLAG_LOOP_BACK_RENDER"})
                p(f + " = " + campo(m, f));
            Class<?> b = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
            StringBuilder sb = new StringBuilder("métodos de AudioMixingRule.Builder:");
            for (Method x : b.getMethods()) if (x.getDeclaringClass() == b) sb.append(' ').append(x.getName()).append('/').append(x.getParameterTypes().length);
            p(sb.toString());
            Class<?> pol = Class.forName("android.media.audiopolicy.AudioPolicy");
            sb = new StringBuilder("métodos de AudioPolicy:");
            for (Method x : pol.getMethods()) if (x.getName().startsWith("create")) sb.append(' ').append(x.getName());
            p(sb.toString());
        } catch (Throwable e) { p("info falló: " + e); }
    }

    // ---- captura: lo que la app VoIP reproduce (la voz de la otra persona) ----
    static void captura(Object am, int uid, int seg) throws Exception {
        String[] variantes = {"jugadores+uid", "usage-comunicacion"};
        for (String v : variantes) {
            Object politica = null;
            try {
                p("captura, variante «" + v + "»");
                AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build();
                Object regla = v.startsWith("jugadores") ? reglaUid(uid, "MIX_ROLE_PLAYERS") : reglaUsage();
                Object mix = nuevoMix(regla, f, (Integer) campo(Class.forName("android.media.audiopolicy.AudioMix"), "ROUTE_FLAG_LOOP_BACK"));
                politica = registrar(am, mix);
                AudioRecord g = (AudioRecord) inv(politica, "createAudioRecordSink", mix);
                if (g == null) { p("createAudioRecordSink devolvió null"); continue; }
                p("AudioRecord del sumidero creado: estado=" + g.getState() + " (1 = listo)");
                g.startRecording();
                p("grabando " + seg + " s: la otra persona debe HABLAR en la llamada de WhatsApp");
                byte[] pcm = new byte[48000 * 4 * seg];
                int leidos = 0;
                long limite = System.currentTimeMillis() + (seg + 3) * 1000L;
                while (leidos < pcm.length && System.currentTimeMillis() < limite) {
                    int e = g.read(pcm, leidos, Math.min(7680, pcm.length - leidos));
                    if (e <= 0) { p("read devolvió " + e); break; }
                    leidos += e;
                }
                g.stop(); g.release();
                long suma = 0; int pico = 0, n = leidos / 2;
                for (int i = 0; i + 1 < leidos; i += 2) {
                    int x = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
                    suma += (long) x * x; pico = Math.max(pico, Math.abs(x));
                }
                double rms = n == 0 ? 0 : Math.sqrt((double) suma / n);
                p(String.format("muestras=%d · RMS=%.0f · pico=%d (0 = silencio: no llega audio; voz típica: RMS 300–3000)", n, rms, pico));
                return;
            } catch (Throwable e) {
                p("variante «" + v + "» FALLÓ: " + causa(e));
            } finally {
                if (politica != null) try { inv(am, "unregisterAudioPolicy", politica); } catch (Throwable ignorado) {}
            }
        }
        p("Ninguna variante de captura funcionó.");
    }

    // ---- inyección: audio que la app VoIP recibe como si fuera su micrófono ----
    static void tono(Object am, int uid, int seg) throws Exception {
        String[] variantes = {"inyector+uid"};
        for (String v : variantes) {
            Object politica = null;
            try {
                p("inyección, variante «" + v + "»");
                AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
                Object regla = reglaUid(uid, "MIX_ROLE_INJECTOR");
                Object mix = nuevoMix(regla, f, (Integer) campo(Class.forName("android.media.audiopolicy.AudioMix"), "ROUTE_FLAG_LOOP_BACK"));
                politica = registrar(am, mix);
                AudioTrack t = (AudioTrack) inv(politica, "createAudioTrackSource", mix);
                if (t == null) { p("createAudioTrackSource devolvió null"); continue; }
                p("AudioTrack inyector creado: estado=" + t.getState() + " (1 = listo)");
                t.play();
                p("play(): estado=" + t.getPlayState() + " (3 = sonando). Suena " + seg + " s: ¿se oye en tu otro teléfono por la llamada de WhatsApp?");
                short[] bloque = new short[4800]; // 100 ms mono a 48 kHz
                long n = 0;
                for (int i = 0; i < seg * 10; i++) {
                    for (int j = 0; j < bloque.length; j++, n++) bloque[j] = (short) (Math.sin(2 * Math.PI * 1000 * n / 48000.0) * 6000);
                    int e = t.write(bloque, 0, bloque.length);
                    if (e < 0) { p("write devolvió error " + e); break; }
                }
                t.stop(); t.release();
                p("Listo. Si la otra persona NO oyó el tono, la política se creó pero WhatsApp no recibe esta inyección.");
                return;
            } catch (Throwable e) {
                p("variante «" + v + "» FALLÓ: " + causa(e));
            } finally {
                if (politica != null) try { inv(am, "unregisterAudioPolicy", politica); } catch (Throwable ignorado) {}
            }
        }
        p("Ninguna variante de inyección funcionó.");
    }

    /**
     * Prueba varias reglas de inyección una tras otra, cada una con un tono de distinta frecuencia, para que quien escucha en el
     * otro teléfono diga cuál sonó: 1) uid de la app → 1000 Hz · 2) captura VOICE_COMMUNICATION → 600 Hz · 3) captura MIC → 1500 Hz
     * · 4) captura VOICE_RECOGNITION → 2000 Hz. Tras registrar cada política vuelca lo que ve el servicio de audio.
     */
    static void todos(Object am, int uid, int seg) throws Exception {
        String[] nombres = {"uid de la app", "captura VOICE_COMMUNICATION", "captura MIC", "captura VOICE_RECOGNITION"};
        int[] hz = {1000, 600, 1500, 2000};
        for (int k = 0; k < nombres.length; k++) {
            Object politica = null;
            try {
                p("=== variante " + (k + 1) + ": " + nombres[k] + " · tono de " + hz[k] + " Hz durante " + seg + " s ===");
                AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
                Object regla = k == 0 ? reglaUid(uid, "MIX_ROLE_INJECTOR")
                        : reglaPreset(k == 1 ? 7 : k == 2 ? 1 : 6);
                Object mix = nuevoMix(regla, f, (Integer) campo(Class.forName("android.media.audiopolicy.AudioMix"), "ROUTE_FLAG_LOOP_BACK"));
                politica = registrar(am, mix);
                AudioTrack t = (AudioTrack) inv(politica, "createAudioTrackSource", mix);
                if (t == null) { p("createAudioTrackSource devolvió null"); continue; }
                t.play();
                p("pista inyectora: estado=" + t.getState() + " reproducción=" + t.getPlayState());
                short[] bloque = new short[4800];
                long n = 0;
                for (int i = 0; i < seg * 10; i++) {
                    for (int j = 0; j < bloque.length; j++, n++) bloque[j] = (short) (Math.sin(2 * Math.PI * hz[k] * n / 48000.0) * 6000);
                    int e = t.write(bloque, 0, bloque.length);
                    if (e < 0) { p("write devolvió error " + e); break; }
                    if (i == 5) volcado();
                }
                t.stop(); t.release();
            } catch (Throwable e) {
                p("variante " + (k + 1) + " FALLÓ: " + causa(e));
            } finally {
                if (politica != null) try { inv(am, "unregisterAudioPolicy", politica); } catch (Throwable ignorado) {}
            }
            Thread.sleep(1500);
        }
        p("Fin. Dime qué variantes (1 a 4) se oyeron en el otro teléfono, por la frecuencia del pitido.");
    }

    /** Lo que ve el servicio de audio sobre las entradas (micrófonos abiertos) y las políticas dinámicas. */
    static void volcado() {
        try {
            java.lang.Process pr = new ProcessBuilder("dumpsys", "media.audio_policy").redirectErrorStream(true).start();
            java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(pr.getInputStream()));
            int mostradas = 0;
            for (String l; (l = br.readLine()) != null && mostradas < 60; ) {
                String m = l.toLowerCase();
                if (m.contains("mix") || m.contains("inject") || m.contains("dynamic") || m.contains("10280") || m.contains("com.whatsapp")
                        || m.contains("input source") || m.contains("preset")) { p("  dumpsys> " + l.trim()); mostradas++; }
            }
        } catch (Exception e) { p("dumpsys falló: " + e); }
    }

    static Object reglaPreset(int preset) throws Exception {
        Class<?> rc = Class.forName("android.media.audiopolicy.AudioMixingRule");
        Object b = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder").getConstructor().newInstance();
        inv(b, "setTargetMixRole", campo(rc, "MIX_ROLE_INJECTOR"));
        AudioAttributes.Builder ab = new AudioAttributes.Builder();
        inv(ab, "setCapturePreset", preset);
        inv(b, "addMixRule", campo(rc, "RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET"), ab.build());
        return inv(b, "build");
    }

    /** Para el ayudante: lo que la app reproduce (voz de la otra persona), 16 kHz mono (la captura privilegiada no pasa de 16 kHz). Devuelve {política, AudioRecord}. */
    static Object[] abrirCaptura(Object am, int uid) throws Exception {
        AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
        Object mix = nuevoMix(reglaUid(uid, "MIX_ROLE_PLAYERS"), f, (Integer) campo(Class.forName("android.media.audiopolicy.AudioMix"), "ROUTE_FLAG_LOOP_BACK"));
        Object politica = registrar(am, mix);
        try {
            AudioRecord g = (AudioRecord) inv(politica, "createAudioRecordSink", mix);
            if (g == null) throw new IllegalStateException("createAudioRecordSink devolvió null");
            return new Object[]{politica, g};
        } catch (Throwable e) {
            try { inv(am, "unregisterAudioPolicy", politica); } catch (Throwable ignorado) {}
            throw e instanceof Exception ? (Exception) e : new Exception(e);
        }
    }

    /** Para el ayudante: audio que la app recibe como su micrófono, 48 kHz mono. Devuelve {política, AudioTrack}. */
    static Object[] abrirInyeccion(Object am, int uid) throws Exception {
        AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
        Object mix = nuevoMix(reglaUid(uid, "MIX_ROLE_INJECTOR"), f, (Integer) campo(Class.forName("android.media.audiopolicy.AudioMix"), "ROUTE_FLAG_LOOP_BACK"));
        Object politica = registrar(am, mix);
        try {
            AudioTrack t = (AudioTrack) inv(politica, "createAudioTrackSource", mix);
            if (t == null) throw new IllegalStateException("createAudioTrackSource devolvió null");
            return new Object[]{politica, t};
        } catch (Throwable e) {
            try { inv(am, "unregisterAudioPolicy", politica); } catch (Throwable ignorado) {}
            throw e instanceof Exception ? (Exception) e : new Exception(e);
        }
    }

    static void cerrarPolitica(Object am, Object politica) {
        if (politica != null) try { inv(am, "unregisterAudioPolicy", politica); } catch (Throwable ignorado) {}
    }

    // ---- piezas de la política ----
    static Object reglaUid(int uid, String rol) throws Exception {
        Class<?> rc = Class.forName("android.media.audiopolicy.AudioMixingRule");
        Object b = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder").getConstructor().newInstance();
        inv(b, "setTargetMixRole", campo(rc, rol));
        inv(b, "addMixRule", campo(rc, "RULE_MATCH_UID"), Integer.valueOf(uid));
        if (rol.equals("MIX_ROLE_PLAYERS")) permitirCapturaPrivilegiada(b);
        return inv(b, "build");
    }

    static Object reglaUsage() throws Exception {
        Class<?> rc = Class.forName("android.media.audiopolicy.AudioMixingRule");
        Object b = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder").getConstructor().newInstance();
        AudioAttributes aa = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build();
        inv(b, "addRule", aa, campo(rc, "RULE_MATCH_ATTRIBUTE_USAGE"));
        permitirCapturaPrivilegiada(b);
        return inv(b, "build");
    }

    /** Sin esto Android deja en silencio el audio de comunicación de voz (USAGE_VOICE_COMMUNICATION) al capturarlo. */
    static void permitirCapturaPrivilegiada(Object builderRegla) {
        for (String m : new String[]{"allowPrivilegedPlaybackCapture", "voiceCommunicationCaptureAllowed"}) {
            try { inv(builderRegla, m, Boolean.TRUE); p(m + "(true) aplicado"); }
            catch (Throwable e) { p(m + "(true) FALLÓ: " + causa(e)); }
        }
    }

    static Object nuevoMix(Object regla, AudioFormat f, int banderas) throws Exception {
        Class<?> bc = Class.forName("android.media.audiopolicy.AudioMix$Builder");
        Object b = null;
        for (Constructor<?> c : bc.getConstructors()) if (c.getParameterTypes().length == 1) b = c.newInstance(regla);
        if (b == null) throw new IllegalStateException("AudioMix.Builder sin constructor de 1 argumento");
        inv(b, "setFormat", f);
        inv(b, "setRouteFlags", banderas);
        return inv(b, "build");
    }

    static Object registrar(Object am, Object mix) throws Exception {
        Context ctx = Sondeo.contextoShell();
        Class<?> bc = Class.forName("android.media.audiopolicy.AudioPolicy$Builder");
        Object b = bc.getConstructor(Context.class).newInstance(ctx);
        inv(b, "setLooper", Looper.getMainLooper());
        inv(b, "addMix", mix);
        Object politica = inv(b, "build");
        Object r = inv(am, "registerAudioPolicy", politica);
        p("registerAudioPolicy → " + r + " (0 = éxito)");
        if (!(r instanceof Integer) || (Integer) r != 0) throw new IllegalStateException("registerAudioPolicy devolvió " + r);
        return politica;
    }

    // ---- utilidades ----
    static int uidDe(String paquete) {
        try {
            java.lang.Process pr = new ProcessBuilder("cmd", "package", "list", "packages", "-U", paquete).redirectErrorStream(true).start();
            java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(pr.getInputStream()));
            for (String l; (l = br.readLine()) != null; ) {
                if (l.startsWith("package:" + paquete + " ")) {
                    int i = l.indexOf("uid:");
                    if (i >= 0) return Integer.parseInt(l.substring(i + 4).trim().split("[ ,]")[0]);
                }
            }
        } catch (Exception e) { p("no pude averiguar el uid: " + e); }
        return -1;
    }

    static Object campo(Class<?> c, String nombre) {
        try { return c.getField(nombre).get(null); } catch (Exception e) { return "NO EXISTE (" + e.getClass().getSimpleName() + ")"; }
    }

    /** Invoca el primer método público con ese nombre y número de argumentos cuyos tipos acepten los dados. */
    static Object inv(Object o, String nombre, Object... a) throws Exception {
        for (Method m : o.getClass().getMethods()) {
            if (!m.getName().equals(nombre) || m.getParameterTypes().length != a.length) continue;
            Class<?>[] t = m.getParameterTypes();
            boolean ok = true;
            for (int i = 0; i < t.length && ok; i++) ok = acepta(t[i], a[i]);
            if (!ok) continue;
            try { return m.invoke(o, a); } catch (InvocationTargetException e) { throw (e.getCause() instanceof Exception) ? (Exception) e.getCause() : e; }
        }
        throw new NoSuchMethodException(o.getClass().getName() + "." + nombre + "/" + a.length);
    }

    static boolean acepta(Class<?> t, Object v) {
        if (v == null) return !t.isPrimitive();
        if (t.isInstance(v)) return true;
        if (t == int.class) return v instanceof Integer;
        if (t == boolean.class) return v instanceof Boolean;
        if (t == long.class) return v instanceof Long;
        return false;
    }

    static String causa(Throwable e) {
        StringBuilder b = new StringBuilder(String.valueOf(e));
        for (Throwable x = e.getCause(); x != null; x = x.getCause()) b.append(" ← ").append(x);
        StackTraceElement[] st = e.getStackTrace();
        for (int i = 0; i < Math.min(3, st.length); i++) b.append("\n    en ").append(st[i]);
        return b.toString();
    }

    static void p(String s) { Sondeo.p(s); }
}
