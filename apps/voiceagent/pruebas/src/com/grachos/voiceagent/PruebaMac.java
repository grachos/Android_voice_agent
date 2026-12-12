// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Lado de la app, en la Mac: Tokens contra un Worker falso y SesionGemini + ClienteWebSocket contra mock-live.mjs. */
public class PruebaMac {
    static int fallas = 0, pasan = 0;
    static final Object QUITAR = new Object();

    static void comprueba(boolean ok, String que) {
        System.out.println((ok ? "PASA  " : "FALLA ") + que);
        if (ok) pasan++; else fallas++;
    }

    public static void main(String[] a) throws Exception {
        int puertoMock = Integer.parseInt(a[0]);
        int puertoWorker = Integer.parseInt(a[1]);
        System.out.println("AVISO25=" + SesionGemini.sistemaAviso(25));
        pruebaUnidades();
        pruebaArchivoSecreto(a.length > 2 ? a[2] : System.getProperty("java.io.tmpdir"));
        pruebaAjustes();
        pruebaRuta();
        pruebaConfirmacion();
        pruebaMarcas();
        pruebaHueco();
        pruebaGrabacion(a.length > 2 ? a[2] : System.getProperty("java.io.tmpdir"));
        pruebaTopeTimbre();
        pruebaTokens(puertoWorker);
        pruebaSesion(puertoMock);
        pruebaSinServidor();
        pruebaRedAtorada();
        int malas = 0;
        for (String l : Bitacora.copia()) if (l.contains("falso-") || l.contains("secreto-falso")) { malas++; System.out.println("  línea con secreto: " + l); }
        comprueba(malas == 0, "la bitácora no trae token ni secreto (" + Bitacora.copia().size() + " líneas revisadas)");
        System.out.println("RESUMEN JAVA: " + pasan + " pasan, " + fallas + " fallan");
        System.exit(fallas == 0 ? 0 : 1);
    }

    static void pruebaUnidades() {
        comprueba(SesionGemini.Uri_encode("auth_tokens/abc_-9").equals("auth_tokens/abc_-9"), "token en la URL con la diagonal tal cual (espec §3)");
        comprueba(SesionGemini.Uri_encode("auth_tokens/a+b=c").equals("auth_tokens/a%2Bb%3Dc"), "lo raro del token sí se codifica");
        comprueba(Tokens.urlDeToken("https://h.example").equals("https://h.example/token"), "Worker sin ruta → /token");
        comprueba(Tokens.urlDeToken("https://h.example/").equals("https://h.example/token"), "Worker con «/» → /token");
        comprueba(Tokens.urlDeToken("https://h.example/token").equals("https://h.example/token"), "Worker con /token se respeta");
        comprueba(Tokens.esperaSegunTabla(429, "tope_minuto", "17") == 17, "tabla: tope_minuto espera retry-after");
        comprueba(Tokens.esperaSegunTabla(429, "tope_minuto", "600") == 60, "tabla: tope_minuto, 60 s como máximo");
        comprueba(Tokens.esperaSegunTabla(429, "tope_dia", "3600") == -1, "tabla: tope_dia no se reintenta");
        comprueba(Tokens.esperaSegunTabla(502, "cuota_gemini", null) == -1, "tabla: cuota_gemini no se reintenta");
        comprueba(Tokens.esperaSegunTabla(502, "gemini_sin_respuesta", null) == 2, "tabla: gemini_sin_respuesta, 2 s");
        comprueba(Tokens.esperaSegunTabla(503, "topes_no_disponibles", null) == 2, "tabla: topes_no_disponibles, 2 s");
        comprueba(Tokens.esperaSegunTabla(503, "sin_llave", null) == -1, "tabla: sin_llave no se reintenta");
        comprueba(Tokens.esperaSegunTabla(404, "no_existe", null) == -1, "tabla: no_existe no se reintenta");
        // 2.4: el pedido lleva el techo y el modo en la URL (manda) y en el cuerpo (para el Worker viejo).
        comprueba(Tokens.urlConParametros("https://h.example", "es", 3, "servicios").equals("https://h.example/token?idioma=es&max_min=3&modo=servicios"),
                "pedido: idioma, max_min y modo en la URL");
        comprueba(Tokens.urlConParametros("https://h.example/token?x=1", "en", 9, "Flexible").equals("https://h.example/token?x=1&idioma=en&max_min=5&modo=flexible"),
                "pedido: con consulta previa usa «&», el techo se topa en 5 y el modo se normaliza");
        comprueba(Tokens.urlConParametros("https://h.example", "fr", 0, "otro").endsWith("?idioma=es&max_min=1&modo=servicios"),
                "pedido: idioma raro → es, techo 0 → 1, modo raro → servicios");
        comprueba(Tokens.cuerpoDelPedido("es", 4, "persona", "", true).contains("\"direccion\":\"entrante\"")
                && !Tokens.cuerpoDelPedido("es", 4, "persona", "", false).contains("direccion")
                && Tokens.descripcionTarea("entrante", 10).contains("entrantes") && Tokens.descripcionTarea("", 0).contains("despliega"),
                "token: una llamada que Aria contesta pide el prompt de entrantes y la bitácora lo dice");
        comprueba(Tokens.cuerpoDelPedido("es", 4, "persona").equals("{\"idioma\":\"es\",\"max_min\":4,\"modo\":\"persona\"}"),
                "pedido: el mismo pedido en el cuerpo JSON");
        long ahora = System.currentTimeMillis();
        long fechaSrv = ahora - 7_000; // el reloj del Worker va 7 s atrás del cel
        String expira = java.time.Instant.ofEpochMilli(fechaSrv + 270_000).toString();
        long vence = Tokens.venceEnRelojDelCel(expira, fechaSrv, ahora);
        comprueba(vence == ahora + 269_000, "vida del token: se mide con el reloj del Worker (cabecera Date) y 1 s de colchón (" + (vence - ahora) + " ms)");
        comprueba(Tokens.venceEnRelojDelCel(expira, 0, ahora) == fechaSrv + 270_000, "vida del token: sin cabecera Date, el expira tal cual");
        comprueba(Tokens.venceEnRelojDelCel("", 0, ahora) == 0 && Tokens.venceEnRelojDelCel("mañana", fechaSrv, ahora) == 0, "vida del token: expira vacío o raro → 0 (no se sabe)");
        comprueba(Tokens.esperaSegunTabla(400, "max_min_invalido", null) == -1 && Tokens.esperaSegunTabla(500, "setup_faltante", null) == -1
                && Tokens.esperaSegunTabla(400, "modo_invalido", null) == -1 && Tokens.esperaSegunTabla(400, "idioma_invalido", null) == -1,
                "tabla: los errores nuevos del Worker no se reintentan");
        comprueba(Tokens.porQueNoReintento("max_min_invalido").startsWith("parámetro fuera de rango") && Tokens.porQueNoReintento("setup_faltante").contains("redesplegarlo"),
                "los errores nuevos traen su explicación en la bitácora");
        try {
            org.json.JSONArray d = new org.json.JSONArray()
                    .put(new org.json.JSONObject().put("modality", "TEXT").put("tokenCount", 4238))
                    .put(new org.json.JSONObject().put("modality", "AUDIO").put("tokenCount", 248));
            comprueba(SesionGemini.desglose(d).equals(" (texto 4238, audio 248)") && SesionGemini.desglose(null).isEmpty(),
                    "tokens por turno: desglose por modalidad:" + SesionGemini.desglose(d));
        } catch (org.json.JSONException e) {
            comprueba(false, "desglose: " + e);
        }
    }

    /** Ruta estricta (2.4): sin el appop no se marca, salvo el escape de laboratorio. */
    static void pruebaRuta() {
        comprueba(Ruta.ESTRICTA.equals(Ruta.decidir(true, false)), "ruta: con el appop, la estricta");
        comprueba(Ruta.ESTRICTA.equals(Ruta.decidir(true, true)), "ruta: con el appop, la estricta aunque pidan la clásica");
        comprueba(Ruta.NO_MARCAR.equals(Ruta.decidir(false, false)), "ruta: sin el appop y sin el escape, no se marca");
        comprueba(Ruta.CLASICA.equals(Ruta.decidir(false, true)), "ruta: sin el appop y con --es ruta_clasica 1, la clásica (aprox)");
    }

    /** Confirmación contra toques fantasma (2.4): dos toques en lugares distintos dentro de 3 s. */
    static void pruebaConfirmacion() {
        Confirmacion c = new Confirmacion();
        comprueba(c.confirmar(1000) == null, "confirmación: «Sí» sin nada armado no marca");
        comprueba(c.tocarBoton("llamar", 1000) && "llamar".equals(c.armado(1500)), "confirmación: el botón arma la orden");
        comprueba(c.restaMs(2000) == 2000, "confirmación: quedan 2 s a 1 s de armar (" + c.restaMs(2000) + ")");
        comprueba("llamar".equals(c.confirmar(3900)) && c.armado(3900) == null, "confirmación: «Sí» dentro de 3 s marca y desarma");
        c.tocarBoton("solo_marcar", 10_000);
        comprueba(c.confirmar(13_001) == null, "confirmación: «Sí» a los 3.001 s ya no marca");
        c.tocarBoton("llamar", 20_000);
        comprueba(!c.tocarBoton("llamar", 20_150) && c.armado(20_200) == null && c.confirmar(20_300) == null,
                "confirmación: un segundo toque en el MISMO botón cancela (ráfaga de fantasmas en un punto)");
        c.tocarBoton("llamar", 30_000);
        comprueba(c.tocarBoton("solo_marcar", 30_500) && "solo_marcar".equals(c.confirmar(31_000)), "confirmación: tocar el otro botón cambia la orden armada");
        c.tocarBoton("llamar", 40_000);
        comprueba(c.tocarBoton("llamar", 43_500), "confirmación: tocar el mismo botón después de vencer vuelve a armar");
        c.cancelar();
        comprueba(c.armado(43_600) == null && c.confirmar(43_700) == null, "confirmación: cancelar desarma");
        comprueba(Confirmacion.numeroLegible("5500000000").equals("55 0000 0000") && Confirmacion.numeroLegible("123").equals("123"),
                "confirmación: el número se muestra como 55 0000 0000");
    }

    /** Marcas de latencia (2.4): fin de la voz local → primer audio de Aria → bocina, por turno. */
    static void pruebaMarcas() {
        MarcasLatencia m = new MarcasLatencia(300);
        long t = 1_000_000;
        m.alEnviarTrama(t, 800);
        m.alEnviarTrama(t + 20, 1500);
        m.alEnviarTrama(t + 40, 300);  // justo en el umbral: todavía es voz
        m.alEnviarTrama(t + 60, 299);  // debajo del umbral: no mueve el fin de la voz
        m.alEnviarTrama(t + 80, 120);  // silencio
        java.util.List<String> l = m.alPrimerAudio(t + 40 + 1384);
        comprueba(l.size() == 2 && l.get(0).equals("Voz local: fin a las " + MarcasLatencia.hora(t + 40) + " (turno 1; RMS 300, umbral 300)."),
                "marcas: «Voz local: fin» con la última trama en o sobre el umbral (" + l + ")");
        comprueba(l.get(1).equals("Aria: primer audio del turno (+1384 ms desde el fin de la voz local)."),
                "marcas: «Aria: primer audio del turno (+1384 ms desde el fin de la voz local)»");
        byte[] primero = new byte[100], otro = new byte[100];
        m.primerTrozo(primero);
        m.primerTrozo(otro); // solo cuenta el primero del turno
        comprueba(m.alEscribirBocina(otro, t + 1500) == null, "marcas: la bocina no marca un trozo que no es el primero");
        String b = m.alEscribirBocina(primero, t + 40 + 1384 + 35);
        comprueba("Bocina: primer trozo del turno escrito (+35 ms desde que llegó).".equals(b), "marcas: la bocina marca el primer trozo (" + b + ")");
        comprueba(m.alEscribirBocina(primero, t + 2000) == null, "marcas: la bocina marca una sola vez por turno");
        java.util.List<String> l2 = m.alPrimerAudio(t + 9000);
        comprueba(l2.size() == 1 && l2.get(0).contains("sin voz local antes"), "marcas: un turno sin voz local nueva lo dice (" + l2 + ")");
        m.alEnviarTrama(t + 10_000, 5000);
        m.alFinDeVozGemini(t + 10_600);
        java.util.List<String> l3 = m.alPrimerAudio(t + 11_000);
        comprueba(l3.size() == 2 && l3.get(1).startsWith("Aria: primer audio del turno (+1000 ms desde el fin de la voz local) · +400 ms desde el fin de voz que marcó Gemini"),
                "marcas: también la distancia al ACTIVITY_END de Gemini (" + l3.get(1) + ")");
        comprueba(MarcasLatencia.limitar(10) == 50 && MarcasLatencia.limitar(99_999) == 20_000 && new MarcasLatencia(0).umbral() == 50,
                "marcas: el umbral se topa entre 50 y 20000");
    }

    /** Hueco del servidor (2.4): más de 1 s sin mensajes a media respuesta, con la cuenta de los 300 ms siguientes. */
    static void pruebaHueco() {
        HuecoServidor h = new HuecoServidor();
        long t = 5_000_000;
        comprueba(h.alMensaje(t) == null && h.alMensaje(t + 3000) == null && h.cerrarSiVencio(t + 4000) == null,
                "hueco: fuera de una respuesta, el silencio de Google no cuenta");
        h.empiezaRespuesta();
        h.alMensaje(t + 3100);
        h.alMensaje(t + 3300);
        comprueba(h.alMensaje(t + 5600) == null, "hueco: 2.3 s sin mensajes a media respuesta abre un hueco");
        h.alMensaje(t + 5650);
        h.alMensaje(t + 5700);
        h.alMensaje(t + 5790);
        h.alMensaje(t + 5840);
        comprueba(h.cerrarSiVencio(t + 5850) == null, "hueco: la línea espera a que pasen los 300 ms");
        String linea = h.alMensaje(t + 6000); // ya fuera de la ventana
        comprueba(linea != null && linea.startsWith("Hueco del servidor: 2.3 s sin mensajes de Google a media respuesta; siguiente mensaje a las ")
                && linea.endsWith("; 4 más en los 300 ms siguientes."), "hueco: duración, hora del siguiente y 4 más en 300 ms (" + linea + ")");
        h.terminaRespuesta(); // generationComplete
        comprueba(h.alMensaje(t + 9000) == null && h.cerrarSiVencio(t + 9500) == null, "hueco: después de generationComplete el silencio es normal");
        h.empiezaRespuesta();
        h.alMensaje(t + 9600);
        h.alMensaje(t + 11_000);
        String porVigilante = h.cerrarSiVencio(t + 12_000);
        comprueba(porVigilante != null && porVigilante.contains("1.4 s") && porVigilante.endsWith("; 0 más en los 300 ms siguientes."),
                "hueco: el vigilante anota el hueco aunque no lleguen más mensajes (" + porVigilante + ")");
        h.alMensaje(t + 13_000);
        comprueba(h.vaciar() != null && h.vaciar() == null, "hueco: al cerrar la sesión sale lo pendiente, una vez");
        comprueba(h.alMensaje(t + 13_500) == null && h.alMensaje(t + 14_400) == null && h.vaciar() == null, "hueco: 0.9 s no es hueco");
    }

    static int le32(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }

    /** ¿Cabecera WAV PCM16 mono a `rate` con `bytesPcm` de datos, y el archivo mide 44 + eso? */
    static boolean cabeceraWav(java.io.File f, int rate, int bytesPcm) throws Exception {
        byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
        return b.length == 44 + bytesPcm && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && le32(b, 4) == 36 + bytesPcm && b[8] == 'W' && b[12] == 'f' && le32(b, 24) == rate && le32(b, 28) == rate * 2
                && b[36] == 'd' && b[37] == 'a' && b[38] == 't' && b[39] == 'a' && le32(b, 40) == bytesPcm;
    }

    /** El tamaño de datos que dice la cabecera WAV (bytes 40–43). */
    static int tamDatos(java.io.File f) throws Exception {
        return le32(java.nio.file.Files.readAllBytes(f.toPath()), 40);
    }

    static byte[] lleno(int largo, int valor) {
        byte[] b = new byte[largo];
        java.util.Arrays.fill(b, (byte) valor);
        return b;
    }

    static java.util.List<String> lineas(java.io.File f) throws Exception {
        return java.nio.file.Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.UTF_8);
    }

    static boolean hayLinea(java.util.List<String> ls, String exacta) {
        return ls.contains(exacta);
    }

    /**
     * Grabación de la llamada (2.5), sin hilo y con un reloj falso: relleno con silencio según el reloj, cabeceras WAV
     * (también a media llamada), transcripción unida por hablante, carpetas que nunca se pisan, desborde de la cola y el
     * turno de contexto con turnComplete:false. Luego una vuelta con el hilo escritor real.
     */
    static void pruebaGrabacion(String carpetaBase) throws Exception {
        java.io.File base = new java.io.File(carpetaBase, "grabaciones");
        final long[] reloj = {7_000_000};
        final long t0 = reloj[0];
        Grabacion.Reloj r = () -> reloj[0];
        long pared = 1_761_600_000_000L;
        String nombre = new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", java.util.Locale.US).format(new java.util.Date(pared));
        comprueba(Grabacion.revisar(null) != null && Grabacion.revisar(base) == null && new java.io.File(base, "llamadas").isDirectory(),
                "grabación: revisar() sin carpeta da el motivo; con carpeta crea llamadas/ y dice que sí");
        Grabacion g = Grabacion.abrir(base, "Orden llamar · prueba en la Mac", pared, r, Grabacion.MAX_EN_COLA);
        java.io.File dir = new java.io.File(new java.io.File(base, "llamadas"), nombre);
        java.io.File fMic = new java.io.File(dir, Grabacion.ARCHIVO_MIC), fVoz = new java.io.File(dir, Grabacion.ARCHIVO_VOZ),
                fTexto = new java.io.File(dir, Grabacion.ARCHIVO_TEXTO);
        comprueba(g.carpeta.equals(dir) && cabeceraWav(fMic, 16_000, 0) && cabeceraWav(fVoz, 24_000, 0) && fTexto.isFile(),
                "grabación: carpeta " + nombre + " con las dos pistas vacías pero válidas y la transcripción");
        // Micrófono: 50 tramas de 20 ms seguidas (1.0 s), un hueco de 500 ms (se rellena) y luego 5 ms de vaivén (no).
        byte[] trama = lleno(640, 0x11);
        for (int k = 1; k <= 50; k++) {
            reloj[0] = t0 + 20L * k;
            g.microfono(trama, trama.length);
        }
        reloj[0] = t0 + 1520;
        g.microfono(trama, trama.length);
        reloj[0] = t0 + 1545;
        g.microfono(trama, 640);
        // Aria: un trozo de 0.5 s a los 200 ms (relleno de 0.2 s), otro pegado y uno adelantado (sin relleno).
        byte[] trozo = lleno(24_000, 0x22);
        reloj[0] = t0 + 200;
        g.persona(trozo);
        reloj[0] = t0 + 700;
        g.persona(trozo);
        reloj[0] = t0 + 730;
        g.persona(trozo);
        // Transcripción: fragmentos que se unen por hablante, un aviso «Sistema:» y dos interrupciones.
        reloj[0] = t0 + 100; g.texto("interlocutor", "¿Bue");
        reloj[0] = t0 + 150; g.texto("interlocutor", "no?");
        reloj[0] = t0 + 200; g.texto("persona", " Hola, soy");
        reloj[0] = t0 + 300; g.texto("persona", " Aria; esta llamada se está grab");
        reloj[0] = t0 + 350; g.texto("persona", "ando.");
        reloj[0] = t0 + 1200; g.finTurno(false);
        reloj[0] = t0 + 1300; g.sistema("Sistema: prueba de aviso.");
        reloj[0] = t0 + 1400; g.texto("persona", " Te decía");
        reloj[0] = t0 + 1450; g.finTurno(true);
        reloj[0] = t0 + 1500; g.finTurno(false); // el turnComplete que sigue a la interrupción: no escribe nada
        reloj[0] = t0 + 1600; g.texto("persona", " Otra");
        reloj[0] = t0 + 1640; g.texto("interlocutor", " Perdón");
        reloj[0] = t0 + 1660; g.finTurno(true);
        reloj[0] = t0 + 1900;
        comprueba(!g.atenderPendiente(), "grabación: sin cerrar, atenderPendiente() no cierra");
        comprueba(tamDatos(fMic) == 0 && fMic.length() > 44 && tamDatos(fVoz) == 0 && fVoz.length() > 44,
                "grabación: antes de 2 s las cabeceras siguen en 0 aunque ya hay audio (se reescriben cada 2 s)");
        reloj[0] = t0 + 2100;
        g.texto("interlocutor", " Sigo.");
        g.atenderPendiente();
        int micBytes = (16_000 + 8_000 + 320 + 320) * 2; // 50 tramas + 500 ms de relleno + 2 tramas
        int vozBytes = (4_800 + 3 * 12_000) * 2;         // 200 ms de relleno + 3 trozos de 0.5 s
        comprueba(cabeceraWav(fMic, 16_000, micBytes) && cabeceraWav(fVoz, 24_000, vozBytes),
                "grabación: a media llamada (pasados 2 s) las cabeceras ya dicen lo escrito: el WAV se oye aunque el proceso muera");
        byte[] mic = java.nio.file.Files.readAllBytes(fMic.toPath());
        boolean rellenoEnCeros = true, tramasIntactas = true;
        for (int i = 44 + 32_000; i < 44 + 48_000; i++) if (mic[i] != 0) rellenoEnCeros = false;
        for (int i = 44; i < 44 + 32_000; i++) if (mic[i] != 0x11) tramasIntactas = false;
        for (int i = 44 + 48_000; i < mic.length; i++) if (mic[i] != 0x11) tramasIntactas = false;
        comprueba(rellenoEnCeros && tramasIntactas, "grabación: el hueco de 500 ms del micrófono es silencio y las tramas quedan tal cual (5 ms de vaivén no se rellenan)");
        byte[] voz = java.nio.file.Files.readAllBytes(fVoz.toPath());
        boolean vozBien = true;
        for (int i = 44; i < 44 + 9_600; i++) if (voz[i] != 0) vozBien = false;
        for (int i = 44 + 9_600; i < voz.length; i++) if (voz[i] != 0x22) vozBien = false;
        comprueba(vozBien, "grabación: la voz de Aria empieza con 0.2 s de silencio y luego sus tres trozos, sin huecos inventados");
        reloj[0] = t0 + 2500;
        g.cerrar();
        g.microfono(trama, 640); // después de cerrar: se ignora
        g.texto("persona", "tarde");
        comprueba(g.atenderPendiente() && g.esperarCierre(10), "grabación: cerrar() deja cerrar al escritor y esperarCierre() lo confirma");
        comprueba(cabeceraWav(fMic, 16_000, micBytes) && cabeceraWav(fVoz, 24_000, vozBytes), "grabación: al cerrar, cabeceras finales y nada de lo que llegó tarde");
        java.util.List<String> ls = lineas(fTexto);
        String h = MarcasLatencia.hora(pared + 100);
        comprueba(ls.get(0).startsWith("Grabación de Android Voice Agent · empezó el ") && hayLinea(ls, "Orden llamar · prueba en la Mac"),
                "transcripción: encabezado con la fecha y la orden");
        comprueba(hayLinea(ls, "[+0.1 s · " + h + "] Interlocutor: ¿Bueno?"), "transcripción: fragmentos unidos, desfase y hora del cel (" + h + ")");
        comprueba(hayLinea(ls, "[+0.2 s · " + MarcasLatencia.hora(pared + 200) + "] Aria: Hola, soy Aria; esta llamada se está grabando."),
                "transcripción: el turno de Aria en una línea al terminar");
        comprueba(hayLinea(ls, "[+1.3 s · " + MarcasLatencia.hora(pared + 1300) + "] Sistema: prueba de aviso."), "transcripción: los avisos Sistema van sin nombre de hablante");
        comprueba(hayLinea(ls, "[+1.4 s · " + MarcasLatencia.hora(pared + 1400) + "] Aria: Te decía [interrumpida]"), "transcripción: turno interrumpido marcado");
        int iOtra = ls.indexOf("[+1.6 s · " + MarcasLatencia.hora(pared + 1600) + "] Aria: Otra");
        int iPerdon = ls.indexOf("[+1.6 s · " + MarcasLatencia.hora(pared + 1640) + "] Interlocutor: Perdón");
        int iMarca = ls.indexOf("[+1.7 s · " + MarcasLatencia.hora(pared + 1660) + "] [Aria interrumpida]");
        comprueba(iOtra > 0 && iPerdon == iOtra + 1 && iMarca == iPerdon + 1,
                "transcripción: si la voz del interlocutor llega antes que el aviso de Google, la interrupción va en su propia línea (" + iOtra + "," + iPerdon + "," + iMarca + ")");
        comprueba(hayLinea(ls, "[+2.1 s · " + MarcasLatencia.hora(pared + 2100) + "] Interlocutor: Sigo.") && !String.join("\n", ls).contains("tarde"),
                "transcripción: lo pendiente se escribe al cerrar; lo que llega después no");
        comprueba(ls.get(ls.size() - 1).equals("Fin de la grabación: +2.5 s. Micrófono 1.5 s, Aria 1.7 s."), "transcripción: cierre con la duración de las pistas (" + ls.get(ls.size() - 1) + ")");
        String cierre = null;
        for (String l : Bitacora.copia()) if (l.startsWith("Grabación cerrada en " + dir.getPath())) cierre = l;
        comprueba(cierre != null && cierre.contains("micrófono 1.5 s (0.5 s de silencio de relleno), Aria 1.7 s (0.2 s de relleno), 8 líneas de transcripción.")
                && !cierre.contains("tiraron"), "bitácora: resumen al cerrar (" + cierre + ")");
        // Carpetas: misma hora → sufijo _2; una carpeta que ya existía (con algo adentro) queda intacta.
        long pared2 = pared + 60_000;
        String nombre2 = new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", java.util.Locale.US).format(new java.util.Date(pared2));
        java.io.File previa = new java.io.File(new java.io.File(base, "llamadas"), nombre2);
        comprueba(previa.mkdir(), "grabación: preparo una carpeta que ya existe");
        java.nio.file.Files.write(new java.io.File(previa, "de-antes.txt").toPath(), "no me toques".getBytes("UTF-8"));
        long antes = fMic.length();
        Grabacion g2 = null, g3 = null;
        try {
            g2 = Grabacion.abrir(base, "", pared, r, Grabacion.MAX_EN_COLA);
            g3 = Grabacion.abrir(base, "", pared2, r, Grabacion.MAX_EN_COLA);
        } catch (java.io.IOException e) {
            System.out.println("  abrir() lanzó: " + e.getMessage());
        }
        comprueba(g2 != null && g3 != null && g2.carpeta.getName().equals(nombre + "_2") && g3.carpeta.getName().equals(nombre2 + "_2"),
                "grabación: nunca pisa una carpeta: misma hora → _2 y carpeta ajena → _2 ("
                + (g2 == null ? "-" : g2.carpeta.getName()) + ", " + (g3 == null ? "-" : g3.carpeta.getName()) + ")");
        comprueba(fMic.length() == antes && cabeceraWav(fMic, 16_000, micBytes) && previa.list().length == 1
                && "no me toques".equals(new String(java.nio.file.Files.readAllBytes(new java.io.File(previa, "de-antes.txt").toPath()), "UTF-8")),
                "grabación: la grabación anterior y la carpeta ajena siguen intactas");
        if (g2 != null) { g2.cerrar(); g2.atenderPendiente(); }
        if (g3 != null) { g3.cerrar(); g3.atenderPendiente(); }
        java.io.File noCarpeta = new java.io.File(carpetaBase, "no-es-carpeta.txt");
        java.nio.file.Files.write(noCarpeta.toPath(), new byte[]{1});
        boolean lanzo = false;
        try {
            Grabacion.abrir(noCarpeta, "", pared, r, Grabacion.MAX_EN_COLA);
        } catch (java.io.IOException e) {
            lanzo = true;
        }
        comprueba(lanzo && Grabacion.revisar(noCarpeta) != null, "grabación: si no se puede crear la carpeta, revisar() lo dice y abrir() lanza IOException");
        // Desborde: con una cola de 1000 bytes, la segunda trama ya no cabe; se avisa una vez y el total sale al cerrar.
        Grabacion g4 = Grabacion.abrir(base, "", pared + 120_000, r, 1000);
        g4.microfono(trama, 640);
        g4.microfono(trama, 640);
        g4.microfono(trama, 640);
        g4.atenderPendiente();
        g4.microfono(trama, 640); // ya hay lugar otra vez
        g4.cerrar();
        g4.atenderPendiente();
        int avisos = 0;
        String cierre4 = null;
        for (String l : Bitacora.copia()) {
            if (l.startsWith("Grabación: el disco no da abasto")) avisos++;
            if (l.startsWith("Grabación cerrada en " + g4.carpeta.getPath())) cierre4 = l;
        }
        comprueba(avisos == 1 && g4.bytesTirados() == 1280 && cabeceraWav(new java.io.File(g4.carpeta, Grabacion.ARCHIVO_MIC), 16_000, 1280)
                && cierre4 != null && cierre4.contains("se tiraron 1280 bytes"), "grabación: la cola llena tira audio, avisa una vez y lo suma al cerrar (" + avisos + ", " + cierre4 + ")");
        // El aviso para Aria: clientContent sin turnComplete; los avisos de siempre siguen con turnComplete:true.
        String ctx = SesionGemini.jsonTurnoTexto(Grabacion.TEXTO_AVISO, false);
        comprueba(ctx.equals("{\"clientContent\":{\"turns\":[{\"role\":\"user\",\"parts\":[{\"text\":\"Sistema: esta llamada se está grabando; avísalo al presentarte.\"}]}],\"turnComplete\":false}}"),
                "contexto de grabación: clientContent con turnComplete:false (" + ctx + ")");
        org.json.JSONObject cc = new org.json.JSONObject(SesionGemini.jsonTurnoTexto("Sistema: x", true)).optJSONObject("clientContent");
        comprueba(cc != null && cc.optBoolean("turnComplete", false), "los avisos Sistema de siempre siguen con turnComplete:true");
        comprueba(Grabacion.mencionaGrabacion(" esta llamada se está grabando") && Grabacion.mencionaGrabacion("GRABACIÓN")
                && !Grabacion.mencionaGrabacion("hola, soy Aria") && !Grabacion.mencionaGrabacion(null),
                "grabación: detecta cuándo Aria menciona la grabación");
        // Con el hilo escritor de verdad (reloj del sistema): lo encolado llega entero y el hilo termina.
        Grabacion g5 = Grabacion.abrir(base, "", pared + 180_000);
        for (int k = 0; k < 10; k++) g5.microfono(trama, 640);
        g5.persona(trozo);
        g5.texto("persona", " Hola.");
        g5.finTurno(false);
        g5.cerrar();
        boolean cerro = g5.esperarCierre(3000);
        Thread.sleep(50);
        boolean vivo = false;
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.isAlive() && t.getName().equals("graba-llamada")) vivo = true;
        java.util.List<String> ls5 = lineas(new java.io.File(g5.carpeta, Grabacion.ARCHIVO_TEXTO));
        boolean hola = false;
        for (String l : ls5) if (l.endsWith("] Aria: Hola.")) hola = true;
        java.io.File m5 = new java.io.File(g5.carpeta, Grabacion.ARCHIVO_MIC), v5 = new java.io.File(g5.carpeta, Grabacion.ARCHIVO_VOZ);
        // Con el reloj de verdad puede haber un poco de relleno si la Mac se tarda: se pide al menos lo encolado.
        comprueba(cerro && !vivo && tamDatos(m5) == m5.length() - 44 && tamDatos(m5) >= 6400
                && tamDatos(v5) == v5.length() - 44 && tamDatos(v5) >= 24_000 && hola,
                "grabación con su hilo: todo lo encolado queda en disco, cabeceras finales y el hilo «graba-llamada» termina");
    }

    /** importar_secreto: leer recortado, validar, sobrescribir con ceros del mismo tamaño y dejar vacío (sin borrar). */
    static void pruebaArchivoSecreto(String carpeta) throws Exception {
        java.io.File f = new java.io.File(carpeta, "secreto.txt");
        String contenido = "  abcdefghijklmnop-1234567890_XYZ\n";
        java.nio.file.Files.write(f.toPath(), contenido.getBytes("UTF-8"));
        long largo = f.length();
        String leido = ArchivoSecreto.leer(f);
        comprueba("abcdefghijklmnop-1234567890_XYZ".equals(leido), "secreto.txt: se lee recortado");
        comprueba(ArchivoSecreto.valido(leido), "secreto.txt: el contenido cabe en X-Device-Secret");
        comprueba(ArchivoSecreto.sobrescribirConCeros(f, largo), "secreto.txt: sobrescrito con ceros");
        byte[] despues = java.nio.file.Files.readAllBytes(f.toPath());
        boolean ceros = despues.length == largo;
        for (byte b : despues) if (b != 0) ceros = false;
        comprueba(ceros, "secreto.txt: mismo tamaño (" + despues.length + " bytes) y todo en ceros");
        comprueba(ArchivoSecreto.vaciar(f) && f.isFile() && f.length() == 0, "secreto.txt: queda vacío y sigue existiendo (no se borra)");
        comprueba(ArchivoSecreto.leer(f) == null, "secreto.txt vacío: no hay nada que importar");
        comprueba(!ArchivoSecreto.valido("con espacio adentro 12345") && !ArchivoSecreto.valido("corto") && !ArchivoSecreto.valido(null),
                "contenido con espacios, corto o nulo: no se acepta");
        java.nio.file.Files.write(f.toPath(), new byte[ArchivoSecreto.MAXIMO_BYTES + 1]);
        comprueba(ArchivoSecreto.leer(f) == null, "archivo de más de 4096 bytes: no se lee");
        ArchivoSecreto.vaciar(f);
        comprueba(ArchivoSecreto.leer(new java.io.File(carpeta, "no-existe.txt")) == null, "archivo que no existe: null");
    }

    /** Preferencias en memoria: el mismo contrato que SharedPreferences para lo que usan Ajustes y Tokens. */
    static final class ContextoFalso extends android.content.Context {
        final java.util.Map<String, java.util.Map<String, Object>> archivos = new java.util.HashMap<>();
        String ultimoArchivo;
        @Override public android.content.SharedPreferences getSharedPreferences(String nombre, int modo) {
            ultimoArchivo = nombre;
            final java.util.Map<String, Object> m = archivos.computeIfAbsent(nombre, k -> new java.util.HashMap<>());
            return new android.content.SharedPreferences() {
                public String getString(String k, String d) { Object v = m.get(k); return v instanceof String ? (String) v : d; }
                public int getInt(String k, int d) { Object v = m.get(k); return v instanceof Integer ? (Integer) v : d; }
                public boolean getBoolean(String k, boolean d) { Object v = m.get(k); return v instanceof Boolean ? (Boolean) v : d; }
                public Editor edit() {
                    final java.util.Map<String, Object> cambios = new java.util.HashMap<>();
                    return new Editor() {
                        public Editor putString(String k, String v) { cambios.put(k, v); return this; }
                        public Editor putInt(String k, int v) { cambios.put(k, v); return this; }
                        public Editor putBoolean(String k, boolean v) { cambios.put(k, v); return this; }
                        public Editor remove(String k) { cambios.put(k, QUITAR); return this; }
                        private void aplicar() { for (java.util.Map.Entry<String, Object> e : cambios.entrySet()) { if (e.getValue() == QUITAR) m.remove(e.getKey()); else m.put(e.getKey(), e.getValue()); } }
                        public void apply() { aplicar(); }
                        public boolean commit() { aplicar(); return true; }
                    };
                }
            };
        }
    }

    /** Lo que `config` deja guardado para que `llamar` funcione sin la Mac. */
    static void pruebaAjustes() {
        ContextoFalso c = new ContextoFalso();
        comprueba(Ajustes.worker(c).isEmpty() && Ajustes.maxMin(c) == 3, "sin config: sin Worker y techo de 3 min");
        comprueba(Ajustes.maxTimbre(c) == 20, "sin config: tope de timbre de 20 s (desde DIALING ≈ 15 s de timbre)");
        comprueba("servicios".equals(Ajustes.modo(c)), "sin config: modo servicios");
        comprueba(Ajustes.guardarWorker(c, "https://android-voice-agent-token.tu-subdominio.workers.dev/token")
                && "https://android-voice-agent-token.tu-subdominio.workers.dev/token".equals(Ajustes.worker(c)), "la URL del Worker queda guardada");
        comprueba(Ajustes.guardarMaxMin(c, 3) && Ajustes.maxMin(c) == 3, "el techo queda guardado");
        Ajustes.guardarMaxMin(c, 10);
        comprueba(Ajustes.maxMin(c) == 5, "un techo de 10 se guarda como 5 (tope)");
        Ajustes.guardarMaxMin(c, 0);
        comprueba(Ajustes.maxMin(c) == 1, "un techo de 0 se guarda como 1");
        comprueba(Ajustes.esWorkerValido("https://android-voice-agent-token.tu-subdominio.workers.dev/token") && !Ajustes.esWorkerValido("http://android-voice-agent-token.tu-subdominio.workers.dev/token")
                && !Ajustes.esWorkerValido("https://") && !Ajustes.esWorkerValido("ftp://x/token"), "Worker válido solo con https:// y host");
        comprueba(Tokens.guardarSecretoYa(c, "abcdefghijklmnop-1234567890_XYZ") && "abcdefghijklmnop-1234567890_XYZ".equals(Tokens.secreto(c)),
                "el secreto importado queda en las preferencias");
        comprueba(Ajustes.guardarMaxTimbre(c, 20) && Ajustes.maxTimbre(c) == 20, "el tope de timbre queda guardado");
        Ajustes.guardarMaxTimbre(c, 100);
        comprueba(Ajustes.maxTimbre(c) == 60, "un tope de timbre de 100 s se guarda como 60");
        Ajustes.guardarMaxTimbre(c, 1);
        comprueba(Ajustes.maxTimbre(c) == 5, "un tope de timbre de 1 s se guarda como 5");
        comprueba(Ajustes.guardarModo(c, " Flexible ") && "flexible".equals(Ajustes.modo(c)), "el modo queda guardado (normalizado)");
        comprueba(!Ajustes.guardarModo(c, "libre") && "flexible".equals(Ajustes.modo(c)), "un modo que no existe no se guarda ni borra el anterior");
        comprueba(Ajustes.normalizarModo("PERSONA").equals("persona") && Ajustes.normalizarModo("") == null && Ajustes.modoOPorDefecto(null).equals("servicios"),
                "modos: persona, servicios y flexible; lo demás → servicios");
        pruebaPerfilAudio(c);
        pruebaAyudante();
        pruebaAdbLocal();
        pruebaUiWhatsapp();
        try { pruebaCampana(); } catch (Exception e) { comprueba(false, "campaña: excepción " + e); }
        try { pruebaEntrantes(); } catch (Exception e) { comprueba(false, "entrantes: excepción " + e); }
        try { pruebaPrompts(); } catch (Exception e) { comprueba(false, "prompts: excepción " + e); }
        comprueba(c.archivos.size() == 1 && c.archivos.containsKey("persona_llamadas"), "Ajustes y Tokens usan el mismo archivo de preferencias");
    }

    /** Conexión con el ayudante sin root, contra un ayudante FALSO que habla el mismo protocolo (no es un celular). */
    static void pruebaAyudante() {
        try {
            final String token = "tok0123456789abcdef0123456789abcdef";
            final java.net.ServerSocket ss = new java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"));
            final int puerto = ss.getLocalPort();
            final java.io.ByteArrayOutputStream recibidoU = new java.io.ByteArrayOutputStream();
            final AtomicInteger tramasF = new AtomicInteger(), tramasX = new AtomicInteger();
            final CountDownLatch fin = new CountDownLatch(1);
            Thread falso = new Thread(() -> {
                try {
                    for (int vez = 0; vez < 2; vez++) {
                        java.net.Socket s = ss.accept();
                        java.io.DataInputStream in = new java.io.DataInputStream(s.getInputStream());
                        java.io.DataOutputStream out = new java.io.DataOutputStream(s.getOutputStream());
                        StringBuilder sb = new StringBuilder();
                        for (int ch; (ch = in.read()) >= 0 && ch != '\n'; ) sb.append((char) ch);
                        if (!sb.toString().equals("HOLA " + token)) { out.write("NO token\n".getBytes()); out.flush(); s.close(); continue; }
                        out.write("OK\n".getBytes()); out.flush();
                        for (int i = 0; i < 3; i++) { // 3 tramas de 20 ms con un patrón conocido
                            byte[] d = new byte[640]; for (int k = 0; k < d.length; k++) d[k] = (byte) (i * 7 + k);
                            out.writeByte('D'); out.writeShort(d.length); out.write(d);
                        }
                        out.flush();
                        for (;;) {
                            int t = in.read();
                            if (t < 0) break;
                            int n = in.readUnsignedShort();
                            byte[] d = new byte[n]; in.readFully(d);
                            if (t == 'U') synchronized (recibidoU) { recibidoU.write(d, 0, n); }
                            else if (t == 'F') tramasF.incrementAndGet();
                            else if (t == 'X') { tramasX.incrementAndGet(); break; }
                        }
                        s.close();
                    }
                } catch (Exception e) { System.out.println("ayudante falso: " + e); }
                fin.countDown();
            }, "ayudante-falso");
            falso.setDaemon(true);
            falso.start();

            String mal = null;
            try { com.grachos.voiceagent.audio.ConexionAyudante.tomar("otro-token-distinto-de-32-caracteres", puerto, null); }
            catch (java.io.IOException e) { mal = e.getMessage(); }
            comprueba(mal != null && mal.contains("NO token"), "ayudante: con un token que no es el suyo no entra («" + mal + "»)");

            com.grachos.voiceagent.audio.ConexionAyudante c1 = com.grachos.voiceagent.audio.ConexionAyudante.tomar(token, puerto, null);
            com.grachos.voiceagent.audio.ConexionAyudante c2 = com.grachos.voiceagent.audio.ConexionAyudante.tomar(token, puerto, null);
            comprueba(c1 == c2 && c1.viva(), "ayudante: la fuente y el sumidero comparten una sola conexión");
            byte[] b = new byte[1000];
            comprueba(c1.leer(b, 0, 1000) == 1000, "ayudante: leer(1000) junta tramas de 640 y devuelve exactamente 1000 bytes");
            boolean patron = true;
            for (int k = 0; k < 1000; k++) { int tr = k / 640, off = k % 640; if (b[k] != (byte) (tr * 7 + off)) patron = false; }
            comprueba(patron, "ayudante: el audio de la bajada llega entero y en orden");
            byte[] voz = new byte[10001]; for (int k = 0; k < voz.length; k++) voz[k] = (byte) k;
            comprueba(c1.escribir(voz, 0, voz.length) == voz.length, "ayudante: escribir devuelve lo pedido");
            c1.vaciar();
            com.grachos.voiceagent.audio.ConexionAyudante.soltar(c1);
            comprueba(c1.viva(), "ayudante: al soltar una pieza la conexión sigue (la otra la usa)");
            com.grachos.voiceagent.audio.ConexionAyudante.soltar(c2);
            comprueba(fin.await(3, TimeUnit.SECONDS) || tramasX.get() == 1, "ayudante: al soltar la última se avisa con «X» y se cierra");
            Thread.sleep(200);
            synchronized (recibidoU) {
                byte[] r = recibidoU.toByteArray();
                boolean igual = r.length == 10000;
                for (int k = 0; igual && k < r.length; k++) if (r[k] != (byte) k) igual = false;
                comprueba(igual && tramasF.get() == 1 && tramasX.get() == 1,
                        "ayudante: la subida llega en tramas pares, sin perder ni repetir (10000 B), con 1 «F» y 1 «X»");
            }
            ss.close();
        } catch (Exception e) {
            comprueba(false, "ayudante: prueba falló con " + e);
        }
    }

    // ---- adbd FALSO para probar AdbLocal ----
    static int leeLE(byte[] h, int o) { return (h[o] & 0xff) | (h[o + 1] & 0xff) << 8 | (h[o + 2] & 0xff) << 16 | (h[o + 3] & 0xff) << 24; }
    static void adbEscribe(java.io.OutputStream o, int cmd, int a0, int a1, byte[] d) throws Exception {
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(a0).putInt(a1).putInt(d.length).putInt(0).putInt(cmd ^ 0xffffffff);
        o.write(h.array()); o.write(d); o.flush();
    }
    /** {cmd, a0, a1, datos} */
    static Object[] adbLee(java.io.DataInputStream in) throws Exception {
        byte[] h = new byte[24]; in.readFully(h);
        byte[] d = new byte[leeLE(h, 12)]; in.readFully(d);
        return new Object[]{leeLE(h, 0), leeLE(h, 4), leeLE(h, 8), d};
    }

    /** AdbLocal contra un «adbd» falso que verifica la firma, el formato de la llave pública y el servicio shell. */
    static void pruebaAdbLocal() {
        try {
            final java.net.ServerSocket ss = new java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"));
            final java.security.interfaces.RSAPublicKey[] conocida = {null};
            final String[] fallo = {null};
            final int[] vistas = {0, 0}; // [0] pidió aceptar llave, [1] entró con llave conocida
            Thread falso = new Thread(() -> {
                try {
                    for (int vez = 0; vez < 2; vez++) {
                        java.net.Socket sk = ss.accept();
                        java.io.DataInputStream in = new java.io.DataInputStream(sk.getInputStream());
                        java.io.OutputStream out = sk.getOutputStream();
                        Object[] m = adbLee(in);
                        if ((Integer) m[0] != 0x4e584e43) { fallo[0] = "no empezó con CNXN"; break; }
                        byte[] token = new byte[20]; new java.security.SecureRandom().nextBytes(token);
                        adbEscribe(out, 0x48545541, 1, 0, token);
                        m = adbLee(in);
                        byte[] firma = (byte[]) m[3];
                        boolean ok = false;
                        if (conocida[0] != null) {
                            java.security.Signature v = java.security.Signature.getInstance("NONEwithRSA");
                            v.initVerify(conocida[0]);
                            v.update(new byte[]{0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14}); v.update(token);
                            ok = v.verify(firma);
                        }
                        if (ok) vistas[1]++;
                        else {
                            adbEscribe(out, 0x48545541, 1, 0, token);
                            m = adbLee(in);
                            if ((Integer) m[1] != 3) { fallo[0] = "esperaba la llave pública"; break; }
                            String b64 = new String((byte[]) m[3], "US-ASCII").split(" ")[0];
                            byte[] st = java.util.Base64.getDecoder().decode(b64);
                            byte[] nb = new byte[256], rrb = new byte[256];
                            for (int i = 0; i < 256; i++) { nb[255 - i] = st[8 + i]; rrb[255 - i] = st[8 + 256 + i]; }
                            java.math.BigInteger n = new java.math.BigInteger(1, nb), rr = new java.math.BigInteger(1, rrb);
                            java.math.BigInteger e = java.math.BigInteger.valueOf(leeLE(st, 8 + 512));
                            int n0 = leeLE(st, 4);
                            boolean formato = leeLE(st, 0) == 64 && st.length == 524
                                    && ((long) n0 * (n.longValue() & 0xffffffffL) & 0xffffffffL) == 0xffffffffL
                                    && rr.equals(java.math.BigInteger.ONE.shiftLeft(4096).mod(n)) && e.intValue() == 65537;
                            java.security.interfaces.RSAPublicKey pub = (java.security.interfaces.RSAPublicKey)
                                    java.security.KeyFactory.getInstance("RSA").generatePublic(new java.security.spec.RSAPublicKeySpec(n, e));
                            java.security.Signature v = java.security.Signature.getInstance("NONEwithRSA");
                            v.initVerify(pub);
                            v.update(new byte[]{0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14}); v.update(token);
                            if (!v.verify(firma)) { fallo[0] = "la firma del token no verifica con la llave enviada"; break; }
                            if (!formato) { fallo[0] = "el formato de la llave pública de adb no cuadra"; break; }
                            conocida[0] = pub; vistas[0]++;
                        }
                        adbEscribe(out, 0x4e584e43, 0x01000001, 4096, "device::\0".getBytes());
                        m = adbLee(in);
                        String svc = new String((byte[]) m[3], "UTF-8");
                        if ((Integer) m[0] != 0x4e45504f || !svc.equals("shell:echo hola\0")) { fallo[0] = "OPEN inesperado: " + svc; break; }
                        adbEscribe(out, 0x59414b4f, 7, (Integer) m[1], new byte[0]);
                        adbEscribe(out, 0x45545257, 7, (Integer) m[1], "ho".getBytes());
                        adbLee(in); // OKAY
                        adbEscribe(out, 0x45545257, 7, (Integer) m[1], "la\n".getBytes());
                        adbLee(in); // OKAY
                        adbEscribe(out, 0x45534c43, 7, (Integer) m[1], new byte[0]);
                        sk.close();
                    }
                } catch (Exception e) { fallo[0] = "adbd falso: " + e; }
            }, "adbd-falso");
            falso.setDaemon(true);
            falso.start();
            java.io.File llave = java.io.File.createTempFile("adblocal", ".key"); llave.delete();
            String r1 = com.grachos.voiceagent.audio.AdbLocal.ejecutar(llave, "127.0.0.1", ss.getLocalPort(), "echo hola", 3000, null);
            comprueba(fallo[0] == null && vistas[0] == 1, "adb local: primera vez firma el token y manda su llave pública en formato adb (" + fallo[0] + ")");
            comprueba(r1.equals("hola\n"), "adb local: devuelve la salida del comando completa («" + r1.replace("\n", "\\n") + "»)");
            String r2 = com.grachos.voiceagent.audio.AdbLocal.ejecutar(llave, "127.0.0.1", ss.getLocalPort(), "echo hola", 3000, null);
            falso.join(3000);
            comprueba(fallo[0] == null && vistas[1] == 1 && vistas[0] == 1 && r2.equals("hola\n"), "adb local: la llave se guarda y la segunda vez entra sin pedir aceptar (" + fallo[0] + ")");
            String sin = null;
            ss.close();
            try { com.grachos.voiceagent.audio.AdbLocal.ejecutar(llave, "127.0.0.1", 1, "echo", 1000, null); }
            catch (java.io.IOException e) { sin = e.getClass().getSimpleName(); }
            comprueba(sin != null && sin.contains("Connect"), "adb local: sin adbd en TCP falla con ConnectException (" + sin + ")");
            llave.delete();
        } catch (Exception e) {
            comprueba(false, "adb local: prueba falló con " + e);
        }
    }

    /** UiWhatsapp con volcados parecidos a los reales del A07 (chat de un negocio, menú de llamada, llamada en curso). */
    static byte[] xlsxFalso() throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(bo)) {
            String ns = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";
            z.putNextEntry(new java.util.zip.ZipEntry("xl/sharedStrings.xml"));
            z.write(("<sst " + ns + "><si><t>Nombre</t></si><si><t>Teléfono</t></si><si><t>Deuda</t></si><si><t>Ana</t></si><si><r><t>Luis </t></r><r><t>Pérez</t></r></si></sst>").getBytes("UTF-8"));
            z.closeEntry();
            z.putNextEntry(new java.util.zip.ZipEntry("xl/worksheets/sheet1.xml"));
            z.write(("<worksheet " + ns + "><sheetData>"
                    + "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c><c r=\"C1\" t=\"s\"><v>2</v></c></row>"
                    + "<row r=\"2\"><c r=\"A2\" t=\"s\"><v>3</v></c><c r=\"B2\"><v>5.73117257953E11</v></c><c r=\"C2\"><v>150000</v></c></row>"
                    + "<row r=\"3\"><c r=\"A3\" t=\"s\"><v>4</v></c><c r=\"C3\"><v>20</v></c></row>"
                    + "<row r=\"4\"><c r=\"A4\" t=\"inlineStr\"><is><t>Eva</t></is></c><c r=\"B4\" t=\"inlineStr\"><is><t>311 725 7953</t></is></c></row>"
                    + "</sheetData></worksheet>").getBytes("UTF-8"));
            z.closeEntry();
        }
        return bo.toByteArray();
    }

    static void pruebaEntrantes() {
        comprueba(Entrantes.mismoNumero("+57 311 725 7953", "3117257953") && Entrantes.mismoNumero("0057-3117257953", "573117257953"),
                "entrantes: el mismo número con +57, 0057, espacios o guiones cuenta como el mismo");
        comprueba(!Entrantes.mismoNumero("3117257953", "3117257954") && !Entrantes.mismoNumero("123", "123") && !Entrantes.mismoNumero(null, "3117257953"),
                "entrantes: números distintos, muy cortos o nulos no coinciden");
        String lista = "3117257953, 3001112233;\n+57 320 000 0000";
        comprueba(Entrantes.permitido("+573001112233", lista, false) && Entrantes.permitido("3200000000", lista, false) && Entrantes.permitido("573117257953", lista, false),
                "entrantes: contesta a quien está en la lista (coma, punto y coma, salto de línea)");
        comprueba(!Entrantes.permitido("3109998877", lista, false) && !Entrantes.permitido("", lista, false) && !Entrantes.permitido(null, lista, false),
                "entrantes: a los que no están en la lista y a los ocultos no, salvo «cualquiera»");
        comprueba(!Entrantes.permitido("3117257953", "", false) && !Entrantes.permitido("3117257953", null, false),
                "entrantes: con la lista vacía y sin «cualquiera» no contesta a nadie");
        comprueba(Entrantes.permitido("", "", true) && Entrantes.permitido("3109998877", "", true), "entrantes: «cualquiera» contesta a todos, también ocultos");
        String dos = "[Call id=a, state=ACTIVE, tpac=ComponentInfo{com.whatsapp.w4b/com.whatsapp.w4b}, ***\n[Call id=b, state=RINGING, tpac=ComponentInfo{com.whatsapp/com.whatsapp}, ***";
        comprueba("ACTIVE".equals(UiWhatsapp.estadoTelecom(dos, "com.whatsapp.w4b")) && "RINGING".equals(UiWhatsapp.estadoTelecom(dos, "com.whatsapp"))
                && UiWhatsapp.estadoTelecom(dos.split("\n")[0], "com.whatsapp") == null,
                "WhatsApp doble: Telecom distingue el normal del Business (cada uno ve solo su llamada)");
        comprueba(Entrantes.esAccionContestar("Contestar") && Entrantes.esAccionContestar(" Answer ") && Entrantes.esAccionContestar("responder")
                && !Entrantes.esAccionContestar("Rechazar") && !Entrantes.esAccionContestar("Colgar") && !Entrantes.esAccionContestar(null),
                "entrantes WhatsApp: solo el botón «Contestar» (español/inglés) cuenta, no «Rechazar» ni «Colgar»");
        comprueba(Entrantes.permitido(Entrantes.llamanteDeTitulo("\u202a+57 311 725 7953\u202c"), "3117257953", false)
                && !Entrantes.permitido(Entrantes.llamanteDeTitulo("María"), "3117257953", false) && Entrantes.permitido(Entrantes.llamanteDeTitulo("María"), "", true),
                "entrantes WhatsApp: el título con marcas invisibles se compara como número; un nombre sin número solo pasa con «cualquiera»");
        ContextoFalso c = new ContextoFalso();
        comprueba(!Ajustes.entrantesActivo(c) && Ajustes.entrantesLista(c).isEmpty() && !Ajustes.entrantesCualquiera(c)
                && Ajustes.entrantesTimbres(c) == 3 && Ajustes.entrantesMaxDia(c) == 5 && Ajustes.entrantesHoy(c) == 0,
                "entrantes: de fábrica está apagado, sin lista, 3 timbres y 5 al día");
        Ajustes.guardarEntrantes(c, true, " 3117257953 ", false, 99, 0);
        comprueba(Ajustes.entrantesActivo(c) && Ajustes.entrantesLista(c).equals("3117257953") && Ajustes.entrantesTimbres(c) == Entrantes.TIMBRES_MAX && Ajustes.entrantesMaxDia(c) == 1,
                "entrantes: lo guardado se lee igual y los números se acotan");
        // ---- Mensaje escrito de WhatsApp ----
        comprueba(MensajeWa.armar("Hola {nombre}, soy Aria, agente artificial. Te llamé.", "Ana", false).equals("Hola Ana, soy Aria, agente artificial. Te llamé.")
                && MensajeWa.armar("Hola {nombre}, soy Aria, agente artificial.", "", false).equals("Hola, soy Aria, agente artificial."),
                "mensaje WhatsApp: {nombre} se llena y, sin nombre, se quita sin dejar un hueco");
        comprueba(MensajeWa.armar("Te llamé hace un momento.", "Ana", false).startsWith(MensajeWa.AVISO_IA)
                && MensajeWa.armar("", "", true).equals(MensajeWa.DEFECTO_ENTRANTE) && MensajeWa.armar(null, "Ana", false).contains("Ana"),
                "mensaje WhatsApp: si la plantilla no dice que es una IA se antepone; vacío usa el texto de fábrica");
        comprueba(MensajeWa.armar("a".repeat(900) + " artificial", "", false).length() <= MensajeWa.MAX, "mensaje WhatsApp: máximo 500 caracteres");
        comprueba(MensajeWa.destino("3117257953", "57").equals("573117257953") && MensajeWa.destino("+57 311 725 7953", "57").equals("573117257953")
                && MensajeWa.destino("María", "57").isEmpty() && MensajeWa.destino("123", "57").isEmpty() && MensajeWa.destino("3117257953", "").equals("3117257953"),
                "mensaje WhatsApp: el destino lleva el país si faltaba y un nombre no es un número");
        comprueba(MensajeWa.url("573117257953", "Hola, ¿qué tal?").equals("https://wa.me/573117257953?text=Hola%2C%20%C2%BFqu%C3%A9%20tal%3F"),
                "mensaje WhatsApp: el enlace codifica el texto con %20");
        comprueba(UiWhatsapp.ENVIAR.matcher("Enviar").matches() && UiWhatsapp.ENVIAR.matcher("send").matches() && !UiWhatsapp.ENVIAR.matcher("Mensaje de voz").matches(),
                "mensaje WhatsApp: se reconoce el botón «Enviar» y no el del micrófono");
        comprueba(!Ajustes.mensajeWaSaliente(c) && !Ajustes.mensajeWaEntrante(c) && Ajustes.mensajeWaPermitido(c, "573117257953", 1_000_000_000L),
                "mensaje WhatsApp: de fábrica apagado y se puede escribir");
        Ajustes.guardarMensajesWa(c, true, false, " Hola ", "");
        comprueba(Ajustes.mensajeWaSaliente(c) && !Ajustes.mensajeWaEntrante(c) && Ajustes.mensajeWaTextoSaliente(c).equals("Hola"), "mensaje WhatsApp: lo guardado se lee igual");
        Ajustes.anotarMensajeWa(c, "573117257953", 1_000_000_000L);
        comprueba(!Ajustes.mensajeWaPermitido(c, "573117257953", 1_000_000_000L + 3_600_000L) && Ajustes.mensajeWaPermitido(c, "573117257953", 1_000_000_000L + MensajeWa.ENTRE_MENSAJES_MS)
                && Ajustes.mensajeWaPermitido(c, "573001112233", 1_000_000_000L + 1000),
                "mensaje WhatsApp: un número solo recibe uno cada 12 h; otro número sí");
        for (int k = 0; k < MensajeWa.MAX_DIA; k++) Ajustes.anotarMensajeWa(c, "5730000000" + (10 + k), 1_000_000_000L);
        comprueba(MensajeWa.armar("", "Ana", MensajeWa.DEFECTO_CORTE).contains("se cortó la llamada") && MensajeWa.armar("", "Ana", MensajeWa.DEFECTO_CORTE).contains("Ana")
                && MensajeWa.armar("Se cortó", "", MensajeWa.DEFECTO_CORTE).startsWith(MensajeWa.AVISO_IA),
                "mensaje WhatsApp: el de «cuelgan en medio» tiene su texto de fábrica y también aclara que es una IA");
        comprueba(!Ajustes.mensajeWaCorte(c) && !Ajustes.entrantesAmbosWa(c), "WhatsApp: de fábrica no escribe si cuelgan y atiende solo el WhatsApp elegido");
        Ajustes.guardarMensajeWaCorte(c, true, " Se cortó ");
        Ajustes.guardarEntrantesAmbosWa(c, true);
        comprueba(Ajustes.mensajeWaCorte(c) && Ajustes.mensajeWaTextoCorte(c).equals("Se cortó") && Ajustes.entrantesAmbosWa(c), "WhatsApp: «cuelgan en medio» y «los dos WhatsApp» se guardan");
        comprueba(!Ajustes.mensajeWaPermitido(c, "573009998877", 2_000_000_000L), "mensaje WhatsApp: tope de " + MensajeWa.MAX_DIA + " al día");
        Ajustes.sumarEntranteHoy(c);
        Ajustes.sumarEntranteHoy(c);
        comprueba(Ajustes.entrantesHoy(c) == 2, "entrantes: la cuenta del día suma");
        comprueba(Entrantes.limitarTimbres(0) == 1 && Entrantes.limitarTimbres(99) == Entrantes.TIMBRES_MAX && Entrantes.limitarMaxDia(0) == 1 && Entrantes.limitarMaxDia(999) == Entrantes.MAX_DIA_TOPE,
                "entrantes: timbres y máximo por día quedan dentro de sus límites");
    }

    static void pruebaPrompts() {
        comprueba(Prompts.idDeNombre("Cobranza amable").equals("cobranza-amable") && Prompts.idDeNombre("  ¡Atención, Ñandú! ").equals("atencion-nandu"),
                "prompts: el id sale del nombre en minúsculas, sin acentos y con guiones");
        comprueba(Prompts.idDeNombre("***").isEmpty() && Prompts.idDeNombre(null).isEmpty() && Prompts.idDeNombre("a".repeat(60)).length() == 40,
                "prompts: sin letras ni números no hay id; máximo 40");
        comprueba(Prompts.idDeNombre("a".repeat(39) + " b").equals("a".repeat(39)), "prompts: no deja un guion colgando al cortar");
        comprueba(Prompts.baseDe("https://mi.worker.dev/token").equals("https://mi.worker.dev") && Prompts.baseDe("https://mi.worker.dev:8443").equals("https://mi.worker.dev:8443"),
                "prompts: la base del Worker se saca de la URL (con o sin /token)");
        comprueba(Prompts.baseDe("http://192.168.1.5:8797/token").isEmpty() && Prompts.baseDe("").isEmpty() && Prompts.baseDe(null).isEmpty() && Prompts.baseDe("no es url").isEmpty(),
                "prompts: sin https o con una URL rara no se llama a nadie");
        comprueba(Prompts.explicar("sin_conexion").contains("internet") && Prompts.explicar("worker_sin_prompts").contains("deploy") && Prompts.explicar("xyz").contains("xyz"),
                "prompts: los errores se explican a la persona");
    }

    static void pruebaCampana() throws Exception {
        Campana.Tabla t = Campana.leer(xlsxFalso());
        comprueba(t.columnas.equals(java.util.Arrays.asList("Nombre", "Teléfono", "Deuda")) && t.filas.size() == 3, "campaña: lee el .xlsx (títulos y 3 filas)");
        comprueba(t.filas.get(0).get(1).equals("573117257953") && t.filas.get(1).get(1).isEmpty() && t.filas.get(1).get(0).equals("Luis Pérez"),
                "campaña: número en notación científica, celda vacía y texto con formato");
        int col = Campana.columnaTelefono(t);
        comprueba(col == 1, "campaña: detecta la columna «Teléfono»");
        Campana.Cola c = Campana.armar(t, col, "Cobra a {{nombre}} la deuda de {{ DEUDA }}. {{noexiste}}", "57");
        comprueba(c.items.size() == 1 && c.invalidos == 1 && c.repetidos == 1 && c.items.get(0).numero.equals("573117257953"),
                "campaña: 1 llamada; fila sin número descartada; Eva (10 dígitos + código 57) es el mismo número que Ana → repetido");
        comprueba(c.items.get(0).tarea.equals("Cobra a Ana la deuda de 150000."), "campaña: {{columna}} se sustituye sin importar mayúsculas y lo desconocido queda vacío");
        comprueba(c.placeholdersSinColumna.contains("noexiste"), "campaña: avisa de {{noexiste}} sin columna");
        byte[] csv = "\uFEFFnombre;celular\r\n\"Pérez, Juan\";3001234567\r\nMaría;abc\r\n".getBytes("UTF-8");
        Campana.Tabla t2 = Campana.leer(csv);
        Campana.Cola c2 = Campana.armar(t2, Campana.columnaTelefono(t2), "Hola {{nombre}}", "57");
        comprueba(c2.items.size() == 1 && c2.invalidos == 1 && c2.items.get(0).numero.equals("573001234567") && c2.items.get(0).tarea.equals("Hola Pérez, Juan"),
                "campaña: CSV con BOM, punto y coma y comillas");
        boolean fallo = false;
        try { Campana.leer("solo titulos\n".getBytes("UTF-8")); } catch (java.io.IOException e) { fallo = true; }
        comprueba(fallo, "campaña: un archivo sin filas de datos da error claro");
        StringBuilder g = new StringBuilder("tel\n");
        for (int i = 0; i < 250; i++) g.append("3001").append(String.format("%06d", i)).append('\n');
        Campana.Tabla t3 = Campana.leer(g.toString().getBytes("UTF-8"));
        comprueba(t3.filas.size() == Campana.MAX_FILAS && t3.ignoradasPorTope == 50, "campaña: tope de 200 filas");
        Campana.Cola c4 = Campana.armar(t3, 0, new String(new char[3000]).replace('\0', 'x'), "");
        java.util.List<Campana.Item> ida = new java.util.ArrayList<>();
        ida.add(new Campana.Item("573001234567", "Línea 1\nLínea 2\tcon tab y %", "Ana, \"la\" jefa"));
        ida.add(new Campana.Item("12", "numero malo", "x"));
        java.util.List<Campana.Item> vuelta = Campana.cargar(Campana.guardar(ida));
        comprueba(vuelta.size() == 1 && vuelta.get(0).tarea.equals("Línea 1\nLínea 2\tcon tab y %") && vuelta.get(0).etiqueta.equals("Ana, \"la\" jefa"),
                "campaña: la cola va y vuelve por archivo con saltos de línea y comillas; un número malo no pasa");
        comprueba(Campana.filaResultado(ida.get(0), "contestada", "2026-12-05 10:00:00", 42).equals("573001234567,\"Ana, \"\"la\"\" jefa\",contestada,2026-12-05 10:00:00,42")
                && Campana.campoCsv("=HYPERLINK(\"x\")").startsWith("\"'="),
                "campaña: fila de resultados CSV y celdas que parecen fórmula quedan neutralizadas");
        comprueba(c4.items.get(0).tarea.length() == Campana.TAREA_MAX, "campaña: la tarea por fila se recorta al tope del Worker");
    }

    static void pruebaUiWhatsapp() {
        String chat = "<hierarchy><node index=\"0\" text=\"\" content-desc=\"Atr&#225;s\" bounds=\"[0,71][90,161]\"/>"
                + "<node text=\"\" content-desc=\"Llamar\" clickable=\"true\" bounds=\"[555,71][645,161]\"/>"
                + "<node text=\"Mensaje\" content-desc=\"\" bounds=\"[105,1425][416,1487]\"/></hierarchy>";
        java.util.List<UiWhatsapp.Nodo> n = UiWhatsapp.parsear(chat);
        UiWhatsapp.Nodo b = UiWhatsapp.buscar(n, UiWhatsapp.BOTON_LLAMAR);
        comprueba(n.size() == 3 && b != null && b.cx() == 600 && b.cy() == 116, "whatsapp: encuentra el botón «Llamar» y su centro (600,116)");
        String menu = "<hierarchy><node text=\"\" content-desc=\"Llamada\" bounds=\"[322,184][660,275]\"/>"
                + "<node text=\"Llamada\" content-desc=\"\" bounds=\"[413,209][531,250]\"/>"
                + "<node text=\"\" content-desc=\"Videollamada\" bounds=\"[322,275][660,366]\"/>"
                + "<node text=\"Enviar enlace de llamada\" content-desc=\"\" bounds=\"[413,390][637,476]\"/></hierarchy>";
        UiWhatsapp.Nodo o = UiWhatsapp.buscar(UiWhatsapp.parsear(menu), UiWhatsapp.OPCION_VOZ);
        comprueba(o != null && o.cy() == 229, "whatsapp: del menú elige «Llamada» (no la videollamada ni el enlace)");
        String sonando = "<hierarchy><node text=\"Llamando\" content-desc=\"\" bounds=\"[100,200][600,260]\"/>"
                + "<node text=\"\" content-desc=\"Finalizar llamada\" bounds=\"[300,1300][420,1420]\"/></hierarchy>";
        java.util.List<UiWhatsapp.Nodo> s1 = UiWhatsapp.parsear(sonando);
        comprueba(UiWhatsapp.buscar(s1, UiWhatsapp.CRONOMETRO) == null && UiWhatsapp.buscar(s1, UiWhatsapp.COLGAR) != null,
                "whatsapp: sonando no hay cronómetro (nadie contestó) y sí botón de colgar");
        String activa = "<hierarchy><node text=\"00:07\" content-desc=\"\" bounds=\"[300,200][420,260]\"/></hierarchy>";
        comprueba(UiWhatsapp.buscar(UiWhatsapp.parsear(activa), UiWhatsapp.CRONOMETRO) != null, "whatsapp: el cronómetro 00:07 indica que contestaron");
        {   // WhatsApp Business: llamadas fantasma en Telecom (caso real del A07: una quedó en CONNECTING para siempre)
            String w4 = "    [Call id=zomb1, state=CONNECTING, tpac=ComponentInfo{com.whatsapp.w4b/com.whatsapp.w4b}, ***, UserHandle{0}, cmgr=null,\nhandle=tel:***, vidst=A]\n";
            String b_sonando = w4 + "    [Call id=nueva2, state=RINGING, tpac=ComponentInfo{com.whatsapp.w4b/com.whatsapp.w4b}, ***, UserHandle{0}, cmgr=null,\nhandle=tel:***, vidst=A]\n";
            java.util.Set<String> previos = UiWhatsapp.idsPrevios(b_sonando, "com.whatsapp.w4b", true);
            comprueba(previos.size() == 1 && previos.contains("zomb1"), "telecom: en una entrante, la fantasma es «previa» y la que suena es la de ahora");
            String[] r1 = UiWhatsapp.seguir(b_sonando, "com.whatsapp.w4b", previos, "");
            comprueba(r1 != null && r1[0].equals("nueva2") && r1[1].equals("RINGING"), "telecom: sigo la que suena, no la fantasma");
            String b_activa = w4 + "    [Call id=nueva2, state=ACTIVE, tpac=ComponentInfo{com.whatsapp.w4b/com.whatsapp.w4b}, ***, UserHandle{0}, cmgr=null,\nhandle=tel:***, vidst=A]\n";
            String[] r2 = UiWhatsapp.seguir(b_activa, "com.whatsapp.w4b", previos, "nueva2");
            comprueba(r2 != null && r2[1].equals("ACTIVE"), "telecom: con el id fijo, ACTIVE se ve ACTIVE");
            String colgada = w4 + "    [Call id=nueva2, state=DISCONNECTED, tpac=ComponentInfo{com.whatsapp.w4b/com.whatsapp.w4b}, ***, UserHandle{0}, cmgr=null,\n";
            comprueba(UiWhatsapp.seguir(colgada, "com.whatsapp.w4b", previos, "nueva2") == null, "telecom: colgada mi llamada, la fantasma en CONNECTING no cuenta como viva");
            comprueba(UiWhatsapp.seguir(w4, "com.whatsapp.w4b", previos, "nueva2") == null, "telecom: si mi llamada desapareció, es null aunque quede la fantasma");
            comprueba(UiWhatsapp.estadoTelecom(colgada, "com.whatsapp.w4b") != null, "telecom: (el método viejo sí se engañaba con la fantasma)");
            comprueba(UiWhatsapp.seguir(w4, "com.whatsapp", previos, "") == null, "telecom: el WhatsApp normal no ve las de Business");
            String marca = "    [Call id=d1, state=DIALING, tpac=ComponentInfo{com.whatsapp/com.whatsapp}, ***, UserHandle{0}, cmgr=null,\n";
            java.util.Set<String> vacio = UiWhatsapp.idsPrevios("", "com.whatsapp", false);
            String[] r3 = UiWhatsapp.seguir(marca, "com.whatsapp", vacio, "");
            comprueba(r3 != null && r3[0].equals("d1") && r3[1].equals("DIALING"), "telecom: al marcar, la llamada nueva (DIALING) es la mía");
            comprueba(UiWhatsapp.seguir("    [Call state=ACTIVE, tpac=ComponentInfo{com.whatsapp/com.whatsapp}\n", "com.whatsapp", vacio, "")[1].equals("ACTIVE"),
                    "telecom: sin ids en la salida cae al método viejo");
            comprueba(MensajeWa.numeroDeTitulo("+57 300 123 4567").equals("573001234567"), "título con número → dígitos");
            comprueba(MensajeWa.numeroDeTitulo("Graziany Gómez").isEmpty() && MensajeWa.numeroDeTitulo("Juan 2").isEmpty(), "título con nombre → sin número");
            comprueba(MensajeWa.coincideNombre("Graziany Gómez", "graziany gomez") == 2, "nombres: sin tildes ni mayúsculas son iguales");
            comprueba(MensajeWa.coincideNombre("Graziany\u00a0Gómez", "Graziany  Gomez ") == 2, "nombres: espacios raros no importan");
            comprueba(MensajeWa.coincideNombre("Graziany Gómez", "Graziany") == 1, "nombres: «Graziany» es parte de «Graziany Gómez»");
            comprueba(MensajeWa.coincideNombre("Graziany Gómez", "Miguel Rueda") == 0 && MensajeWa.coincideNombre("", "x") == 0, "nombres: distintos no coinciden");
            comprueba(MensajeWa.buscarEnAgenda("Graziany Gómez = 300 123 4567\nMiguel: 3109998888", "graziany gomez").equals("3001234567"), "agenda: nombre sin tildes → número");
            comprueba(MensajeWa.buscarEnAgenda("Graziany = +57 300 123 4567", "Graziany Gómez").equals("573001234567"), "agenda: nombre parcial con número único");
            comprueba(MensajeWa.buscarEnAgenda("Juan = 3001112222\nJuan Pérez = 3003334444", "Juan").equals("3001112222"), "agenda: gana el nombre igual");
            comprueba(MensajeWa.buscarEnAgenda("Juan Pérez = 3001112222\nJuan Gómez = 3003334444", "Juan").isEmpty(), "agenda: parecidos con dos números → no adivina");
            comprueba(MensajeWa.buscarEnAgenda("", "Ana").isEmpty() && MensajeWa.buscarEnAgenda("Ana = 123", "Ana").isEmpty(), "agenda: vacía o número corto → nada");
            comprueba(MensajeWa.urlSinNumero("Hola, soy Aria").equals("https://wa.me/?text=Hola%2C%20soy%20Aria"), "url sin número: wa.me/?text=");
            comprueba(MensajeWa.paraTeclear("Graziany Gómez").equals("graziany%sgomez"), "teclear: sin tildes y con %s");
            String xml = "<node text=\"Enviar a…\" bounds=\"[0,100][500,200]\"/><node text=\"Graziany Gómez\" bounds=\"[0,400][500,500]\"/>"
                    + "<node text=\"Graziany Gómez\" bounds=\"[0,900][500,1000]\"/><node text=\"Graziany Ruiz\" bounds=\"[0,600][500,700]\"/>";
            UiWhatsapp.Nodo fila = UiWhatsapp.buscarNombre(UiWhatsapp.parsear(xml), "graziany gomez");
            comprueba(fila != null && fila.arr == 400, "selector: toma la fila con el nombre exacto, la de más arriba");
            comprueba(UiWhatsapp.buscarNombre(UiWhatsapp.parsear(xml), "Graziany") == null, "selector: un nombre parcial NO se toca");
            comprueba(UiWhatsapp.BUSCAR.matcher("Buscar").matches() && UiWhatsapp.BUSCAR.matcher("Search…").matches(), "selector: lupa «Buscar»");
            String chatEnviar = "<node index=\"0\" text=\"\" resource-id=\"com.whatsapp.w4b:id/send\" class=\"android.widget.ImageButton\" content-desc=\"\" clickable=\"true\" bounds=\"[600,1400][700,1500]\"/>"
                    + "<node text=\"Hola\" resource-id=\"com.whatsapp.w4b:id/entry\" class=\"android.widget.EditText\" clickable=\"true\" bounds=\"[20,1400][580,1500]\"/>"
                    + "<node text=\"Llamada perdida\" clickable=\"true\" bounds=\"[0,300][500,400]\"/>";
            UiWhatsapp.Nodo flecha = UiWhatsapp.buscarPorId(chatEnviar, "send");
            comprueba(flecha != null && flecha.cx() == 650 && flecha.cy() == 1450, "enviar: la flecha sin etiqueta se halla por su id «send»");
            comprueba(UiWhatsapp.buscarPorId(chatEnviar, "sendx") == null && UiWhatsapp.buscar(UiWhatsapp.parsear(chatEnviar), UiWhatsapp.ENVIAR) == null, "enviar: sin etiqueta, la búsqueda por texto no lo ve (por eso el respaldo)");
            comprueba(UiWhatsapp.tocablesAbajo(chatEnviar).contains("send") && !UiWhatsapp.tocablesAbajo(chatEnviar).contains("Llamada perdida"), "enviar: el diagnóstico lista lo tocable abajo, sin textos de chats");
            long hora = 3_600_000L;
            comprueba(!MensajeWa.pasa(0, 10 * hora, 11 * hora, false) && MensajeWa.pasa(0, 0, 13 * hora, false), "tope: si Aria contacta, uno por número cada 12 h");
            comprueba(MensajeWa.pasa(5, 1000, 1000 + 61_000, true) && !MensajeWa.pasa(5, 1000, 1000 + 30_000, true), "tope: si responde a una entrante, solo 1 min de respiro");
            comprueba(MensajeWa.pasa(150, 0, hora, true) && !MensajeWa.pasa(200, 0, hora, true), "tope: respuestas a entrantes hasta 200 al día");
            comprueba(!MensajeWa.pasa(20, 0, 100 * hora, false), "tope: Aria que contacta sigue en 20 al día");
            String borr = "<node text=\"Hola Graziany Gómez, soy Aria, agente\" class=\"android.widget.EditText\" bounds=\"[0,1400][600,1500]\"/>";
            String burbuja = "<node text=\"Hola Graziany Gómez, soy Aria, agente\" class=\"android.widget.TextView\" bounds=\"[0,800][600,900]\"/>";
            comprueba(UiWhatsapp.hayBorrador(borr, "Hola Graziany Gómez, soy ") && !UiWhatsapp.hayBorrador(burbuja, "Hola Graziany Gómez, soy "), "borrador: el cuadro de escritura sí; la burbuja ya enviada no");
            comprueba(!UiWhatsapp.hayBorrador("<node text=\"\" class=\"android.widget.EditText\" bounds=\"[0,1,2,3]\"/>", "Hola") && !UiWhatsapp.hayBorrador(null, "x"), "borrador: cuadro vacío o sin volcado no cuenta");
            String bloqueo = "<node text=\"03:16PM\" package=\"com.android.systemui\" bounds=\"[0,100][500,200]\"/><node text=\"6\" package=\"com.android.systemui\" bounds=\"[0,900][100,1000]\"/>";
            comprueba(UiWhatsapp.pantallaBloqueada(bloqueo, "com.whatsapp.w4b"), "bloqueo: reloj y teclado del PIN sin WhatsApp = pantalla bloqueada");
            comprueba(!UiWhatsapp.pantallaBloqueada(bloqueo + "<node text=\"Chats\" package=\"com.whatsapp.w4b\" bounds=\"[0,1,2,3]\"/>", "com.whatsapp.w4b") && !UiWhatsapp.pantallaBloqueada("", "x"), "bloqueo: con WhatsApp a la vista, o sin volcado, no");
            comprueba(MensajeWa.numeroDeTitulo("12345").isEmpty(), "título con pocos dígitos → sin número");
        }
        String tel = "    [Call id=d1557fbb, state=ACTIVE, tpac=ComponentInfo{com.whatsapp/com.whatsapp}, ***, UserHandle{0}, cmgr=null,\nhandle=tel:***, vidst=A]\n"
                + "    [Call id=aaaa, state=DISCONNECTED, tpac=ComponentInfo{com.whatsapp/com.whatsapp}, ***, UserHandle{0}, cmgr=null,\n";
        comprueba("ACTIVE".equals(UiWhatsapp.estadoTelecom(tel)), "whatsapp: Telecom dice ACTIVE cuando la llamada está en curso (salida real del A07)");
        comprueba("DIALING".equals(UiWhatsapp.estadoTelecom("[Call id=x, state=DIALING, tpac=ComponentInfo{com.whatsapp/com.whatsapp}, ***"))
                && UiWhatsapp.estadoTelecom("[Call id=x, state=DISCONNECTED, tpac=ComponentInfo{com.whatsapp/com.whatsapp}, ***") == null
                && UiWhatsapp.estadoTelecom("") == null && UiWhatsapp.estadoTelecom(null) == null,
                "whatsapp: marcando = DIALING; colgada o sin llamada = null");
        String directo = "<hierarchy><node text=\"\" content-desc=\"Videollamada\" bounds=\"[400,71][490,161]\"/>"
                + "<node text=\"\" content-desc=\"Llamada\" bounds=\"[490,71][580,161]\"/>"
                + "<node text=\"\" content-desc=\"M&#225;s opciones\" bounds=\"[580,71][670,161]\"/></hierarchy>";
        UiWhatsapp.Nodo d = UiWhatsapp.llamadaDirecta(UiWhatsapp.parsear(directo));
        comprueba(d != null && d.cx() == 535 && UiWhatsapp.buscar(UiWhatsapp.parsear(directo), UiWhatsapp.BOTON_LLAMAR) == null,
                "whatsapp: chat con botones sueltos «Videollamada» y «Llamada» → toca «Llamada» directo (pantalla real del A07)");
        comprueba(UiWhatsapp.llamadaDirecta(UiWhatsapp.parsear(menu)) == null && UiWhatsapp.llamadaDirecta(UiWhatsapp.parsear(chat)) == null,
                "whatsapp: el menú de llamada y el chat con «Llamar» no se confunden con el botón directo");
        comprueba(UiWhatsapp.parsear(null).isEmpty() && UiWhatsapp.parsear("basura").isEmpty(), "whatsapp: un volcado vacío o roto no truena");
    }

    /** Perfil de audio del modo raíz: valores de fábrica del A72, validación estricta (todo corre como root) y guardado. */
    static void pruebaPerfilAudio(ContextoFalso c) {
        com.grachos.voiceagent.audio.PerfilAudio a72 = com.grachos.voiceagent.audio.PerfilAudio.DEFECTO_A72;
        comprueba(a72.mixerUp.equals("Incall_Music Audio Mixer MultiMedia2") && a72.mixerDn.equals("MultiMedia9 Mixer VOC_REC_DL")
                && a72.tarjeta == 0 && a72.pcmUp == 1 && a72.pcmDn == 23, "perfil de fábrica = las rutas del A72 de siempre");
        comprueba(Ajustes.perfilAudio(c) == a72, "sin perfil guardado se usa el del A72");
        com.grachos.voiceagent.audio.PerfilAudio ida = com.grachos.voiceagent.audio.PerfilAudio.parse(a72.aJson());
        comprueba(ida.aJson().equals(a72.aJson()) && ida.pcmDn == 23, "perfil: ida y vuelta por JSON sin cambios");
        String[] malos = {
            "{\"tarjeta\":0,\"pcm_up\":1,\"pcm_dn\":23,\"mixer_up\":\"a'b\",\"mixer_dn\":\"x\"}",
            "{\"tarjeta\":0,\"pcm_up\":1,\"pcm_dn\":23,\"mixer_up\":\"a;reboot\",\"mixer_dn\":\"x\"}",
            "{\"tarjeta\":0,\"pcm_up\":1,\"pcm_dn\":23,\"mixer_up\":\"a$(id)\",\"mixer_dn\":\"x\"}",
            "{\"tarjeta\":0,\"pcm_up\":1,\"pcm_dn\":500,\"mixer_up\":\"a\",\"mixer_dn\":\"x\"}",
            "{\"tarjeta\":0,\"pcm_up\":1,\"pcm_dn\":23,\"mixer_up\":\"a\",\"mixer_dn\":\"x\",\"abrir\":[\"ctl=1;2\"]}",
            "no es json", ""};
        int rechazados = 0;
        for (String m : malos) { try { com.grachos.voiceagent.audio.PerfilAudio.parse(m); } catch (IllegalArgumentException e) { rechazados++; } }
        comprueba(rechazados == malos.length, "perfil: rechaza comillas, «;», «$(…)», PCM 500, extras raros, no-JSON y vacío (" + rechazados + "/" + malos.length + ")");
        String otro = "{\"nombre\":\"Otro\",\"tarjeta\":1,\"pcm_up\":2,\"pcm_dn\":9,\"mixer_up\":\"Mixer Subida\",\"mixer_dn\":\"Mixer Bajada\","
                + "\"abrir\":[\"Control extra=1\"],\"cerrar\":[\"Control extra=0\"],\"verificado\":false,\"fuente\":\"prueba\"}";
        comprueba(Ajustes.guardarPerfilAudio(c, otro) && Ajustes.perfilAudio(c).pcmDn == 9 && !Ajustes.perfilAudio(c).verificado,
                "perfil: se guarda y se recupera (sin verificar)");
        boolean rechazo = false;
        try { Ajustes.guardarPerfilAudio(c, malos[0]); } catch (IllegalArgumentException e) { rechazo = true; }
        comprueba(rechazo && Ajustes.perfilAudio(c).pcmDn == 9, "perfil: uno inválido no pisa el guardado");
        comprueba(com.grachos.voiceagent.audio.PerfilAudio.cmdExtras(Ajustes.perfilAudio(c).abrir).equals("tinymix 'Control extra' '1'"),
                "perfil: los extras salen como comando tinymix entre comillas simples");
        comprueba(Ajustes.borrarPerfilAudio(c) && Ajustes.perfilAudio(c) == a72, "perfil: borrar vuelve al A72");
    }

    /** Fusible l: el tope de timbre se arma una vez, STATE_ACTIVE lo apaga y lo de otra llamada no dispara. */
    static void pruebaTopeTimbre() throws Exception {
        java.util.concurrent.ScheduledExecutorService reloj = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        try {
            TopeTimbre t = new TopeTimbre(reloj);
            AtomicInteger disparos = new AtomicInteger();
            AtomicLong cuando = new AtomicLong();
            long t0 = System.currentTimeMillis();
            long resta = t.armar(300, t0, t0, () -> { disparos.incrementAndGet(); cuando.set(System.currentTimeMillis()); });
            comprueba(resta == 300, "tope de timbre: armado desde ahora, faltan 300 ms (" + resta + ")");
            comprueba(t.armar(300, t0, t0, disparos::incrementAndGet) == -1 && t.armado(), "tope de timbre: se arma UNA vez por llamada");
            Thread.sleep(150);
            comprueba(disparos.get() == 0, "tope de timbre: no vence antes de tiempo");
            espera(() -> disparos.get() == 1, 1500);
            long tardo = cuando.get() - t0;
            comprueba(disparos.get() == 1 && tardo >= 290 && tardo < 900, "tope de timbre: vence una vez y a su tiempo (" + tardo + " ms)");
            Thread.sleep(300);
            comprueba(disparos.get() == 1, "tope de timbre: no vuelve a vencer");

            TopeTimbre t2 = new TopeTimbre(reloj);
            AtomicInteger d2 = new AtomicInteger();
            long a = System.currentTimeMillis();
            t2.armar(250, a, a, d2::incrementAndGet);
            Thread.sleep(80);
            t2.contestaron();
            comprueba(t2.armar(250, a, System.currentTimeMillis(), d2::incrementAndGet) == -1, "tope de timbre: después de STATE_ACTIVE ya no se arma en esa llamada");
            Thread.sleep(450);
            comprueba(d2.get() == 0 && t2.contestada(), "tope de timbre: STATE_ACTIVE antes del tope → no cuelga");

            TopeTimbre t3 = new TopeTimbre(reloj);
            long b = System.currentTimeMillis();
            comprueba(t3.armar(1000, b - 800, b, () -> { }) == 200, "tope de timbre: cuenta desde el DIALING/OFFHOOK que lo armó (800 ms tarde → faltan 200)");
            t3.reiniciar();
            TopeTimbre t4 = new TopeTimbre(reloj);
            AtomicInteger d4 = new AtomicInteger();
            long c = System.currentTimeMillis();
            comprueba(t4.armar(1000, c - 5000, c, d4::incrementAndGet) == 0, "tope de timbre: si ya pasó el tiempo, faltan 0 ms");
            comprueba(espera(() -> d4.get() == 1, 1000), "tope de timbre: el ya vencido dispara de inmediato");

            TopeTimbre t5 = new TopeTimbre(reloj);
            AtomicInteger viejo = new AtomicInteger(), nuevo = new AtomicInteger();
            long e = System.currentTimeMillis();
            t5.armar(200, e, e, viejo::incrementAndGet);
            t5.reiniciar();
            comprueba(!t5.armado() && !t5.contestada(), "tope de timbre: reiniciar (fin de llamada) lo deja sin armar");
            long f = System.currentTimeMillis();
            t5.armar(300, f, f, nuevo::incrementAndGet);
            Thread.sleep(700);
            comprueba(viejo.get() == 0 && nuevo.get() == 1, "tope de timbre: lo de la llamada anterior no dispara y lo nuevo sí (" + viejo.get() + "/" + nuevo.get() + ")");
        } finally {
            reloj.shutdownNow();
        }
        TopeTimbre t6 = new TopeTimbre(reloj);
        long g = System.currentTimeMillis();
        comprueba(t6.armar(100, g, g, () -> { }) == -1 && !t6.armado(), "tope de timbre: con el reloj cerrado (servicio cerrándose) no arma ni lanza excepción");
    }

    static Tokens.Resultado pide(int p, String ruta, String secreto) {
        return Tokens.pedirAlWorker("http://127.0.0.1:" + p + ruta, secreto, "es", 3, "servicios");
    }

    static int cuenta(int p, String caso) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + p + "/cuenta/" + caso).openConnection();
        try (java.util.Scanner sc = new java.util.Scanner(c.getInputStream(), "UTF-8")) {
            return Integer.parseInt(sc.next().trim());
        }
    }

    static void pruebaTokens(int p) throws Exception {
        final String S = "secreto-falso-123";
        long antes = System.currentTimeMillis();
        Tokens.Resultado r = pide(p, "", S);
        comprueba(r.ok() && r.token.startsWith("auth_tokens/") && "gemini-3.8-live".equals(r.modelo), "Worker 200: token y modelo (X-Device-Secret, idioma, max_min y modo, ruta /token)");
        long vida = r.venceMs - antes;
        comprueba(r.maxMin == 3 && vida > 265_000 && vida <= 270_500, "Worker 200: maxMin 3 y vida ≈ 60 + 3·60 + 30 s menos 1 s (" + vida + " ms)");
        r = Tokens.pedirAlWorker("http://127.0.0.1:" + p, S, "es", 5, "flexible");
        vida = r.venceMs - System.currentTimeMillis();
        comprueba(r.ok() && r.maxMin == 5 && vida > 385_000 && vida <= 390_500, "techo 5 → token de 5 min, vida ≈ 390 s (" + vida + " ms)");
        r = pide(p, "/caso/viejo/token", S);
        vida = r.venceMs - System.currentTimeMillis();
        comprueba(r.ok() && r.maxMin == -1 && vida > 355_000 && vida <= 360_500, "Worker viejo: sin maxMin (−1) y la vida sale de su expira (" + vida + " ms)");
        r = pide(p, "/caso/corto/token", S);
        comprueba(r.ok() && r.maxMin == 2, "Worker que da menos minutos de los pedidos: la app lo ve (maxMin " + r.maxMin + ")");
        r = pide(p, "/caso/maxmin/token", S);
        comprueba(!r.ok() && "max_min_invalido".equals(r.error) && cuenta(p, "maxmin") == 1, "400 max_min_invalido → sin reintento");
        r = pide(p, "/caso/setup/token", S);
        comprueba(!r.ok() && "setup_faltante".equals(r.error) && cuenta(p, "setup") == 1, "500 setup_faltante → sin reintento");
        r = pide(p, "", "otro-secreto");
        comprueba(!r.ok() && "no_existe".equals(r.error) && r.http == 404, "secreto malo → 404 no_existe, sin reintento");
        long t0 = System.currentTimeMillis();
        r = pide(p, "/caso/503/token", S);
        long dt = System.currentTimeMillis() - t0;
        comprueba(r.ok() && dt >= 1900 && cuenta(p, "503") == 2, "503 topes_no_disponibles → reintento único a los 2 s, con token (" + dt + " ms)");
        t0 = System.currentTimeMillis();
        r = pide(p, "/caso/429/token", S);
        dt = System.currentTimeMillis() - t0;
        comprueba(r.ok() && dt >= 900 && dt < 1900 && cuenta(p, "429") == 2, "429 tope_minuto → espera retry-after (1 s) y reintenta una vez (" + dt + " ms)");
        r = pide(p, "/caso/dia/token", S);
        comprueba(!r.ok() && "tope_dia".equals(r.error) && cuenta(p, "dia") == 1, "429 tope_dia → sin reintento");
        r = pide(p, "/caso/cuota/token", S);
        comprueba(!r.ok() && "cuota_gemini".equals(r.error) && cuenta(p, "cuota") == 1, "502 cuota_gemini → sin reintento");
        r = pide(p, "/caso/502doble/token", S);
        comprueba(!r.ok() && "gemini".equals(r.error) && cuenta(p, "502doble") == 2, "502 gemini dos veces → un solo reintento y se rinde");
        r = pide(p, "/caso/sintoken/token", S);
        comprueba(!r.ok() && "sin_token".equals(r.error) && cuenta(p, "sintoken") == 1, "200 sin token → sin_token, sin reintento");
        r = pide(p, "/caso/sinllave/token", S);
        comprueba(!r.ok() && "sin_llave".equals(r.error) && cuenta(p, "sinllave") == 1, "503 sin_llave → sin reintento");
        r = Tokens.pedirAlWorker("http://127.0.0.1:1/token", S, "es", 3, "servicios");
        comprueba(!r.ok() && "red".equals(r.error), "Worker caído → error de red, sin reintento");
    }

    interface Cond { boolean ok(); }

    static boolean espera(Cond c, long ms) throws InterruptedException {
        long fin = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < fin) {
            if (c.ok()) return true;
            Thread.sleep(50);
        }
        return c.ok();
    }

    static long fase = 0;

    static void tramas(SesionGemini s, int ms, int amp) throws InterruptedException {
        for (int k = 0; k < ms / 20; k++) {
            byte[] b = new byte[640]; // 20 ms de PCM16 a 16 kHz, como la app
            for (int i = 0; i < 320; i++) {
                short v = (short) Math.round(amp * Math.sin(2 * Math.PI * 200 * (fase++) / 16000.0));
                b[2 * i] = (byte) v;
                b[2 * i + 1] = (byte) (v >> 8);
            }
            s.enviarMicrofono(b, b.length);
            Thread.sleep(20);
        }
    }

    static void sena(SesionGemini s, int ms) throws InterruptedException { tramas(s, ms, 3000); }
    static void silencio(SesionGemini s, int ms) throws InterruptedException { tramas(s, ms, 0); }

    static void pruebaSesion(int puerto) throws Exception {
        final CountDownLatch lista = new CountDownLatch(1), colgar = new CountDownLatch(1);
        final AtomicInteger turnosFin = new AtomicInteger(), interrumpida = new AtomicInteger(), errores = new AtomicInteger(), actividad = new AtomicInteger();
        final AtomicLong bytesVoz = new AtomicLong(), ultimoAudio = new AtomicLong(), primerAudioTurno = new AtomicLong();
        final AtomicBoolean habla = new AtomicBoolean();
        SesionGemini.Oyente o = new SesionGemini.Oyente() {
            public void onLista() { lista.countDown(); }
            public void onVozPersona(byte[] pcm) {
                bytesVoz.addAndGet(pcm.length);
                ultimoAudio.set(System.currentTimeMillis());
                primerAudioTurno.compareAndSet(0, System.currentTimeMillis());
            }
            public void onPersonaHabla(boolean on, String motivo) {
                habla.set(on);
                if (!on) { if ("interrumpida".equals(motivo)) interrumpida.incrementAndGet(); else turnosFin.incrementAndGet(); }
            }
            public void onTexto(String quien, String texto) { }
            public void onColgar(long topeMs) { colgar.countDown(); }
            public void onAviso(String aviso) { }
            public void onActividadInterlocutor(String tipo) { actividad.incrementAndGet(); }
            public void onError(String motivo) { errores.incrementAndGet(); System.out.println("  onError: " + motivo); }
            public void onCerrada(String motivo) { errores.incrementAndGet(); System.out.println("  onCerrada: " + motivo); }
        };
        // wsbase SIN ruta: la app usa la de Google por defecto.
        SesionGemini s = new SesionGemini("auth_tokens/falso-1", "v1beta", "ws://127.0.0.1:" + puerto, "gemini-3.8-live", o);
        s.abrir();
        comprueba(lista.await(5, TimeUnit.SECONDS), "setupComplete en marco binario → sesión lista");
        sena(s, 800); silencio(s, 1000);
        comprueba(espera(() -> turnosFin.get() >= 1, 8000), "turno 1: voz de Aria y turnComplete");
        comprueba(bytesVoz.get() >= 24000 * 2, "turno 1: ~1.2 s de voz a 24 kHz (" + bytesVoz.get() + " bytes)");
        primerAudioTurno.set(0);
        sena(s, 800); silencio(s, 1000);
        comprueba(espera(() -> primerAudioTurno.get() != 0, 8000), "turno 2: empieza la respuesta larga");
        Thread.sleep(600);
        sena(s, 400);
        comprueba(espera(() -> interrumpida.get() >= 1, 4000), "señal encima de la respuesta → interrupted → «interrumpida»");
        final int antes = turnosFin.get();
        silencio(s, 1000);
        comprueba(espera(() -> turnosFin.get() > antes, 8000), "turno 3: contesta después de la interrupción");
        sena(s, 800); silencio(s, 1000);
        comprueba(colgar.await(10, TimeUnit.SECONDS), "turno 4: toolCall colgar → onColgar y toolResponse");
        comprueba(espera(() -> System.currentTimeMillis() - ultimoAudio.get() > 1200 && !habla.get(), 12000), "la despedida termina (1.2 s sin audio)");
        final int t0 = turnosFin.get();
        s.enviarSistema(SesionGemini.sistemaAviso(25));
        comprueba(espera(() -> turnosFin.get() > t0, 8000), "aviso por clientContent: el mock lo recibe y contesta");
        Thread.sleep(2500);
        s.enviarSistemaRealtime("Sistema: prueba por realtimeInput.");
        Thread.sleep(1500);
        // 2.5: el aviso de grabación sale como contexto (turnComplete:false); el arnés lo revisa en lo que vio el mock.
        comprueba(s.enviarContexto(Grabacion.TEXTO_AVISO), "contexto de grabación: con la sesión abierta, enviarContexto() lo encola");
        Thread.sleep(300);
        comprueba(actividad.get() >= 4, "transcripciones de entrada → onActividadInterlocutor (" + actividad.get() + ")");
        comprueba(s.tramasTiradas() == 0 && s.msEscribiendo() < 1000, "con la red sana no se tira micrófono ni se traba la escritura (" + s.tramasTiradas() + " tiradas)");
        int huecos = 0, desgloses = 0;
        for (String l : Bitacora.copia()) {
            if (l.startsWith("Hueco del servidor")) huecos++;
            if (l.startsWith("Tokens turno: entrada ") && l.contains("(texto ")) desgloses++;
        }
        comprueba(huecos == 0, "con el mock sano no hay «Hueco del servidor» (" + huecos + ")");
        comprueba(desgloses >= 3, "cada turnComplete anota los tokens con su desglose por modalidad (" + desgloses + " turnos)");
        long c0 = System.currentTimeMillis();
        s.cerrar();
        long cerro = System.currentTimeMillis() - c0;
        comprueba(cerro < 150, "con la red sana cerrar() vuelve al instante (" + cerro + " ms)");
        Thread.sleep(800);
        comprueba(errores.get() == 0, "cerrar() de la app no produce onError ni onCerrada");
        comprueba(!s.estaLista(), "tras cerrar(), la sesión ya no está lista");
    }

    static void pruebaSinServidor() throws Exception {
        final CountDownLatch err = new CountDownLatch(1);
        final AtomicInteger cerradas = new AtomicInteger(), listas = new AtomicInteger();
        SesionGemini s = new SesionGemini("auth_tokens/falso-2", "v1beta", "ws://127.0.0.1:1", "", new SesionGemini.Oyente() {
            public void onLista() { listas.incrementAndGet(); }
            public void onVozPersona(byte[] pcm) { }
            public void onPersonaHabla(boolean on, String motivo) { }
            public void onTexto(String quien, String texto) { }
            public void onColgar(long topeMs) { }
            public void onAviso(String aviso) { }
            public void onActividadInterlocutor(String tipo) { }
            public void onError(String motivo) { err.countDown(); }
            public void onCerrada(String motivo) { cerradas.incrementAndGet(); }
        });
        s.abrir();
        comprueba(err.await(10, TimeUnit.SECONDS) && cerradas.get() == 0 && listas.get() == 0, "sin servidor: onError antes del setup (con esto la app no marca)");
        s.cerrar();
    }

    /**
     * Hallazgo 1 del arquitecto (2.4): un servidor que confirma el setup y deja de leer. Antes, la captura se trababa
     * escribiendo con el candado tomado y cerrar() esperaba detrás; ahora la captura nunca espera, el único trabado es
     * el emisor, msEscribiendo() lo delata (fusible m) y cerrar() vuelve en ≤ 300 ms soltando el TCP.
     */
    static void pruebaRedAtorada() throws Exception {
        final java.net.ServerSocket srv = new java.net.ServerSocket();
        srv.setReceiveBufferSize(4096);
        srv.bind(new java.net.InetSocketAddress("127.0.0.1", 0));
        final CountDownLatch soltar = new CountDownLatch(1);
        Thread servidor = new Thread(() -> {
            try (java.net.Socket c = srv.accept()) {
                java.io.InputStream in = c.getInputStream();
                java.io.OutputStream out = c.getOutputStream();
                java.io.ByteArrayOutputStream cab = new java.io.ByteArrayOutputStream();
                int b, fin = 0;
                while ((b = in.read()) != -1) { cab.write(b); fin = (b == '\n' || b == '\r') ? fin + 1 : 0; if (fin == 4) break; }
                String clave = "";
                for (String l : cab.toString("UTF-8").split("\r\n")) if (l.toLowerCase().startsWith("sec-websocket-key:")) clave = l.substring(18).trim();
                String acepta = java.util.Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-1")
                        .digest((clave + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes("UTF-8")));
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + acepta + "\r\n\r\n").getBytes("UTF-8"));
                byte[] m = "{\"setupComplete\":{}}".getBytes("UTF-8");
                out.write(new byte[]{(byte) 0x81, (byte) m.length});
                out.write(m);
                out.flush();
                soltar.await(); // desde aquí no lee: la red «se atora»
            } catch (Exception e) {
                // fin de la prueba
            }
        }, "servidor-atascado");
        servidor.setDaemon(true);
        servidor.start();
        final CountDownLatch lista = new CountDownLatch(1);
        final AtomicInteger avisos = new AtomicInteger();
        final SesionGemini s = new SesionGemini("auth_tokens/atasco", "v1beta", "ws://127.0.0.1:" + srv.getLocalPort(), "", new SesionGemini.Oyente() {
            public void onLista() { lista.countDown(); }
            public void onVozPersona(byte[] pcm) { }
            public void onPersonaHabla(boolean on, String motivo) { }
            public void onTexto(String quien, String texto) { }
            public void onColgar(long topeMs) { }
            public void onAviso(String aviso) { }
            public void onActividadInterlocutor(String tipo) { }
            public void onError(String motivo) { avisos.incrementAndGet(); System.out.println("  onError: " + motivo); }
            public void onCerrada(String motivo) { avisos.incrementAndGet(); System.out.println("  onCerrada: " + motivo); }
        });
        s.abrir();
        comprueba(lista.await(5, TimeUnit.SECONDS), "red atorada: el servidor confirma el setup y deja de leer");
        final AtomicLong peor = new AtomicLong(), llamadaDesde = new AtomicLong();
        final AtomicBoolean parar = new AtomicBoolean();
        final AtomicInteger numeroTrama = new AtomicInteger();
        Thread captura = new Thread(() -> { // como la captura, pero más rápido para llenar los búferes de TCP
            byte[] trama = new byte[640];
            while (!parar.get()) {
                long t0 = System.currentTimeMillis();
                llamadaDesde.set(t0);
                int k = numeroTrama.incrementAndGet(); // cada trama lleva su número en los primeros 4 bytes
                trama[0] = (byte) (k >>> 24); trama[1] = (byte) (k >>> 16); trama[2] = (byte) (k >>> 8); trama[3] = (byte) k;
                s.enviarMicrofono(trama, trama.length);
                llamadaDesde.set(0);
                peor.accumulateAndGet(System.currentTimeMillis() - t0, Math::max);
                try { Thread.sleep(1); } catch (InterruptedException e) { return; }
            }
        }, "captura-falsa");
        captura.setDaemon(true);
        captura.start();
        boolean delatada = espera(() -> s.msEscribiendo() > 1500, 12000);
        comprueba(delatada, "red atorada: msEscribiendo() la delata (" + s.msEscribiendo() + " ms trabada; el fusible m corta a los 5 s)");
        long enCurso = llamadaDesde.get() == 0 ? 0 : System.currentTimeMillis() - llamadaDesde.get(); // una llamada trabada no vuelve
        long peorMs = Math.max(peor.get(), enCurso);
        comprueba(peorMs < 50, "red atorada: la captura nunca espera a la red (peor llamada " + peorMs + " ms)");
        comprueba(s.tramasTiradas() > 0, "red atorada: la cola se topa en 1 s y tira lo que no cabe (" + s.tramasTiradas() + " tramas)");
        byte[] vieja = s.audioMasViejoEnCola();
        int numVieja = vieja == null ? -1 : ((vieja[0] & 0xFF) << 24) | ((vieja[1] & 0xFF) << 16) | ((vieja[2] & 0xFF) << 8) | (vieja[3] & 0xFF);
        int ultima = numeroTrama.get();
        comprueba(numVieja > ultima - SesionGemini.MAX_AUDIO_EN_COLA - 5, "red atorada: se tira lo MÁS VIEJO; en la cola queda lo reciente (la más vieja es la "
                + numVieja + " de " + ultima + ")");
        int avisosCola = 0;
        for (String l : Bitacora.copia()) if (l.startsWith("Micrófono: la red no da abasto")) avisosCola++;
        comprueba(avisosCola == 1, "red atorada: el aviso de la cola llena sale UNA vez (" + avisosCola + ")");
        final AtomicLong duro = new AtomicLong(-1);
        Thread cierre = new Thread(() -> { long a0 = System.currentTimeMillis(); s.cerrar(); duro.set(System.currentTimeMillis() - a0); }, "cierre-prueba");
        cierre.setDaemon(true);
        cierre.start();
        cierre.join(3000);
        comprueba(!cierre.isAlive() && duro.get() >= 0 && duro.get() < 1000, "red atorada: cerrar() vuelve sin esperar a la red (" + (cierre.isAlive() ? "sigue trabado" : duro.get() + " ms") + ")");
        parar.set(true);
        Thread.sleep(1000);
        int vivos = 0;
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            String n = t.getName();
            if (t.isAlive() && (n.equals("ws-emisor") || n.equals("ws-gemini") || n.equals("ws-cierre"))) { vivos++; System.out.println("  hilo vivo: " + n); }
        }
        comprueba(vivos == 0, "red atorada: tras cerrar() no queda vivo ningún hilo del socket (emisor, lector, cierre)");
        comprueba(avisos.get() == 0, "red atorada: cerrar() de la app no produce onError ni onCerrada");
        soltar.countDown();
        srv.close();
    }
}
