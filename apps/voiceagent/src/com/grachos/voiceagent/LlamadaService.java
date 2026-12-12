// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.Process;
import android.speech.tts.TextToSpeech;
import android.view.accessibility.AccessibilityManager;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;

import com.grachos.voiceagent.audio.AdbLocal;
import com.grachos.voiceagent.audio.FuenteAudio;
import com.grachos.voiceagent.audio.ConexionAyudante;
import com.grachos.voiceagent.audio.FuenteAyudante;
import com.grachos.voiceagent.audio.FuenteNativa;
import com.grachos.voiceagent.audio.FuenteRaiz;
import com.grachos.voiceagent.audio.PerfilAudio;
import com.grachos.voiceagent.audio.RaizUtil;
import com.grachos.voiceagent.audio.SumideroAudio;
import com.grachos.voiceagent.audio.SumideroAyudante;
import com.grachos.voiceagent.audio.SumideroNativo;
import com.grachos.voiceagent.audio.SumideroRaiz;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Servicio en primer plano (tipo micrófono) de «Android Voice Agent», arquitectura v2:
 * la app habla DIRECTO con Gemini Live desde el cel (sin la Mac).
 *
 *   abre la sesión de Gemini → marca cuando Gemini confirma el setup (espec §11; si no abre, no marca)
 *   → al contestar pone altavoz y empieza la conversación → reproduce por el altavoz la voz de Aria
 *   → cuelga. El camino del audio es acústico (altavoz ↔ micrófono del propio cel).
 *
 * Avisos «Sistema:» (textos de `puente/lib/persona.mjs`, espec §8 y §11): saludo de respaldo si nadie
 * habla en 12 s (20 s con la activa aproximada), aviso de silencio (12 s, máx. 2) y aviso de tiempo
 * antes del techo.
 *
 * Fusibles de gasto (el gasto de Aria para en ≤ 1 s cuando cuelga cualquiera de los dos):
 *   a) IDLE de la línea → cierra la sesión, para audio y se detiene.
 *   b) techo por llamada (max_min) → se despide, cierra Gemini y cuelga.
 *   c) vigilante: 30 s sin mensaje del servidor o 10 s sin micrófono → cierra.
 *   d) herramienta `colgar` (function calling) → como (a).
 *   h) cualquier error del socket → limpia todo.
 *   l) tope de timbre (max_timbre_s, solo con el InCallService): DIALING sin STATE_ACTIVE → cuelga y cierra
 *      Gemini antes del buzón; el micrófono no se abre antes de STATE_ACTIVE.
 *   m) red atorada (2.4): una escritura hacia Google trabada 5 s → cierra y cuelga. Con la red atorada nada
 *      espera al socket: la sesión sale por una cola con su propio hilo y cerrarla tarda ≤ 300 ms.
 *   n) vida del token (2.4): si el token vence antes del techo, el techo se adelanta para que Aria alcance a
 *      despedirse antes de que Google corte con 1011.
 *
 * Ruta ESTRICTA (2.4): `llamar` solo marca con el InCallService (appop MANAGE_ONGOING_CALLS), que es el único que
 * sabe cuándo contestan; sin él no marca. Escape solo de laboratorio: `--es ruta_clasica 1` (activa aproximada).
 * El token se pide con el techo de la llamada (`max_min`) y el modo del preámbulo (`modo`). La bitácora trae marcas
 * de latencia por turno (MarcasLatencia), los huecos del servidor (HuecoServidor) y lo que tiran las colas.
 *
 * Grabación manual (2.5): solo con `--es grabar 1` (o el interruptor de la pantalla) en `llamar` o `persona`. Al
 * abrir la sesión, Aria recibe el aviso como contexto para decirlo al presentarse; si termina un turno sin
 * decirlo, se le pide una vez. Desde que empieza la conversación se graban el micrófono, su voz y la transcripción
 * en `files/llamadas/<fecha_hora>/` (Grabacion). Sin aviso no hay grabación; nada se borra; el número no se anota.
 *
 * Bocina (2.6): por omisión la app pide la bocina al marcar y al contestar. Con `--es bocina 0` (o el interruptor
 * «Sin bocina» de la pantalla) no pide ninguna ruta: la llamada se queda donde la ponga Telecom (auricular, audífonos
 * con cable o Bluetooth), y la bitácora anota la ruta en efecto y cada cambio de ruta. Vale solo para esa orden.
 *
 * Modos: `llamar` (normal), `solo_marcar` (plan B: marca y pone altavoz, sin captura ni Gemini),
 * `persona` (prueba sin llamada: abre Gemini con micrófono y altavoz, sin marcar).
 */
public class LlamadaService extends Service {
    private static final String CANAL = "llamada";
    private static final int ID_NOTIFICACION = 7;

    // Claves de los extras de los intents de control.
    static final String EXTRA_CMD = "cmd";       // llamar | solo_marcar | persona | colgar | tono | tono_sostenido | parar_tono | tts | grabar | config | importar_secreto | importar_perfil_audio | estado
    static final String EXTRA_NUMERO = "numero";
    static final String EXTRA_TAREA = "tarea";    // lo que Aria debe hacer EN ESTA llamada (se suma a sus reglas fijas; máx. 1500 caracteres). No se guarda
    static final String EXTRA_PAUSA = "pausa_s";  // campaña: segundos entre una llamada y la siguiente (10–600; 30)
    static final String EXTRA_TELEFONO = "telefono";    // entrante_wa: número de quien llama, si se pudo saber (el título suele ser un nombre)
    static final String EXTRA_WA_PAQUETE = "wa_paquete"; // entrante_wa: de cuál WhatsApp (normal o Business) llegó la llamada
    static final String EXTRA_WHATSAPP = "whatsapp"; // campaña: 1 = llamadas de WhatsApp (como «llamar_whatsapp»); 0 = llamada telefónica
    static final String EXTRA_TOKEN = "token";    // token efímero de Gemini (NUNCA se registra)
    static final String EXTRA_WORKER = "worker";  // URL del Worker que acuña el token
    static final String EXTRA_SECRETO = "secreto"; // secreto del dispositivo (se guarda; no se registra)
    static final String EXTRA_MAXMIN = "maxmin";
    static final String EXTRA_MAX_TIMBRE = "max_timbre_s"; // ruta InCallService: cuelga si no contestan en N s desde DIALING (5–60; 20)
    static final String EXTRA_MODO = "modo";      // servicios | persona | flexible: preámbulo que acuña el Worker (config lo guarda)
    static final String EXTRA_RUTA_CLASICA = "ruta_clasica"; // 1 = escape de laboratorio: marcar sin InCallService (por llamada)
    static final String EXTRA_UMBRAL_VOZ = "umbral_voz"; // RMS de trama para las marcas de latencia (50–20000; 300; por llamada)
    static final String EXTRA_GRABAR = "grabar"; // 1 = grabar ESTA llamada (micrófono, voz de Aria y transcripción); no se guarda (2.5)
    static final String EXTRA_BOCINA = "bocina"; // 0 = NO pedir la bocina en esta orden: la ruta la deja Telecom (2.6); 1 = como siempre. No se guarda
    static final String EXTRA_FUENTE = "fuente";  // comunicacion | mic | reconocimiento
    static final String EXTRA_USO = "uso";        // voz | media | asistente
    static final String EXTRA_AEC = "aec";        // on | off
    static final String EXTRA_API = "api";        // v1beta | v1alpha (versión de la API de Gemini)
    static final String EXTRA_MODO_PRUEBA = "modo_prueba"; // 1 = contra el mock de puente (ws:// a LAN)
    static final String EXTRA_WSBASE = "wsbase";   // modo prueba: base ws://ip:puerto/...GenerativeService
    static final String EXTRA_TOKENURL = "tokenurl"; // https:// = Worker de producción (como worker); en modo prueba, el local http://127.0.0.1:8797/token
    static final String EXTRA_SECRETO_PRUEBA = "secreto_prueba"; // modo prueba: secreto FALSO, solo en memoria
    static final String EXTRA_AYUDANTE = "ayudante";              // sin root: 1 = el audio de la llamada pasa por el ayudante de «shell» (sondeo.Ayudante, 127.0.0.1)
    static final String EXTRA_RAIZ = "raiz";                      // 2.7: 1 = usar tinymix+tinyplay+tinycap vía su (ruta I-3 real)
    static final String EXTRA_SALUDAR = "saludar";                // 2.7: 1 = Aria saluda apenas conecte (sin esperar los 12 s de respaldo)
    static final String EXTRA_WAV_CONTESTAR = "wav_contestar";    // 2.7: ruta a WAV PCM 16-bit mono 16 kHz que se reproduce al pasar la línea a ACTIVE (requiere raiz=1)
    static final String EXTRA_FRASE = "frase";                    // 2.7: texto del saludo inmediato (sólo con --es saludar 1); si no viene, se usa SISTEMA_SALUDO canónico
    static final String EXTRA_DEMORA_SALUDO = "demora_saludo_s";  // 2.7: estrategia del saludo inmediato en ruta aprox (-1 = 500 ms inmediato (compat); 0 = auto fin de ringback (default); N>0 = fijo N s). Vale solo esta orden.
    static final String EXTRA_GANANCIA_TTS = "ganancia_tts";      // 2.7: ganancia digital de la voz de Aria en raíz (décimas: 10=1.0x…50=5.0x; default 30=3.0x ≈ +9.5 dB). Clamp int16. Vale solo esta orden.
    static final String EXTRA_PREENFASIS = "preenfasis";          // v7 FIX A: pre-énfasis IIR 1er orden antes de ganancia (centésimas de α: 0=off default (v6-exacto); 12=α=0.12 opt-in; max 30). Compensa rolloff AMR-WB. Vale solo esta orden.
    static final String EXTRA_SOFTCLIP_KNEE = "softclip_knee";    // v7 FIX D: headroom del tanh (décimas: 10=×1.0 default v6; 11..15 más headroom). Vale solo esta orden.
    static final String EXTRA_DITHER_TTS = "dither_tts";          // v7 FIX B: amplitud del dither en silencio del pacer (int16: 0=off default (v6-exacto); 2=±2 opt-in ≈-84 dBFS; max 8). Vale solo esta orden.
    static final String EXTRA_PREFILL_MS = "prefill_ms";          // v7 FIX C: prefill del pacer en ms (default 500; min 100; max 2000). Vale solo esta orden.
    static final String EXTRA_HPF_HZ = "hpf_hz";                  // v7.4: HPF 1er orden pre-pipe (0=off default v7.3-exacto; 1..200 Hz; típico 80..120). Elimina rumble sub-fc para liberar headroom al soft-clip. Vale solo esta orden.
    static final String EXTRA_MUTE_MIC_FIX = "mute_mic_fix";      // v7.1 FIX A opt-in: 0=OFF default (v6-exacto, uplink OK, eco acústico presente); 1=ON (mutea el mic físico; rompe uplink en SM-A72, solo A/B lab). Vale solo esta orden.

    static final String MODO_LLAMAR = "llamar", MODO_SOLO_MARCAR = "solo_marcar", MODO_PERSONA = "persona";

    private static LlamadaService activo;

    // Configuración.
    private String numero = ""; // lo pone el usuario (UI o --es numero); vacío = no marca
    private volatile String token = "";        // de adb; sirve una vez (uses: 1) y se olvida al usarlo
    private String workerUrl = "";
    private int maxMin = 3;                 // techo por defecto; tope 5 (fusible b); el token vive 60 + max_min·60 + 30 s
    private int maxTimbreS = Ajustes.MAXTIMBRE_DEFECTO; // fusible l (solo con el InCallService)
    private int fuenteMic = MediaRecorder.AudioSource.VOICE_COMMUNICATION;
    private int usoAudio = AudioAttributes.USAGE_VOICE_COMMUNICATION;
    private String aec = "default";
    private boolean appopIncall;                // ¿concedido MANAGE_ONGOING_CALLS? (InCallService opcional)
    // Mismo valor que AppOpsManager.OPSTR_MANAGE_ONGOING_CALLS, que es @hide en el SDK.
    private static final String OP_MANAGE_ONGOING_CALLS = "android:manage_ongoing_calls";
    private String apiGemini = SesionGemini.API_DEFECTO; // v1beta | v1alpha (--es api)
    private boolean modoPrueba;                 // solo con --es modo_prueba 1 y hosts de LAN privada
    private String wsBase = "";
    private String tokenUrl = "";
    private volatile boolean vioOffhook;        // ¿la línea ya pasó por OFFHOOK? (ignora el IDLE inicial del callback)
    private volatile long tOffhookMs;           // primer OFFHOOK de la saliente (≈ DIALING): respaldo del tope de timbre
    private String secretoPrueba = "";          // modo prueba: el del Worker local (falso); nunca se guarda
    static final String ARCHIVO_PERFIL_AUDIO = "perfil_audio.json"; // importar_perfil_audio: lo deja configurar_app por adb push
    static final String ARCHIVO_SECRETO = "secreto.txt"; // importar_secreto: lo deja la Mac por tubería adb
    private boolean altavozPedido;              // ponerAltavoz pidió el altavoz al sistema: se suelta al terminar
    private String modoPreambulo = Ajustes.MODO_DEFECTO; // --es modo (lo guardado por config, o el de esta orden)
    private boolean rutaClasica;                // --es ruta_clasica 1 (solo esta orden): marcar sin InCallService
    private boolean ayudanteVoip;               // --es ayudante voip: llamada de WhatsApp (políticas de audio) en vez de llamada por chip
    private boolean rutaAyudante;               // --es ayudante 1 (solo esta orden): fuente/sumidero por el socket del ayudante sin root
    private boolean rutaRaiz;                   // 2.7 --es raiz 1 (solo esta orden): sumidero/fuente por su+tinymix+tinyplay/tinycap
    private boolean saludarAlContestar;         // 2.7 --es saludar 1 (solo esta orden): Aria saluda apenas conecte
    private String wavContestar;                // 2.7 --es wav_contestar <ruta> (solo esta orden): WAV que se dispara al ACTIVE con raiz=1
    private volatile boolean wavContestarDisparado; // ya se arrancó el hilo del WAV en esta orden (idempotente entre OFFHOOK/aprox/activaReal)
    private String fraseSaludo;                 // 2.7 --es frase <texto> (solo esta orden): texto del saludo inmediato cuando --es saludar 1; vacío/null = SISTEMA_SALUDO
    private int demoraSaludoS;                  // 2.7 --es demora_saludo_s N (solo esta orden): -1 inmediato (compat 500 ms) · 0 auto fin de ringback (default) · N>0 fijo N s
    private int gananciaTtsDecimas = 30;        // 2.7 --es ganancia_tts N (solo esta orden; décimas): 10=1.0x…50=5.0x; default 30=3.0x (+9.5 dB) solo en ruta raíz. La grabación conserva el nivel original.
    private int preenfasisCentesimas = 0;       // v7 FIX A --es preenfasis N (solo esta orden; centésimas de α): 0=off default (v6-exacto); 12=α=0.12 opt-in compensa rolloff AMR-WB. La grabación conserva el nivel original.
    private int softclipKneeDecimas = 10;       // v7 FIX D --es softclip_knee N (solo esta orden; décimas de headroom): 10=×1.0 (default, tanh v6 exacto); 11..15 más headroom. Solo en ruta raíz.
    private int ditherTts = 0;                  // v7 FIX B --es dither_tts N (solo esta orden; int16 amp): 0=off default (cero puro v6-exacto); 2=±2 opt-in (≈-84 dBFS). Pasa a SumideroRaiz.
    private int prefillTtsMs = 500;             // v7 FIX C --es prefill_ms N (solo esta orden; ms): default 500 (v6); min 100; max 2000. Pasa a SumideroRaiz.
    private int hpfHz = 0;                      // v7.4 --es hpf_hz N (solo esta orden; Hz): 0=off default (v7.3-exacto); 80..120 típico; max 200. HPF 1er orden pre-pipe en aplicarGananciaPcm16 (antes del pre-énfasis).
    private int muteMicFix = 0;                 // v7.1 --es mute_mic_fix N (solo esta orden): 0=OFF default v6-exacto; 1=ON mutea mic físico con setMicrophoneMute (rompe UPLINK en SM-A72 Qualcomm: el mute es post-mixer del VoiceStream TX y silencia también Incall_Music_MM2). Preservado solo para A/B futuro cuando sepamos cómo evitar que mute también el UP.
    private volatile int preenfasisEstado;      // v7 FIX A estado del IIR 1er orden entre chunks del MISMO reproductor. Reset en reiniciarEstado().
    private volatile float hpfXPrev;            // v7.4 HPF 1er orden: x[n-1] entre chunks del MISMO reproductor. Reset en reiniciarEstado().
    private volatile float hpfYPrev;            // v7.4 HPF 1er orden: y[n-1] entre chunks del MISMO reproductor. Reset en reiniciarEstado().
    private Thread hiloWavContestar;            // referencia al hilo del WAV, para interrumpirlo en terminar()/onDestroy()
    private volatile SumideroAudio sumideroWavContestar; // sumidero abierto por el hilo del WAV, para cerrarlo si lo matan
    private int umbralVoz = MarcasLatencia.UMBRAL_DEFECTO; // --es umbral_voz (solo esta orden)
    private volatile boolean grabar;            // --es grabar 1 (solo esta orden): grabar la llamada (2.5); la lee el lector del socket
    private boolean bocina = true;              // --es bocina 0 (solo esta orden): no pedir la bocina; la ruta la deja Telecom (2.6)
    private volatile Grabacion grabacion;       // abierta desde que empieza la conversación hasta terminar()
    private volatile boolean grabacionMencionada; // Aria ya dijo que se graba (su transcripción)
    private volatile boolean recordatorioGrabacion; // ya se le pidió UNA vez que lo diga
    private volatile boolean turnoConVoz;       // el turno de Aria en curso ya trajo audio
    private final StringBuilder turnoPersona = new StringBuilder(); // transcripción del turno en curso
    private volatile long venceTokenMs;         // cuándo vence el token del Worker (reloj del cel); 0 = no se sabe
    private volatile MarcasLatencia marcas = new MarcasLatencia(MarcasLatencia.UMBRAL_DEFECTO);
    private volatile int trozosVozTirados;      // la cola de voz se llenó y tiró lo más viejo (lo escribe el lector)

    // Sesión abierta ANTES de marcar (espec §11.1) y conversación desde la activa.
    private String tareaLlamada = "";               // «tarea» de esta llamada (la manda el Worker a Gemini); vale solo esta orden
    /** Avance de la campaña para la pantalla (mismo proceso): la Activity lo lee cada segundo. */
    static final class Progreso {
        static volatile boolean activa, detenida;
        static volatile int total, actual, contestadas, sinRespuesta, fallos;
        static volatile String ahora = "", archivo = "", motivo = "";
    }

    private volatile boolean campanaActiva;         // hay una campaña de llamadas en marcha: terminar() no cierra el servicio entre llamadas
    private volatile boolean campanaParar;          // el dueño pidió parar la campaña (o colgó)
    private volatile boolean intentoCerrado;        // la llamada que lanzó la campaña ya terminó (contestada o no)
    private volatile String resultadoIntento = "";  // contestada | no_contesto | fallo | cancelado
    private volatile boolean errorDeConexion;       // el intento falló porque no hay ADB local / ayudante: no tiene sentido seguir
    private volatile boolean waDesdeCero;           // campaña: antes de cada llamada se cierra WhatsApp (queda en un estado limpio y vuelve a salir el botón «Llamar»)
    private volatile boolean guardia;             // «Contestar llamadas entrantes» encendido: el servicio queda residente esperando
    private volatile boolean entrante;            // esta orden es una llamada ENTRANTE que Aria contesta
    private volatile boolean entranteContestada;  // ya le dije al sistema que conteste (si no, nunca cuelgo: la entrante sigue sonando)
    private volatile long tEntranteMs;            // cuándo empezó a sonar
    private static final int MSG_SALIENTE = 0, MSG_ENTRANTE = 1, MSG_CORTE = 2; // cuál mensaje escrito de WhatsApp
    private volatile String waDestino = "", waNombre = ""; // a quién se marcó por WhatsApp (para escribirle si no contesta) y cómo se llama
    private volatile String paqueteWaOrden = "";    // WhatsApp de ESTA orden (si vacío, el elegido en Ajustes)
    private volatile boolean direccionEntrante;   // esta orden es una llamada que Aria CONTESTA (chip o WhatsApp): usa el favorito de entrantes
    private volatile boolean entranteWaContestada; // WhatsApp entrante: ya toqué «Contestar» (después de eso ya no me hago a un lado)
    private volatile boolean marcandoWa;           // «llamar_whatsapp» está marcando o esperando que contesten
    private volatile boolean cancelaMarcaWa;        // llegó «colgar» mientras se marcaba
    private volatile java.util.Set<String> waPrevios;   // llamadas de WhatsApp que ya estaban en Telecom (fantasmas) cuando empezó esta; null = sin foto
    private volatile String waId = "";                  // id en Telecom de LA llamada que sigo (se fija al verla por primera vez)
    private volatile boolean waMarcadaPorMi;        // la llamada de WhatsApp la marcó esta app: al terminar se cuelga
    private volatile boolean enCurso;           // hay un modo en marcha: otro «llamar» se ignora
    private boolean marcarAlEstarLista;         // MODO_LLAMAR: se marca al llegar setupComplete
    private boolean sesionFueLista;             // ¿llegó setupComplete en esta llamada?
    private boolean tokenDelWorker;             // el token salió del Worker (se puede pedir otro UNA vez)
    private boolean reintentoTokenUsado;        // espec §9: otro token, una sola vez, si cerró antes del setup
    private volatile String modeloToken = "";   // el modelo que dijo el Worker
    private int generacionSesion;               // invalida una preparación vieja
    private volatile boolean enConversacion;
    private boolean conversacionAprox;          // la activa fue aproximada (OFFHOOK): puede seguir sonando
    private volatile long tMarcadoMs, tConversacionMs, tPrimerAudioMs, tPrimeraVozMs;
    private volatile long ultimaVozMs, ultimaActividadMs, ultimoTonoMs;
    private volatile boolean interlocutorHablando, enTonoAhora;
    private boolean saludoPedido;
    private int empujones;                      // avisos de silencio mandados (máx. 2)
    private ScheduledFuture<?> aperturaWatchdog, avisoTiempo, saludoReintento;

    // Textos «Sistema:» de puente/lib/persona.mjs (SISTEMA, español). El prompt del token los explica.
    static final String SISTEMA_SALUDO = "Sistema: la llamada ya conectó, pero la otra persona no ha dicho nada o no se le oyó. Saluda ahora con tu primera frase de la llamada.";
    static final String SISTEMA_SILENCIO = "Sistema: la otra persona lleva un rato sin hablar o no se le oye. Pregúntale en una frase corta si te escucha bien.";
    static String sistemaAviso(long segundos) {
        return SesionGemini.sistemaAviso(segundos);
    }

    private String modo = MODO_LLAMAR;
    private volatile String estadoLlamada = "idle"; // idle | dialing | active | ended
    private boolean terminada;

    private AudioManager am;
    private TelecomManager telecom;
    private TelephonyManager telefonia;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifiLock;

    private volatile SesionGemini sesion;

    private volatile boolean capturando;
    private Thread hiloCaptura;
    private AcousticEchoCanceler cancelaEco;

    private volatile boolean reproduciendo;
    private Thread hiloReproduccion;
    private final LinkedBlockingQueue<byte[]> colaVoz = new LinkedBlockingQueue<>();
    private SumideroAudio reproductor; // referencia para vaciarlo si Aria es interrumpida
    private static final int MAX_CHUNKS_VOZ = 60;

    // Medio dúplex: no mandar micrófono mientras Aria habla y 500 ms después.
    private volatile boolean personaHablando;
    private volatile long personaHablaHastaMs;

    // Vigilante de inactividad (fusible c) y de red atorada (fusible m).
    static final long RED_ATORADA_MS = 5000;
    private volatile long ultimoDelServidor;
    private volatile long ultimoMicrofono;
    private final ScheduledExecutorService temporizadores = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> vigilante;
    private ScheduledFuture<?> techoLlamada;
    private ScheduledFuture<?> marcadoWatchdog; // corta si nunca llega OFFHOOK tras marcar
    private final TopeTimbre topeTimbre = new TopeTimbre(temporizadores); // fusible l
    private ScheduledFuture<?> drenajeColgar;   // cuelga cuando la despedida termina de sonar
    private volatile boolean colgarPendiente;
    private volatile long ultimoAudioMs;

    // Diagnostico: tono sostenido (mide la ruta MEDIA antes y durante la llamada).
    private volatile boolean tonoSostenido;
    private Thread hiloTono;

    private TextToSpeech tts;

    private final ExecutorService accion = Executors.newSingleThreadExecutor();
    private final Executor hiloTelefonia = Executors.newSingleThreadExecutor();
    private TelephonyCallback callback;
    private boolean enPrimerPlano;

    // --- Ciclo de vida -------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        activo = this;
        am = getSystemService(AudioManager.class);
        telecom = getSystemService(TelecomManager.class);
        telefonia = getSystemService(TelephonyManager.class);
        PowerManager pm = getSystemService(PowerManager.class);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "persona:llamada");
        WifiManager wm = getSystemService(WifiManager.class);
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "persona:llamada");

        NotificationChannel canal = new NotificationChannel(CANAL, "Llamada de Aria", NotificationManager.IMPORTANCE_LOW);
        canal.setDescription("Aviso mientras Aria tiene una sesión de voz o una llamada en curso");
        getSystemService(NotificationManager.class).createNotificationChannel(canal);

        // Lo que guardó `config` (el servicio muere al colgar; sin esto, `llamar` olvidaría el Worker y el techo).
        workerUrl = Ajustes.worker(this);
        maxMin = Ajustes.maxMin(this);
        maxTimbreS = Ajustes.maxTimbre(this);
        modoPreambulo = Ajustes.modo(this);
        getExternalFilesDir(null); // crea …/files/ para que la Mac pueda dejar secreto.txt
        alDesbloquear = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (enEsperaWa != null) Bitacora.log("Desbloqueo detectado; hay un mensaje de WhatsApp en espera.");
                alDesbloquearWa();
            }
        };
        registerReceiver(alDesbloquear, new android.content.IntentFilter(Intent.ACTION_USER_PRESENT), Context.RECEIVER_NOT_EXPORTED);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!enPrimerPlano) {
            startForeground(ID_NOTIFICACION, notificacion("Android Voice Agent", "Listo"),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            enPrimerPlano = true;
        }
        String cmd = intent != null ? intent.getStringExtra(EXTRA_CMD) : null;
        if (cmd == null) cmd = "estado";
        final Intent in = intent;
        final String comando = cmd;
        enAccion(() -> ejecutar(comando, in));
        return START_NOT_STICKY;
    }

    private void ejecutar(String cmd, Intent intent) {
        switch (cmd) {
            case "llamar":
            case "solo_marcar":
            case "persona":
                if (enCurso) { // antes de aplicar nada: una orden repetida no debe tocar los ajustes de la que va
                    Bitacora.log("Ya hay una llamada o sesión en curso (" + modo + "); ignoro «" + cmd + "» y sus ajustes. Cuelga primero.");
                    break;
                }
                prepararOrden();
                aplicarConfig(intent);
                // Versión pública: no hay número por omisión. Sin número no se marca ni se pide token (cero gasto).
                if (!"persona".equals(cmd) && (numero == null || numero.replaceAll("[^0-9+]", "").isEmpty())) {
                    Bitacora.log("No hay número: escríbelo en la app o manda --es numero <TU_NUMERO>. "
                            + "Usa solo números tuyos o de personas que aceptaron recibir la llamada. No marqué.");
                    break;
                }
                iniciar("llamar".equals(cmd) ? MODO_LLAMAR : "solo_marcar".equals(cmd) ? MODO_SOLO_MARCAR : MODO_PERSONA);
                break;
            case "guardia":
                guardia = true;
                if (!enCurso && !marcandoWa && !campanaActiva) actualizarNotificacion("Entrantes", "Esperando llamadas entrantes");
                Bitacora.log("Guardia de entrantes encendida (" + (Ajustes.entrantesCualquiera(this) ? "a cualquiera" : "solo la lista")
                        + ", tras " + Ajustes.entrantesTimbres(this) + " timbres, máx. " + Ajustes.entrantesMaxDia(this) + " al día).");
                break;
            case "guardia_off":
                guardia = false;
                Bitacora.log("Guardia de entrantes apagada.");
                if (!enCurso && !marcandoWa && !campanaActiva) {
                    paso("quitar el primer plano", () -> stopForeground(STOP_FOREGROUND_REMOVE));
                    enPrimerPlano = false;
                    stopSelf();
                }
                break;
            case "entrante":
                if (enCurso || marcandoWa || campanaActiva) {
                    Bitacora.log("Entrante: ya hay una llamada o sesión en curso; no contesto.");
                    break;
                }
                prepararOrden();
                numero = intent == null || intent.getStringExtra(EXTRA_NUMERO) == null ? "" : intent.getStringExtra(EXTRA_NUMERO);
                rutaAyudante = true;       // sin root: el audio pasa por el ayudante de «shell»
                saludarAlContestar = true; // Aria se presenta apenas conecta
                entrante = true;
                direccionEntrante = true;
                tEntranteMs = System.currentTimeMillis();
                Ajustes.sumarEntranteHoy(this);
                Bitacora.log("Entrante" + (numero.isEmpty() ? " (número oculto)" : " de " + numero) + ": abro la sesión de Aria y contesto tras "
                        + Ajustes.entrantesTimbres(this) + " timbres (hoy van " + Ajustes.entrantesHoy(this) + " de " + Ajustes.entrantesMaxDia(this) + ").");
                iniciar(MODO_LLAMAR);
                break;
            case "entrante_wa":
                if (enCurso || marcandoWa || campanaActiva) {
                    Bitacora.log("WhatsApp entrante: ya hay una llamada o sesión en curso; no contesto.");
                    break;
                }
                prepararOrden();
                numero = intent == null || intent.getStringExtra(EXTRA_NUMERO) == null ? "" : intent.getStringExtra(EXTRA_NUMERO);
                rutaAyudante = true;       // sin root: el audio de WhatsApp pasa por el ayudante de «shell» (modo voip)
                ayudanteVoip = true;
                saludarAlContestar = true; // Aria se presenta apenas conecta
                direccionEntrante = true;
                {
                    // A quién escribirle si cuelgan: el número (si se pudo saber) y el nombre del contacto para «{nombre}».
                    waDestino = intent == null || intent.getStringExtra(EXTRA_TELEFONO) == null ? "" : intent.getStringExtra(EXTRA_TELEFONO);
                    waNombre = MensajeWa.numeroDeTitulo(numero).isEmpty() && numero.length() <= 40 ? numero : "";
                    String pq = intent == null ? null : intent.getStringExtra(EXTRA_WA_PAQUETE);
                    paqueteWaOrden = Ajustes.WA_BUSINESS.equals(pq) ? Ajustes.WA_BUSINESS : Ajustes.WA_NORMAL.equals(pq) ? Ajustes.WA_NORMAL : "";
                }
                tEntranteMs = System.currentTimeMillis();
                Ajustes.sumarEntranteHoy(this);
                marcandoWa = true;         // ocupa el servicio mientras suena y se contesta
                cancelaMarcaWa = false;
                entranteWaContestada = false;
                Bitacora.log("WhatsApp entrante de «" + numero + "»: contesto tras " + Ajustes.entrantesTimbres(this) + " timbres (hoy van "
                        + Ajustes.entrantesHoy(this) + " de " + Ajustes.entrantesMaxDia(this) + "), por "
                        + (Ajustes.WA_BUSINESS.equals(paqueteWa()) ? "WhatsApp Business" : "WhatsApp") + ".");
                actualizarNotificacion("WhatsApp", "Entrante de " + numero);
                new Thread(this::atenderEntranteWa, "entrante-whatsapp").start();
                break;
            case "llamar_whatsapp":
                if (enCurso || marcandoWa) {
                    Bitacora.log("Ya hay una llamada o sesión en curso; ignoro «llamar_whatsapp». Cuelga primero.");
                    break;
                }
                prepararOrden();
                aplicarConfig(intent);
                rutaAyudante = true;
                ayudanteVoip = true;
                if (intent == null || !intent.hasExtra(EXTRA_SALUDAR)) saludarAlContestar = true; // Aria saluda ella primero al contestar
                String digitos = numero == null ? "" : numero.replaceAll("[^0-9]", "");
                if (digitos.length() < 8 || digitos.length() > 15) {
                    Bitacora.log("«llamar_whatsapp» necesita el número con código de país (8 a 15 dígitos, ej. 573001234567). No marqué. "
                            + "Usa solo números tuyos o de personas que aceptaron recibir la llamada.");
                    break;
                }
                marcandoWa = true;
                cancelaMarcaWa = false;
                waDesdeCero = false;
                waNombre = "";
                new Thread(() -> marcarWhatsapp(digitos), "marca-whatsapp").start();
                break;
            case "campana":
                if (campanaActiva) { Bitacora.log("Ya hay una campaña en marcha; ignoro la orden. Párala primero."); break; }
                if (enCurso || marcandoWa) { Bitacora.log("Hay una llamada en curso; cuelga antes de empezar una campaña."); break; }
                iniciarCampana(intent);
                break;
            case "acceso_notificaciones":
                // El sistema no siempre acepta que la app se dé a sí misma el acceso a notificaciones: se pide por el ADB local.
                try {
                    String r = shellLocal(NotificacionesWa.ordenAdb(this)).trim();
                    Thread.sleep(800);
                    Bitacora.log("Acceso a notificaciones por ADB: " + (NotificacionesWa.permitido(this) ? "concedido." : "el sistema aún no lo acepta" + (r.isEmpty() ? "." : " (" + r + ").")));
                } catch (java.net.ConnectException e) {
                    Bitacora.log("Acceso a notificaciones: " + AdbLocal.AYUDA_TCPIP + ". O actívalo a mano en Ajustes › Notificaciones › Acceso a notificaciones.");
                } catch (Exception e) {
                    Bitacora.log("Acceso a notificaciones: error (" + e + ").");
                }
                break;
            case "depuracion":
                // Prueba/manual: enciende la Depuración inalámbrica (necesita WRITE_SECURE_SETTINGS).
                Bitacora.log("Depuración inalámbrica: " + (Depuracion.encender(this) ? "encendida." : "no se pudo encender."));
                break;
            case "campana_parar":
                campanaParar = true;
                Bitacora.log(campanaActiva ? "Campaña: me detengo después de colgar la llamada en curso." : "No hay campaña en marcha.");
                if (campanaActiva) { if (marcandoWa) cancelaMarcaWa = true; terminar("campaña detenida"); }
                break;
            case "colgar":
                if (campanaActiva) campanaParar = true; // colgar a mano detiene también la campaña: no sigue llamando sola
                if (marcandoWa) cancelaMarcaWa = true;
                terminar("orden de colgar");
                break;
            case "tono":
                if (intent != null && intent.hasExtra(EXTRA_USO)) usoAudio = usoDe(intent.getStringExtra(EXTRA_USO));
                diagTono();
                break;
            case "tono_sostenido":
                if (intent != null && intent.hasExtra(EXTRA_USO)) usoAudio = usoDe(intent.getStringExtra(EXTRA_USO));
                diagTonoSostenido();
                break;
            case "parar_tono":
                pararTonoSostenido();
                break;
            case "tts":
                if (intent != null && intent.hasExtra(EXTRA_USO)) usoAudio = usoDe(intent.getStringExtra(EXTRA_USO));
                diagTts();
                break;
            case "grabar":
                if (intent != null && intent.hasExtra(EXTRA_FUENTE)) fuenteMic = fuenteDe(intent.getStringExtra(EXTRA_FUENTE));
                diagGrabar();
                break;
            case "iniciar_ayudante":
                new Thread(() -> arrancarAyudanteLocal(true), "arranca-ayudante").start();
                break;
            case "parar_ayudante":
                new Thread(this::pararAyudanteLocal, "para-ayudante").start();
                break;
            case "importar_secreto":
                importarSecreto();
                break;
            case "importar_perfil_audio":
                importarPerfilAudio(intent);
                break;
            case "config":
                aplicarConfig(intent, true);
                Bitacora.log("Guardado para las siguientes llamadas: worker=" + (Ajustes.worker(this).isEmpty() ? "ninguno" : Ajustes.worker(this))
                        + " · techo " + Ajustes.maxMin(this) + " min · timbre " + Ajustes.maxTimbre(this) + " s"
                        + " · modo " + Ajustes.modo(this)
                        + " · secreto " + (Tokens.secreto(this).isEmpty() ? "no" : "sí") + ".");
                Bitacora.log("Config: numero=" + numero + " maxmin=" + maxMin + " max_timbre_s=" + maxTimbreS
                        + " fuente=" + nombreFuente(fuenteMic) + " uso=" + nombreUso(usoAudio)
                        + " aec=" + aec + " token=" + (token.isEmpty() ? "no" : "sí") + " worker=" + (workerUrl.isEmpty() ? "no" : "sí")
                        + " modo_prueba=" + (modoPrueba ? "sí" : "no"));
                break;
            default:
                Bitacora.log("Perfil de audio raíz: " + Ajustes.perfilAudio(this).resumen());
                Bitacora.log("Estado: modo=" + modo + " llamada=" + estadoLlamada
                        + " · sesión " + (sesion != null && sesion.estaLista() ? "lista" : "no")
                        + " · captura " + (capturando ? "sí" : "no") + " · reproducción " + (reproduciendo ? "sí" : "no"));
        }
    }

    private void aplicarConfig(Intent intent) {
        aplicarConfig(intent, false);
    }

    /**
     * Lo que vale solo para UNA orden vuelve a su valor antes de aplicar los extras de la nueva: lo guardado por
     * `config` (lo mismo que lee onCreate) y lo de laboratorio que cuesta o desvía (ruta clásica, modo prueba, grabar, bocina 0). Si el
     * servicio sigue vivo entre dos órdenes, la segunda no hereda el techo que bajó el token ni el Worker de la primera.
     * Las perillas de audio (fuente, uso, aec) sí se quedan: fisica.sh y matriz.sh las fijan con `config` sin guardarlas.
     */
    /** El WhatsApp de esta orden: el de la llamada entrante, o el elegido en Ajustes. */
    private String paqueteWa() {
        return paqueteWaOrden.isEmpty() ? Ajustes.whatsappPaquete(this) : paqueteWaOrden;
    }

    private void prepararOrden() {
        waPrevios = null;
        waId = "";
        paqueteWaOrden = "";
        direccionEntrante = false;
        entrante = false;
        entranteContestada = false;
        entranteWaContestada = false;
        rutaClasica = false;
        rutaRaiz = false;
        rutaAyudante = false;
        ayudanteVoip = false;
        saludarAlContestar = false;
        wavContestar = null;
        fraseSaludo = null;
        demoraSaludoS = 0;
        gananciaTtsDecimas = 30;
        preenfasisCentesimas = 0;
        softclipKneeDecimas = 10;
        ditherTts = 0;
        prefillTtsMs = 500;
        hpfHz = 0;
        muteMicFix = 0;
        grabar = false;
        bocina = true;
        umbralVoz = MarcasLatencia.UMBRAL_DEFECTO;
        workerUrl = Ajustes.worker(this);
        maxMin = Ajustes.maxMin(this);
        maxTimbreS = Ajustes.maxTimbre(this);
        modoPreambulo = Ajustes.modo(this);
        modoPrueba = false;
        wsBase = "";
        tokenUrl = "";
        secretoPrueba = "";
        tareaLlamada = "";
    }

    /** `persistir` (solo `config`): la URL del Worker, el techo, el tope de timbre y el modo quedan guardados para las siguientes llamadas. */
    private void aplicarConfig(Intent intent, boolean persistir) {
        if (intent == null) return;
        if (intent.hasExtra(EXTRA_MODO_PRUEBA)) modoPrueba = "1".equals(valor(intent.getStringExtra(EXTRA_MODO_PRUEBA)));
        if (intent.hasExtra(EXTRA_NUMERO)) numero = intent.getStringExtra(EXTRA_NUMERO);
        if (intent.hasExtra(EXTRA_TAREA)) tareaLlamada = limpiarTarea(intent.getStringExtra(EXTRA_TAREA));
        if (intent.hasExtra(EXTRA_TOKEN)) token = valor(intent.getStringExtra(EXTRA_TOKEN)); // no se registra
        if (intent.hasExtra(EXTRA_WORKER)) fijarWorker(valor(intent.getStringExtra(EXTRA_WORKER)), persistir);
        if (intent.hasExtra(EXTRA_SECRETO)) {
            Tokens.guardarSecreto(this, valor(intent.getStringExtra(EXTRA_SECRETO)));
            Bitacora.log("Secreto del dispositivo guardado (no se muestra). Ojo: llegó por la línea de comandos; lo correcto es importar_secreto.");
        }
        if (intent.hasExtra(EXTRA_MAXMIN)) {
            maxMin = Ajustes.limitar(parseInt(intent.getStringExtra(EXTRA_MAXMIN), maxMin));
            if (persistir && !Ajustes.guardarMaxMin(this, maxMin)) Bitacora.log("No pude guardar el techo; vale solo para esta vez.");
        }
        if (intent.hasExtra(EXTRA_MAX_TIMBRE)) {
            maxTimbreS = Ajustes.limitarTimbre(parseInt(intent.getStringExtra(EXTRA_MAX_TIMBRE), maxTimbreS));
            if (persistir && !Ajustes.guardarMaxTimbre(this, maxTimbreS)) Bitacora.log("No pude guardar el tope de timbre; vale solo para esta vez.");
        }
        if (intent.hasExtra(EXTRA_MODO)) {
            String m = Ajustes.normalizarModo(intent.getStringExtra(EXTRA_MODO));
            if (m == null) {
                Bitacora.log("Modo «" + valor(intent.getStringExtra(EXTRA_MODO)) + "» no existe (servicios, persona o flexible); sigo con «" + modoPreambulo + "».");
            } else {
                modoPreambulo = m;
                if (persistir && !Ajustes.guardarModo(this, m)) Bitacora.log("No pude guardar el modo; vale solo para esta vez.");
            }
        }
        if (intent.hasExtra(EXTRA_RUTA_CLASICA)) rutaClasica = "1".equals(valor(intent.getStringExtra(EXTRA_RUTA_CLASICA)));
        if (intent.hasExtra(EXTRA_RAIZ)) {
            boolean pedido = "1".equals(valor(intent.getStringExtra(EXTRA_RAIZ)));
            if (pedido) {
                PerfilAudio.activar(Ajustes.perfilAudio(this));
                Bitacora.log("Perfil de audio raíz: " + PerfilAudio.activo().resumen());
                if (RaizUtil.sondearRaiz()) {
                    rutaRaiz = true;
                    Bitacora.log("Modo RAÍZ activo: la captura y la reproducción usan su+tinymix+tinyplay/tinycap (ruta I-3 real).");
                } else {
                    rutaRaiz = false;
                    Bitacora.log("Modo raíz pedido PERO el sondeo falló (su / binarios / mixers I-3). Sigo con la ruta nativa.");
                }
            } else {
                rutaRaiz = false;
            }
        }
        if (intent.hasExtra(EXTRA_AYUDANTE)) {
            String pedidoAyudante = valor(intent.getStringExtra(EXTRA_AYUDANTE));
            ayudanteVoip = "voip".equals(pedidoAyudante);
            rutaAyudante = "1".equals(pedidoAyudante) || ayudanteVoip;
            if (rutaAyudante) {
                if (rutaRaiz) { rutaRaiz = false; Bitacora.log("«ayudante» y «raiz» a la vez: gana el ayudante (sin root)."); }
                Bitacora.log("Modo SIN ROOT activo (" + (ayudanteVoip ? "llamada de WhatsApp/VoIP" : "llamada por chip") + "): el audio pasa por el ayudante de shell (127.0.0.1:" + ConexionAyudante.PUERTO + ").");
            }
        }
        if (intent.hasExtra(EXTRA_SALUDAR)) saludarAlContestar = "1".equals(valor(intent.getStringExtra(EXTRA_SALUDAR)));
        if (intent.hasExtra(EXTRA_WAV_CONTESTAR)) {
            if (persistir) Bitacora.log("«wav_contestar» no se guarda: se pide en cada llamada (--es wav_contestar /ruta).");
            else wavContestar = valor(intent.getStringExtra(EXTRA_WAV_CONTESTAR));
        }
        if (intent.hasExtra(EXTRA_FRASE)) {
            if (persistir) Bitacora.log("«frase» no se guarda: se pide en cada llamada (--es frase \"…\").");
            else fraseSaludo = valor(intent.getStringExtra(EXTRA_FRASE));
        }
        if (intent.hasExtra(EXTRA_DEMORA_SALUDO)) {
            if (persistir) Bitacora.log("«demora_saludo_s» no se guarda: se pide en cada llamada (--es demora_saludo_s N).");
            else {
                int v = parseInt(intent.getStringExtra(EXTRA_DEMORA_SALUDO), demoraSaludoS);
                if (v < -1) v = -1;
                if (v > 120) v = 120;
                demoraSaludoS = v;
            }
        }
        if (intent.hasExtra(EXTRA_GANANCIA_TTS)) {
            if (persistir) Bitacora.log("«ganancia_tts» no se guarda: se pide en cada llamada (--es ganancia_tts N; décimas).");
            else {
                int v = parseInt(intent.getStringExtra(EXTRA_GANANCIA_TTS), gananciaTtsDecimas);
                if (v < 10) v = 10;
                if (v > 50) v = 50;
                gananciaTtsDecimas = v;
            }
        }
        if (intent.hasExtra(EXTRA_PREENFASIS)) {
            if (persistir) Bitacora.log("«preenfasis» no se guarda: se pide en cada llamada (--es preenfasis N; centésimas de α).");
            else {
                int v = parseInt(intent.getStringExtra(EXTRA_PREENFASIS), preenfasisCentesimas);
                if (v < 0) v = 0;
                if (v > 30) v = 30;
                preenfasisCentesimas = v;
            }
        }
        if (intent.hasExtra(EXTRA_SOFTCLIP_KNEE)) {
            if (persistir) Bitacora.log("«softclip_knee» no se guarda: se pide en cada llamada (--es softclip_knee N; décimas).");
            else {
                int v = parseInt(intent.getStringExtra(EXTRA_SOFTCLIP_KNEE), softclipKneeDecimas);
                if (v < 10) v = 10;
                if (v > 20) v = 20;
                softclipKneeDecimas = v;
            }
        }
        if (intent.hasExtra(EXTRA_DITHER_TTS)) {
            if (persistir) Bitacora.log("«dither_tts» no se guarda: se pide en cada llamada (--es dither_tts N; int16 amp).");
            else {
                int v = parseInt(intent.getStringExtra(EXTRA_DITHER_TTS), ditherTts);
                if (v < 0) v = 0;
                if (v > 8) v = 8;
                ditherTts = v;
            }
        }
        if (intent.hasExtra(EXTRA_PREFILL_MS)) {
            if (persistir) Bitacora.log("«prefill_ms» no se guarda: se pide en cada llamada (--es prefill_ms N; ms).");
            else {
                int v = parseInt(intent.getStringExtra(EXTRA_PREFILL_MS), prefillTtsMs);
                if (v < 100) v = 100;
                if (v > 2000) v = 2000;
                prefillTtsMs = v;
            }
        }
        if (intent.hasExtra(EXTRA_HPF_HZ)) {
            if (persistir) Bitacora.log("«hpf_hz» no se guarda: se pide en cada llamada (--es hpf_hz N; Hz).");
            else {
                int v = parseInt(intent.getStringExtra(EXTRA_HPF_HZ), hpfHz);
                if (v < 0) v = 0;
                if (v > 200) v = 200;
                hpfHz = v;
            }
        }
        if (intent.hasExtra(EXTRA_MUTE_MIC_FIX)) {
            if (persistir) Bitacora.log("«mute_mic_fix» no se guarda: se pide en cada llamada (--es mute_mic_fix N; 0=OFF default; 1=ON).");
            else {
                int v = parseInt(intent.getStringExtra(EXTRA_MUTE_MIC_FIX), muteMicFix);
                if (v < 0) v = 0;
                if (v > 1) v = 1;
                muteMicFix = v;
                if (v == 1) Bitacora.log("v7.1 FIX A opt-in: --es mute_mic_fix 1 → silenciarMicFisicoRaiz activo. ATENCIÓN: en SM-A72 Qualcomm esto rompe el UPLINK VoLTE (el mute es post-mixer y silencia también Incall_Music_MM2). Solo para A/B de laboratorio.");
            }
        }
        if (intent.hasExtra(EXTRA_UMBRAL_VOZ)) {
            umbralVoz = MarcasLatencia.limitar(parseInt(intent.getStringExtra(EXTRA_UMBRAL_VOZ), umbralVoz));
        }
        if (intent.hasExtra(EXTRA_GRABAR)) {
            if (persistir) Bitacora.log("«grabar» no se guarda: se pide en cada llamada (--es grabar 1).");
            else grabar = "1".equals(valor(intent.getStringExtra(EXTRA_GRABAR)));
        }
        if (intent.hasExtra(EXTRA_BOCINA)) {
            if (persistir) Bitacora.log("«bocina» no se guarda: se pide en cada llamada (--es bocina 0).");
            else bocina = !"0".equals(valor(intent.getStringExtra(EXTRA_BOCINA)));
        }
        if (intent.hasExtra(EXTRA_FUENTE)) fuenteMic = fuenteDe(intent.getStringExtra(EXTRA_FUENTE));
        if (intent.hasExtra(EXTRA_USO)) usoAudio = usoDe(intent.getStringExtra(EXTRA_USO));
        if (intent.hasExtra(EXTRA_AEC)) aec = intent.getStringExtra(EXTRA_AEC);
        if (intent.hasExtra(EXTRA_API)) apiGemini = valor(intent.getStringExtra(EXTRA_API));
        if (intent.hasExtra(EXTRA_WSBASE)) wsBase = valor(intent.getStringExtra(EXTRA_WSBASE));
        if (intent.hasExtra(EXTRA_TOKENURL)) {
            String u = valor(intent.getStringExtra(EXTRA_TOKENURL));
            // https:// fuera del modo prueba es el Worker de producción (mismo efecto que --es worker).
            if (!modoPrueba && u.startsWith("https://")) fijarWorker(u, persistir);
            else tokenUrl = u;
        }
        if (intent.hasExtra(EXTRA_SECRETO_PRUEBA)) secretoPrueba = valor(intent.getStringExtra(EXTRA_SECRETO_PRUEBA)); // no se registra
        if (modoPrueba && !sonLanPrivadas()) {
            Bitacora.log("MODO PRUEBA rechazado: wsbase/tokenurl deben apuntar a una IP privada de LAN. Sigo con TLS a Google.");
            modoPrueba = false;
            wsBase = "";
            tokenUrl = "";
        }
    }

    /** URL del Worker de producción (https con host). Vacía = ninguna. */
    private void fijarWorker(String url, boolean persistir) {
        if (!url.isEmpty() && !Ajustes.esWorkerValido(url)) {
            Bitacora.log("URL del Worker rechazada: debe ser https:// con host. Sigue la anterior.");
            return;
        }
        workerUrl = url;
        if (persistir && !Ajustes.guardarWorker(this, url)) Bitacora.log("No pude guardar la URL del Worker; vale solo para esta vez.");
    }

    /**
     * Secreto del aparato desde un archivo que la Mac deja por tubería adb (nunca por la línea de comandos):
     * lee …/files/secreto.txt, guarda el contenido recortado, sobrescribe el archivo con ceros del mismo
     * tamaño y lo deja vacío. No lo borra (regla de la casa). En la bitácora solo queda el tamaño.
     */
    private void importarSecreto() {
        File dir = getExternalFilesDir(null);
        File f = dir != null ? new File(dir, ARCHIVO_SECRETO) : null;
        if (f == null || !f.isFile()) {
            Bitacora.log("No hay " + ARCHIVO_SECRETO + " en la carpeta de la app; escríbelo desde la Mac por tubería adb.");
            return;
        }
        long largo = f.length();
        if (largo == 0) {
            Bitacora.log(ARCHIVO_SECRETO + " está vacío: no hay nada que importar.");
            return;
        }
        if (largo > ArchivoSecreto.MAXIMO_BYTES) {
            Bitacora.log(ARCHIVO_SECRETO + " mide " + largo + " bytes y un secreto no pasa de " + ArchivoSecreto.MAXIMO_BYTES + ": no lo toco.");
            return;
        }
        String secreto = ArchivoSecreto.leer(f);
        boolean valido = ArchivoSecreto.valido(secreto);
        boolean guardado = valido && Tokens.guardarSecretoYa(this, secreto);
        boolean limpio = ArchivoSecreto.sobrescribirConCeros(f, largo) & ArchivoSecreto.vaciar(f);
        if (secreto == null) {
            Bitacora.log("No pude leer " + ARCHIVO_SECRETO + ".");
        } else if (!valido) {
            Bitacora.log("El contenido de " + ARCHIVO_SECRETO + " no parece un secreto (corto, con espacios o caracteres raros): no lo guardé.");
        } else if (!guardado) {
            Bitacora.log("No pude guardar el secreto; repite la importación.");
        } else {
            Bitacora.log("secreto importado (" + secreto.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + " bytes)");
        }
        if (!limpio) Bitacora.log("No pude limpiar " + ARCHIVO_SECRETO + "; límpialo desde la Mac (README, «Secreto del aparato»).");
    }

    /** Importa el perfil de audio: «--es perfil_audio defecto» vuelve al A72; si no, lee perfil_audio.json (lo deja adb push). */
    private void importarPerfilAudio(Intent intent) {
        if (intent != null && "defecto".equals(intent.getStringExtra("perfil_audio"))) {
            Bitacora.log(Ajustes.borrarPerfilAudio(this) ? "Perfil de audio: vuelve al del A72 de fábrica." : "No pude volver al perfil de fábrica.");
            return;
        }
        File dir = getExternalFilesDir(null);
        File f = dir != null ? new File(dir, ARCHIVO_PERFIL_AUDIO) : null;
        if (f == null || !f.isFile() || f.length() == 0) {
            Bitacora.log("No hay " + ARCHIVO_PERFIL_AUDIO + " (o está vacío) en la carpeta de la app.");
            return;
        }
        long largo = f.length();
        String json = ArchivoSecreto.leer(f);
        try {
            if (json == null) throw new IllegalArgumentException("no pude leerlo (¿mide más de " + ArchivoSecreto.MAXIMO_BYTES + " bytes?)");
            boolean ok = Ajustes.guardarPerfilAudio(this, json);
            Bitacora.log(ok ? "Perfil de audio guardado: " + Ajustes.perfilAudio(this).resumen() : "No pude guardar el perfil de audio.");
        } catch (IllegalArgumentException e) {
            Bitacora.log("Perfil de audio RECHAZADO (sigue el anterior): " + e.getMessage());
        }
        if (!(ArchivoSecreto.sobrescribirConCeros(f, largo) & ArchivoSecreto.vaciar(f))) {
            Bitacora.log("No pude vaciar " + ARCHIVO_PERFIL_AUDIO + "; déjalo así, no contiene secretos.");
        }
    }

    @Override
    public void onDestroy() {
        try { if (alDesbloquear != null) unregisterReceiver(alDesbloquear); } catch (RuntimeException ignorado) { /* ya estaba sin registrar */ }
        activo = null;
        cancelarTemporizadores();
        if (sesion != null) { sesion.cerrar(); sesion = null; }
        detenerCaptura();
        detenerReproduccion();
        detenerWavContestar();
        cerrarGrabacion();
        soltarAltavoz();
        // Defensa dura: si el service muere sin pasar por terminar() (OOM-killer,
        // usuario tira la notificación de foreground), el mic podría quedar muteado a
        // nivel AudioManager y afectar a otras apps hasta reiniciar. Sin guarda rutaRaiz
        // por si el flag se perdió entre starts; el método es idempotente (checa isMicrophoneMute()).
        desmutearMicFisicoRaiz();
        pararTonoSostenido();
        if (tts != null) { tts.shutdown(); tts = null; }
        soltarCandados();
        quitarCallback();
        if (rutaRaiz) { try { RaizUtil.cerrarAmbosMixers(); } catch (Exception ignorado) {} }
        temporizadores.shutdownNow();
        accion.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // --- Arranque de cada modo ----------------------------------------------

    private void iniciar(String nuevoModo) {
        if (enCurso) {
            Bitacora.log("Ya hay una llamada o sesión en curso (" + modo + "); ignoro «" + nuevoModo + "». Cuelga primero.");
            return;
        }
        enCurso = true;
        modo = nuevoModo;
        terminada = false;
        reiniciarEstado();
        adquirirCandados();
        if (grabar && MODO_SOLO_MARCAR.equals(modo)) {
            grabar = false;
            Bitacora.log("Solo marcar no graba (no hay sesión de Aria ni captura).");
        } else if (grabar) {
            Bitacora.log("Grabación pedida: al abrir la sesión le aviso a Aria para que lo diga al presentarse; se graba desde que empieza la conversación.");
        }
        if (!bocina) {
            Bitacora.log("Bocina 0: esta orden no pide la bocina ni al marcar ni al contestar; la ruta de la llamada la deja Telecom (auricular, audífonos o Bluetooth).");
        }

        if (MODO_PERSONA.equals(modo)) {
            if (ayudanteVoip && waMarcadaPorMi) armarVigilanteWa();
            Bitacora.log(rutaAyudante ? "Aria con el ayudante: abriendo la sesión de voz; el audio entra y sale por la llamada que ya esté activa."
                    : "Aria sin llamada: abriendo la sesión de voz para probar antes de marcar.");
            if (!rutaAyudante) ponerAltavoz();
            prepararSesion();
            return;
        }

        if (!tienePermiso(Manifest.permission.CALL_PHONE)) {
            Bitacora.log("Falta CALL_PHONE. Dalo desde la pantalla o con ./permisos.sh.");
            terminar("sin permiso CALL_PHONE", true);
            return;
        }
        if (MODO_SOLO_MARCAR.equals(modo)) {
            marcarAhora();
            return;
        }
        // MODO_LLAMAR, ruta ESTRICTA (2.4): sin InCallService no se sabe cuándo contestan y el timbre iría a Gemini.
        // Se decide ANTES de pedir el token: así una orden sin el appop no gasta nada.
        appopIncall = incallConcedido();
        String ruta = Ruta.decidir(appopIncall, rutaClasica);
        if (Ruta.NO_MARCAR.equals(ruta)) {
            Bitacora.log("Sin InCallService no marco: concede MANAGE_ONGOING_CALLS (adb shell appops set " + getPackageName()
                    + " MANAGE_ONGOING_CALLS allow). Escape solo de laboratorio: --es ruta_clasica 1.");
            terminar("sin InCallService: no marqué", true);
            return;
        }
        if (Ruta.CLASICA.equals(ruta)) {
            Bitacora.log("RUTA CLÁSICA (APROXIMADA) POR --es ruta_clasica 1: SIN InCallService LA CONVERSACIÓN EMPIEZA 1 S DESPUÉS DE OFFHOOK, "
                    + "EL TIMBRE VA A GEMINI Y NO HAY TOPE DE TIMBRE. SOLO LABORATORIO.");
        } else if (rutaClasica) {
            Bitacora.log("Pediste ruta_clasica, pero el appop está concedido: uso la ruta estricta (InCallService).");
        }
        // Primero la sesión (espec §11.1), para que esté lista cuando contesten.
        Bitacora.log("Abro la sesión de Aria ANTES de marcar (modo " + modoPreambulo + "): marco cuando Gemini confirme el setup; si no abre, no marco.");
        actualizarNotificacion("Preparando", "Abriendo la sesión de Aria");
        marcarAlEstarLista = true;
        prepararSesion();
    }

    // ---- Llamadas entrantes ----

    /** ¿Atiende Aria esta entrante? (lo pregunta el InCallService apenas empieza a sonar). */
    static boolean quiereEntrante(Context ctx, String quien) {
        if (!Ajustes.entrantesActivo(ctx)) return false;
        LlamadaService s = activo;
        if (s != null && (s.enCurso || s.marcandoWa || s.campanaActiva)) {
            Bitacora.log("Entrante: Aria está ocupada con otra llamada; no la atiendo.");
            return false;
        }
        if (!Entrantes.permitido(quien, Ajustes.entrantesLista(ctx), Ajustes.entrantesCualquiera(ctx))) {
            Bitacora.log("Entrante" + (Entrantes.digitos(quien).length() < 7 ? " con número oculto" : " de " + quien) + ": no está permitida; sigue sonando para ti.");
            return false;
        }
        if (Ajustes.entrantesHoy(ctx) >= Ajustes.entrantesMaxDia(ctx)) {
            Bitacora.log("Entrante: ya contesté " + Ajustes.entrantesHoy(ctx) + " hoy (tope " + Ajustes.entrantesMaxDia(ctx) + "); sigue sonando para ti.");
            return false;
        }
        return true;
    }

    /** Arranca (o avisa a) el servicio para que atienda la entrante. */
    static void alEntrante(Context ctx, String quien) {
        Intent i = new Intent(ctx, LlamadaService.class).putExtra(EXTRA_CMD, "entrante").putExtra(EXTRA_NUMERO, quien);
        try {
            ctx.startForegroundService(i);
        } catch (RuntimeException e) {
            // Android 12+ puede negar el primer plano desde segundo plano: con la guardia encendida el servicio ya está corriendo.
            Bitacora.log("Entrante: no pude arrancar el servicio en segundo plano (" + e.getClass().getSimpleName()
                    + "). Abre la app una vez para dejar la guardia encendida.");
        }
    }

    /** La persona contestó antes que Aria: Aria se hace a un lado sin colgar. */
    static void alContestoOtro() {
        LlamadaService s = activo;
        if (s != null && s.enCurso && s.entrante && !s.entranteContestada) s.enAccion(() -> s.terminar("la entrante la contestaste tú", true));
    }

    // ---- WhatsApp entrante (sin root: notificación de llamada + ayudante en modo voip) ----

    /** ¿Atiende Aria esta llamada de WhatsApp? Mismas reglas que la de chip, y que «También WhatsApp» esté encendido. */
    static boolean quiereEntranteWa(Context ctx, String quien, String telefono) {
        if (!Ajustes.entrantesWhatsapp(ctx)) return false;
        return quiereEntrante(ctx, telefono == null || telefono.isEmpty() ? quien : telefono); // la lista permitida es de números
    }

    static void alEntranteWa(Context ctx, String quien, String telefono, String paquete) {
        Intent i = new Intent(ctx, LlamadaService.class).putExtra(EXTRA_CMD, "entrante_wa").putExtra(EXTRA_NUMERO, quien)
                .putExtra(EXTRA_TELEFONO, telefono == null ? "" : telefono).putExtra(EXTRA_WA_PAQUETE, paquete);
        try {
            ctx.startForegroundService(i);
        } catch (RuntimeException e) {
            Bitacora.log("WhatsApp entrante: no pude arrancar el servicio en segundo plano (" + e.getClass().getSimpleName()
                    + "). Abre la app una vez para dejar la guardia encendida.");
        }
    }

    /** La notificación de la llamada desapareció: si Aria aún no contestó, la persona (o quien llamaba) ya la resolvió. */
    static void alQuitarseEntranteWa() {
        LlamadaService s = activo;
        if (s != null && s.marcandoWa && !s.entranteWaContestada) s.cancelaMarcaWa = true;
    }

    private void atenderEntranteWa() {
        try {
            fotoWa(true);
            long hasta = tEntranteMs + (long) Ajustes.entrantesTimbres(this) * Entrantes.TIMBRE_MS;
            while (System.currentTimeMillis() < hasta && !cancelaMarcaWa) Thread.sleep(250);
            if (cancelaMarcaWa) {
                // ¿La contestaste tú (Telecom la ve viva) o colgó quien llamaba antes de que Aria contestara (ya no hay llamada)?
                Thread.sleep(1500);
                if (estadoTelecomWa() == null) enviarMensajeWa(waDestino, waNombre, MSG_ENTRANTE);
                finEntranteWa("la llamada ya no suena (la contestaste o colgaron)", false);
                return;
            }
            try { // diagnóstico: ¿pantalla encendida y bloqueo quitado cuando se toca?
                shellLocal("input keyevent KEYCODE_WAKEUP");
                Bitacora.log("WhatsApp entrante, al contestar: " + shellLocal("dumpsys power | grep -m1 mWakefulness=; dumpsys window | grep -m1 mCurrentFocus").trim().replace("\n", " | "));
            } catch (java.net.ConnectException e) { throw e; } catch (Exception ignorado) { /* solo diagnóstico */ }
            if (!NotificacionesWa.contestar(this)) { finEntranteWa("no pude tocar «Contestar» de WhatsApp; sigue sonando para ti", false); return; }
            entranteWaContestada = true;
            waMarcadaPorMi = true; // al terminar, Aria cuelga esta llamada
            Bitacora.log("WhatsApp entrante: toqué «Contestar». Espero que Telecom la vea ACTIVE.");
            String estado = null, anterior = "";
            // WhatsApp Business tarda en conectar cuando estaba dormido (se vieron 13 s en RINGING/CONNECTING): se le da hasta 45 s
            // mientras Telecom siga viendo la llamada, y si sigue «sonando» a los 10 s se vuelve a tocar «Contestar» una vez.
            long t0 = SystemClock.elapsedRealtime(), fin = t0 + 45_000, sinLlamada = t0;
            boolean retoque = false;
            while (SystemClock.elapsedRealtime() < fin && !cancelaMarcaWa) {
                estado = estadoTelecomWa();
                String visto = estado == null ? "(sin llamada)" : estado;
                if (!visto.equals(anterior)) { Bitacora.log("WhatsApp: estado de la llamada en Telecom → " + visto); anterior = visto; }
                if ("ACTIVE".equals(estado)) break;
                // Business a veces deja a Telecom en RINGING aunque ya contestó (se vio 18 s así): su notificación pasa a «Colgar».
                if (estado != null && NotificacionesWa.enCursoPuesta()) {
                    Bitacora.log("WhatsApp: su notificación pasó a «Colgar» (llamada en curso) aunque Telecom aún dice " + estado + "; la doy por conectada.");
                    estado = "ACTIVE";
                    break;
                }
                if (estado != null) sinLlamada = SystemClock.elapsedRealtime();
                else if (SystemClock.elapsedRealtime() - sinLlamada > 8000) break; // la llamada desapareció
                if (!retoque && "RINGING".equals(estado) && SystemClock.elapsedRealtime() - t0 > 10_000) {
                    retoque = true;
                    try { Bitacora.log("WhatsApp entrante: sigue sonando 10 s después (" + shellLocal("dumpsys window | grep -m1 mCurrentFocus").trim() + "); toco «Contestar» otra vez."); }
                    catch (Exception ignorado) { Bitacora.log("WhatsApp entrante: sigue sonando 10 s después; toco «Contestar» otra vez."); }
                    NotificacionesWa.contestar(this);
                }
                Thread.sleep(500);
            }
            if (!"ACTIVE".equals(estado) || cancelaMarcaWa) { finEntranteWa("la llamada no pasó a ACTIVE", true); return; }
            Bitacora.log("WhatsApp entrante: conectada; abro la sesión de Aria.");
            marcandoWa = false;
            enAccion(() -> iniciar(MODO_PERSONA));
        } catch (java.net.ConnectException e) {
            Bitacora.log("WhatsApp entrante: " + AdbLocal.AYUDA_TCPIP + ".");
            finEntranteWa("sin ADB local", entranteWaContestada);
        } catch (Exception e) {
            finEntranteWa("error (" + e + ")", entranteWaContestada);
        }
    }

    /**
     * Deja un mensaje escrito en el chat de WhatsApp (por el ADB local: abre el chat con el texto ya puesto y toca «Enviar»;
     * la pantalla debe estar encendida y desbloqueada). Solo si la persona lo activó; a lo más 1 por número cada 12 h y 20 al día.
     * Siempre dice que es una inteligencia artificial. @return true si lo envió.
     */
    private boolean enviarMensajeWa(String quien, String nombre, int tipo) {
        try {
            boolean activo = tipo == MSG_ENTRANTE ? Ajustes.mensajeWaEntrante(this) : tipo == MSG_CORTE ? Ajustes.mensajeWaCorte(this) : Ajustes.mensajeWaSaliente(this);
            if (!activo) return false;
            String pais = getSharedPreferences(Tokens.PREFS, MODE_PRIVATE).getString("ui_campana_pais", "57");
            if (direccionEntrante && tipo != MSG_SALIENTE && intentarRespuestaRapidaWa(nombre == null || nombre.trim().isEmpty() ? numero : nombre.trim(), tipo)) return true;
            if (bloqueoSeguroWa()) { // PIN/huella: no se toca la pantalla (no se puede quitar); el mensaje espera al desbloqueo
                Bitacora.log("Mensaje de WhatsApp: el celular tiene el bloqueo seguro puesto; no toco la pantalla.");
                alBloquearWa(quien, nombre, tipo);
                return false;
            }
            String d = MensajeWa.destino(quien, pais);
            if (d.isEmpty()) {
                if (nombre != null && !nombre.trim().isEmpty() && MensajeWa.numeroDeTitulo(nombre).isEmpty()) return enviarPorNombreWa(nombre.trim(), tipo);
                Bitacora.log("Mensaje de WhatsApp: no hay un número ni un nombre a quien escribirle; no mando nada.");
                return false;
            }
            if (!Ajustes.mensajeWaPermitido(this, d, System.currentTimeMillis(), direccionEntrante)) {
                Bitacora.log("Mensaje de WhatsApp: ya le escribí a ese número hace poco (o llegué al tope del día); no mando otro.");
                return false;
            }
            String msg = tipo == MSG_ENTRANTE ? MensajeWa.armar(Ajustes.mensajeWaTextoEntrante(this), nombre, MensajeWa.DEFECTO_ENTRANTE)
                    : tipo == MSG_CORTE ? MensajeWa.armar(Ajustes.mensajeWaTextoCorte(this), nombre, MensajeWa.DEFECTO_CORTE)
                    : MensajeWa.armar(Ajustes.mensajeWaTextoSaliente(this), nombre, MensajeWa.DEFECTO_SALIENTE);
            Bitacora.log("Mensaje de WhatsApp a " + d.substring(0, Math.min(4, d.length())) + "…: «" + (msg.length() > 70 ? msg.substring(0, 70) + "…" : msg) + "»");
            abrirWa(MensajeWa.url(d, msg));
            boolean salio = pulsarEnviarWa(msg);
            if (!salio && bloqueadaWa) { // la pantalla seguía bloqueada: se intenta quitar el bloqueo y abrir el chat una vez más
                Bitacora.log("Mensaje de WhatsApp: la pantalla está bloqueada; intento quitar el bloqueo y abro el chat otra vez.");
                abrirWa(MensajeWa.url(d, msg));
                salio = pulsarEnviarWa(msg);
            }
            if (!salio) {
                if (bloqueadaWa) { alBloquearWa(quien, nombre, tipo); return false; }
                try { Bitacora.log("Mensaje de WhatsApp: no pude enviarlo (sin botón «Enviar» o el texto siguió como borrador); en pantalla había: " + UiWhatsapp.resumen(UiWhatsapp.parsear(ultimoXmlWa))
                        + " · tocables abajo: " + UiWhatsapp.tocablesAbajo(ultimoXmlWa)); } catch (Exception ignorado) { /* solo diagnóstico */ }
                return false;
            }
            Ajustes.anotarMensajeWa(this, d, System.currentTimeMillis(), direccionEntrante);
            Bitacora.log("Mensaje de WhatsApp: enviado.");
            return true;
        } catch (java.net.ConnectException e) {
            Bitacora.log("Mensaje de WhatsApp: " + AdbLocal.AYUDA_TCPIP + ".");
        } catch (Exception e) {
            Bitacora.log("Mensaje de WhatsApp: no pude enviarlo (" + e + ").");
        }
        return false;
    }

    /** Como esperarWa pero sin rendirse si la llamada se canceló (el mensaje se escribe justo después de que colgaron). */
    private UiWhatsapp.Nodo esperarWaLibre(java.util.regex.Pattern p, long topeMs) throws Exception {
        long fin = SystemClock.elapsedRealtime() + topeMs;
        do {
            UiWhatsapp.Nodo n = UiWhatsapp.buscar(pantallaWa(), p, 0, Integer.MAX_VALUE);
            if (n != null) return n;
            Thread.sleep(700);
        } while (SystemClock.elapsedRealtime() < fin);
        return null;
    }

    private volatile String ultimoXmlWa = "";
    private volatile boolean bloqueadaWa; // la última espera de pantalla vio la pantalla de bloqueo (PIN) en vez de WhatsApp

    /**
     * Si WhatsApp dejó un aviso de ese contacto con respuesta rápida (la «llamada perdida» trae «Enviar mensaje»), se escribe por ahí:
     * sin abrir WhatsApp, así que sirve con el celular bloqueado. En «colgaron antes de contestar» el aviso tarda un par de segundos.
     */
    private boolean intentarRespuestaRapidaWa(String contacto, int tipo) throws InterruptedException {
        if (contacto == null || contacto.isEmpty()) return false;
        long desde = tEntranteMs;
        // El aviso de «llamada perdida» tarda ~2 s; tras una llamada contestada, WhatsApp publicó el suyo unos 9 s después (visto en el A07).
        long fin = SystemClock.elapsedRealtime() + (tipo == MSG_ENTRANTE ? 6000 : 15000);
        boolean hay = NotificacionesWa.hayRapida(paqueteWa(), contacto, desde);
        while (!hay && SystemClock.elapsedRealtime() < fin) { Thread.sleep(500); hay = NotificacionesWa.hayRapida(paqueteWa(), contacto, desde); }
        if (!hay) { Bitacora.log("Mensaje de WhatsApp: no hay un aviso de «" + contacto + "» con respuesta rápida; pruebo abriendo WhatsApp."); return false; }
        String clave = "n" + MensajeWa.normalizarNombre(contacto).replaceAll("[^a-z0-9]", "");
        if (!Ajustes.mensajeWaPermitido(this, clave, System.currentTimeMillis(), true)) {
            Bitacora.log("Mensaje de WhatsApp: ya le escribí a «" + contacto + "» hace poco (o llegué al tope del día); no mando otro.");
            return false;
        }
        String msg = tipo == MSG_ENTRANTE ? MensajeWa.armar(Ajustes.mensajeWaTextoEntrante(this), waNombre, MensajeWa.DEFECTO_ENTRANTE)
                : MensajeWa.armar(Ajustes.mensajeWaTextoCorte(this), waNombre, MensajeWa.DEFECTO_CORTE);
        if (!NotificacionesWa.responderRapido(this, paqueteWa(), contacto, msg, desde)) return false;
        Ajustes.anotarMensajeWa(this, clave, System.currentTimeMillis(), true);
        Bitacora.log("Mensaje de WhatsApp: enviado por la respuesta rápida del aviso (sin abrir WhatsApp; sirve con el celular bloqueado): «"
                + (msg.length() > 70 ? msg.substring(0, 70) + "…" : msg) + "»");
        return true;
    }

    private static final class MensajeEnEspera {
        final String quien, nombre, paquete; final int tipo; final boolean entrante; final long t = System.currentTimeMillis();
        MensajeEnEspera(String quien, String nombre, String paquete, int tipo, boolean entrante) {
            this.quien = quien; this.nombre = nombre; this.paquete = paquete; this.tipo = tipo; this.entrante = entrante;
        }
    }
    private volatile MensajeEnEspera enEsperaWa;      // mensaje que no se pudo escribir porque el celular estaba bloqueado
    private volatile boolean reintentandoEsperaWa;
    private android.content.BroadcastReceiver alDesbloquear;
    private static final long CADUCA_ESPERA_MS = 60L * 60 * 1000;

    /** El celular está bloqueado (PIN/huella: no se puede quitar): se avisa y, si la persona lo permite, el mensaje espera al desbloqueo. */
    private boolean bloqueoSeguroWa() {
        android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
        return km != null && km.isKeyguardLocked() && km.isDeviceSecure();
    }

    private volatile boolean vigilandoDesbloqueo;

    /** Respaldo del aviso de desbloqueo: cada 2 s mira si el celular ya está desbloqueado y con la pantalla encendida. */
    private void vigilarDesbloqueoWa() {
        if (vigilandoDesbloqueo) return;
        vigilandoDesbloqueo = true;
        new Thread(() -> {
            try {
                android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
                PowerManager pm = getSystemService(PowerManager.class);
                while (true) {
                    MensajeEnEspera m = enEsperaWa;
                    if (m == null || System.currentTimeMillis() - m.t > CADUCA_ESPERA_MS) break;
                    Thread.sleep(2000);
                    if (km != null && !km.isKeyguardLocked() && pm != null && pm.isInteractive()) alDesbloquearWa();
                }
            } catch (InterruptedException ignorado) { /* servicio apagándose */ }
            finally { vigilandoDesbloqueo = false; }
        }, "vigila-desbloqueo").start();
    }

    private void alBloquearWa(String quien, String nombre, int tipo) {
        Bitacora.log(avisoBloqueada());
        if (reintentandoEsperaWa || !Ajustes.mensajeWaEsperarDesbloqueo(this)) { Bitacora.log("Mensaje de WhatsApp: no lo mando."); return; }
        enEsperaWa = new MensajeEnEspera(quien, nombre, paqueteWa(), tipo, direccionEntrante);
        Bitacora.log("Mensaje de WhatsApp: lo dejo en espera; se enviará cuando desbloquees el celular (si es dentro de los próximos 60 min).");
        vigilarDesbloqueoWa();
    }

    /** El celular se desbloqueó (ACTION_USER_PRESENT): si hay un mensaje en espera y Aria está libre, se envía. */
    private void alDesbloquearWa() {
        final MensajeEnEspera m;
        synchronized (this) { // lo llaman el aviso de desbloqueo y el sondeo: solo uno debe tomarlo
            m = enEsperaWa;
            if (m == null) return;
            if (System.currentTimeMillis() - m.t > CADUCA_ESPERA_MS) { enEsperaWa = null; Bitacora.log("Mensaje de WhatsApp en espera: ya pasó más de una hora; lo descarto."); return; }
            if (enCurso || marcandoWa || campanaActiva) return; // sigue en espera: se intenta en el próximo desbloqueo
            enEsperaWa = null;
        }
        new Thread(() -> {
            try {
                Thread.sleep(3000); // que termine la animación de desbloqueo
                Bitacora.log("Mensaje de WhatsApp: desbloqueaste el celular; envío el mensaje que estaba en espera.");
                paqueteWaOrden = m.paquete;
                direccionEntrante = m.entrante;
                reintentandoEsperaWa = true;
                enviarMensajeWa(m.quien, m.nombre, m.tipo);
            } catch (Exception e) {
                Bitacora.log("Mensaje de WhatsApp en espera: no pude enviarlo (" + e + ").");
            } finally {
                reintentandoEsperaWa = false;
            }
        }, "mensaje-en-espera").start();
    }

    private String avisoBloqueada() { return AVISO_BLOQUEADA + " Estado: " + estadoBloqueoWa(); }

    private static final String AVISO_BLOQUEADA = "Mensaje de WhatsApp: el celular sigue BLOQUEADO (se ve la pantalla de bloqueo) aunque intenté quitarlo, no puedo abrir WhatsApp. "
            + "Si tu bloqueo pide PIN, huella o patrón, Aria no lo puede quitar: deja la pantalla desbloqueada, alarga el tiempo de apagado o usa Smart Lock.";

    /** Estado de pantalla y bloqueo para la Bitácora (solo banderas del sistema, sin datos de nadie). */
    private String estadoBloqueoWa() {
        try {
            String s = shellLocal("dumpsys power | grep -m1 mWakefulness=; dumpsys window | grep -iE 'mKeyguardShowing|isKeyguardShowing|mShowingLockscreen|mKeyguardOccluded|mDreamingLockscreen|keyguardGoingAway' | head -5");
            s = s.replace("\r", "").trim().replaceAll("\\s*\n\\s*", " | ").replaceAll("\\s+", " ");
            return s.length() > 400 ? s.substring(0, 400) : s;
        } catch (Exception e) { return "(no pude leerlo: " + e.getClass().getSimpleName() + ")"; }
    }

    /** Despierta la pantalla, quita el bloqueo de «deslizar» (con PIN/huella no puede) y abre la URL en WhatsApp. */
    private void abrirWa(String url) throws Exception {
        Bitacora.log("Mensaje de WhatsApp: estado de la pantalla antes de abrirlo: " + estadoBloqueoWa());
        shellLocal("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard");
        Thread.sleep(1200);
        shellLocal("am start -a android.intent.action.VIEW -d '" + url + "' -p " + paqueteWa());
    }

    /**
     * El botón de enviar del chat: por su etiqueta («Enviar»/«Send») o, si es solo una flecha sin etiqueta, por su identificador
     * interno `send`. Deja el último volcado en ultimoXmlWa para el diagnóstico.
     */
    private UiWhatsapp.Nodo esperarEnviarWa(long topeMs) throws Exception {
        long fin = SystemClock.elapsedRealtime() + topeMs;
        bloqueadaWa = false;
        do {
            ultimoXmlWa = shellLocal("uiautomator dump /sdcard/wa_ui.xml >/dev/null 2>&1; cat /sdcard/wa_ui.xml");
            if (UiWhatsapp.pantallaBloqueada(ultimoXmlWa, paqueteWa())) { bloqueadaWa = true; return null; }
            UiWhatsapp.Nodo n = UiWhatsapp.buscar(UiWhatsapp.parsear(ultimoXmlWa), UiWhatsapp.ENVIAR, 0, Integer.MAX_VALUE);
            if (n == null) n = UiWhatsapp.buscarPorId(ultimoXmlWa, "send");
            if (n != null) return n;
            Thread.sleep(700);
        } while (SystemClock.elapsedRealtime() < fin);
        return null;
    }

    /**
     * Pulsa «Enviar» y comprueba que el texto salió del cuadro de escritura. Con el selector de chats hay DOS pulsaciones (elegir el
     * chat y luego enviar dentro de él: WhatsApp abre el chat con el texto como borrador). Hasta 3 intentos.
     * @return true si el mensaje ya no está como borrador; false si no hay botón o el borrador sigue ahí (ultimoXmlWa guarda la pantalla).
     */
    private boolean pulsarEnviarWa(String msg) throws Exception {
        String inicio = msg.length() > 25 ? msg.substring(0, 25) : msg;
        for (int intento = 1; intento <= 3; intento++) {
            UiWhatsapp.Nodo enviar = esperarEnviarWa(intento == 1 ? 12000 : 5000);
            if (enviar == null) return false;
            tocarWa(enviar);
            boolean borrador = false;
            long fin = SystemClock.elapsedRealtime() + 6000;
            while (SystemClock.elapsedRealtime() < fin) {
                Thread.sleep(1200);
                ultimoXmlWa = shellLocal("uiautomator dump /sdcard/wa_ui.xml >/dev/null 2>&1; cat /sdcard/wa_ui.xml");
                if (UiWhatsapp.hayBorrador(ultimoXmlWa, inicio)) { borrador = true; break; }
            }
            if (!borrador) return true;
            Bitacora.log("Mensaje de WhatsApp: el texto sigue escrito en el chat sin enviar; toco «Enviar» otra vez (intento " + intento + " de 3).");
        }
        return false;
    }

    private UiWhatsapp.Nodo esperarNombreWa(String nombre, long topeMs) throws Exception {
        long fin = SystemClock.elapsedRealtime() + topeMs;
        bloqueadaWa = false;
        do {
            ultimoXmlWa = shellLocal("uiautomator dump /sdcard/wa_ui.xml >/dev/null 2>&1; cat /sdcard/wa_ui.xml");
            if (UiWhatsapp.pantallaBloqueada(ultimoXmlWa, paqueteWa())) { bloqueadaWa = true; return null; }
            UiWhatsapp.Nodo n = UiWhatsapp.buscarNombre(UiWhatsapp.parsear(ultimoXmlWa), nombre);
            if (n != null) return n;
            Thread.sleep(700);
        } while (SystemClock.elapsedRealtime() < fin);
        return null;
    }

    /**
     * Sin número: abre el selector de chats de WhatsApp con el mensaje ya escrito (wa.me sin número), busca la fila con ESE nombre
     * exacto (el mismo que WhatsApp mostró en la llamada), la toca y pulsa «Enviar». Si no la encuentra no manda nada.
     */
    private boolean enviarPorNombreWa(String nombre, int tipo) throws Exception {
        String clave = "n" + MensajeWa.normalizarNombre(nombre).replaceAll("[^a-z0-9]", "");
        if (!Ajustes.mensajeWaPermitido(this, clave, System.currentTimeMillis(), direccionEntrante)) {
            Bitacora.log("Mensaje de WhatsApp: ya le escribí a «" + nombre + "» hace poco (o llegué al tope del día); no mando otro.");
            return false;
        }
        String msg = tipo == MSG_ENTRANTE ? MensajeWa.armar(Ajustes.mensajeWaTextoEntrante(this), nombre, MensajeWa.DEFECTO_ENTRANTE)
                : tipo == MSG_CORTE ? MensajeWa.armar(Ajustes.mensajeWaTextoCorte(this), nombre, MensajeWa.DEFECTO_CORTE)
                : MensajeWa.armar(Ajustes.mensajeWaTextoSaliente(this), nombre, MensajeWa.DEFECTO_SALIENTE);
        Bitacora.log("Mensaje de WhatsApp a «" + nombre + "» (sin número, por nombre): «" + (msg.length() > 70 ? msg.substring(0, 70) + "…" : msg) + "»");
        abrirWa(MensajeWa.urlSinNumero(msg));
        UiWhatsapp.Nodo fila = esperarNombreWa(nombre, 10000);
        if (fila == null && bloqueadaWa) { // la pantalla seguía bloqueada: se intenta quitar el bloqueo y abrir una vez más
            Bitacora.log("Mensaje de WhatsApp: la pantalla está bloqueada; intento quitar el bloqueo y abro WhatsApp otra vez.");
            abrirWa(MensajeWa.urlSinNumero(msg));
            fila = esperarNombreWa(nombre, 10000);
        }
        if (fila == null && bloqueadaWa) { alBloquearWa("", nombre, tipo); salirDelSelectorWa(); return false; }
        if (fila == null) { // no está a la vista: se busca con la lupa
            UiWhatsapp.Nodo lupa = esperarWaLibre(UiWhatsapp.BUSCAR, 3000);
            String t = MensajeWa.paraTeclear(nombre);
            if (lupa != null && !t.isEmpty()) {
                tocarWa(lupa);
                Thread.sleep(700);
                shellLocal("input text '" + t + "'");
                Thread.sleep(1200);
                fila = esperarNombreWa(nombre, 6000);
                if (fila == null && bloqueadaWa) { alBloquearWa("", nombre, tipo); salirDelSelectorWa(); return false; }
            }
        }
        if (fila == null) {
            try { Bitacora.log("Mensaje de WhatsApp: no encontré un chat llamado «" + nombre + "»; no mando nada. En pantalla había: " + UiWhatsapp.resumen(pantallaWa())); } catch (Exception ignorado) { /* solo diagnóstico */ }
            salirDelSelectorWa();
            return false;
        }
        tocarWa(fila);
        if (!pulsarEnviarWa(msg)) {
            if (bloqueadaWa) { alBloquearWa("", nombre, tipo); salirDelSelectorWa(); return false; }
            try { Bitacora.log("Mensaje de WhatsApp: elegí el chat de «" + nombre + "» pero no pude enviarlo (sin botón «Enviar» o el texto siguió como borrador); en pantalla había: "
                    + UiWhatsapp.resumen(UiWhatsapp.parsear(ultimoXmlWa)) + " · tocables abajo: " + UiWhatsapp.tocablesAbajo(ultimoXmlWa)); } catch (Exception ignorado) { /* solo diagnóstico */ }
            salirDelSelectorWa();
            return false;
        }
        Ajustes.anotarMensajeWa(this, clave, System.currentTimeMillis(), direccionEntrante);
        Bitacora.log("Mensaje de WhatsApp: enviado (por nombre).");
        return true;
    }

    private void salirDelSelectorWa() {
        try { shellLocal("input keyevent KEYCODE_BACK; input keyevent KEYCODE_BACK"); } catch (Exception ignorado) { /* nada más que hacer */ }
    }

    /** Termina el intento. Solo cuelga si Aria ya había contestado; si no, deja la llamada sonando para la persona. */
    private void finEntranteWa(String motivo, boolean colgar) {
        Bitacora.log("WhatsApp entrante: no la atiendo (" + motivo + ").");
        if (colgar) { try { colgarWhatsapp(); } catch (Exception ignorado) {} }
        waMarcadaPorMi = false;
        entranteWaContestada = false;
        marcandoWa = false;
        if (!enCurso && !campanaActiva) {
            if (guardia) actualizarNotificacion("Entrantes", "Esperando llamadas entrantes");
            else enAccion(() -> { paso("quitar el primer plano", () -> stopForeground(STOP_FOREGROUND_REMOVE)); enPrimerPlano = false; stopSelf(); });
        }
    }

    /** La sesión de Aria ya está lista: se contesta cuando se cumplan los timbres pedidos. */
    private void contestarEntrante() {
        long espera = tEntranteMs + (long) Ajustes.entrantesTimbres(this) * Entrantes.TIMBRE_MS - System.currentTimeMillis();
        if (espera > 0) {
            Bitacora.log("Entrante: Aria lista; contesto en " + Math.round(espera / 1000.0) + " s.");
            cancelar(marcadoWatchdog);
            marcadoWatchdog = temporizadores.schedule(() -> enAccion(this::contestarYa), espera, TimeUnit.MILLISECONDS);
        } else {
            contestarYa();
        }
    }

    private void contestarYa() {
        if (terminada || !enCurso || !entrante) return;
        if (!ServicioEnLlamada.contestarEntrante()) {
            Bitacora.log("Entrante: ya no suena o el sistema no me deja contestar. La dejo y cierro Aria.");
            terminar("no pude contestar la entrante", true);
            return;
        }
        entranteContestada = true;
        registrarCallback();
        estadoLlamada = "dialing";
        tMarcadoMs = System.currentTimeMillis();
        armarVigilante();
        actualizarNotificacion("Contestando", numero.isEmpty() ? "entrante" : numero);
        Bitacora.log("Entrante: contesté. Espero STATE_ACTIVE para empezar la conversación.");
        cancelar(marcadoWatchdog);
        marcadoWatchdog = temporizadores.schedule(() -> enAccion(() -> {
            if (!terminada && !enConversacion) {
                Bitacora.log("La entrante no pasó a ACTIVE en 20 s. Cierro.");
                terminar("la entrante no se activó");
            }
        }), 20, TimeUnit.SECONDS);
    }

    private void reiniciarEstado() {
        marcarAlEstarLista = false;
        sesionFueLista = false;
        tokenDelWorker = false;
        reintentoTokenUsado = false;
        modeloToken = "";
        enConversacion = false;
        conversacionAprox = false;
        tMarcadoMs = tConversacionMs = tPrimerAudioMs = tPrimeraVozMs = 0;
        ultimaVozMs = ultimaActividadMs = ultimoTonoMs = 0;
        interlocutorHablando = false;
        enTonoAhora = false;
        saludoPedido = false;
        empujones = 0;
        colgarPendiente = false;
        personaHablando = false;
        personaHablaHastaMs = 0;
        tOffhookMs = 0;
        topeTimbre.reiniciar();
        venceTokenMs = 0;
        trozosVozTirados = 0;
        wavContestarDisparado = false;
        preenfasisEstado = 0;
        hpfXPrev = 0f;
        hpfYPrev = 0f;
        marcas = new MarcasLatencia(umbralVoz);
        grabacionMencionada = false;
        recordatorioGrabacion = false;
        turnoConVoz = false;
        synchronized (turnoPersona) {
            turnoPersona.setLength(0);
        }
    }

    // La marcación en sí: en MODO_LLAMAR, después del setupComplete; en MODO_SOLO_MARCAR, de inmediato.
    private void marcarAhora() {
        vioOffhook = false;
        appopIncall = incallConcedido();
        if (MODO_LLAMAR.equals(modo) && Ruta.NO_MARCAR.equals(Ruta.decidir(appopIncall, rutaClasica))) {
            Bitacora.log("El appop MANAGE_ONGOING_CALLS dejó de estar concedido: no marco (ruta estricta).");
            terminar("sin InCallService: no marqué", true);
            return;
        }
        registrarCallback();
        Bitacora.log(appopIncall
                ? "Appop MANAGE_ONGOING_CALLS concedido: si el InCallService liga, la conversación empieza en STATE_ACTIVE real (al contestar)."
                : "Sin appop MANAGE_ONGOING_CALLS: ruta clásica (OFFHOOK + altavoz al marcar); la activa es aprox.");
        if (MODO_LLAMAR.equals(modo)) {
            Bitacora.log(appopIncall
                    ? "Tope de timbre: " + maxTimbreS + " s desde DIALING; si no contestan antes, cuelgo y cierro Gemini (no le hablo al buzón)."
                    : "Sin tope de timbre: en la ruta clásica OFFHOOK no distingue el timbre de una llamada contestada (solo queda el de 90 s).");
        }
        estadoLlamada = "dialing";
        tMarcadoMs = System.currentTimeMillis();
        armarMarcadoWatchdog();
        if (MODO_LLAMAR.equals(modo)) armarVigilante();
        actualizarNotificacion("Marcando", numero);
        Bitacora.log("Marcando a " + numero + " · modo " + modo
                + (MODO_LLAMAR.equals(modo) ? " · preámbulo " + modoPreambulo + " · ruta " + (appopIncall ? "estricta" : "CLÁSICA (APROX)") : "")
                + " · fuente " + nombreFuente(fuenteMic) + " · uso " + nombreUso(usoAudio) + " · techo " + maxMin + " min"
                + " · bocina " + (bocina ? "sí" : "no (ruta de Telecom)"));
        marcar();
    }

    private void marcar() {
        Uri tel = Uri.fromParts("tel", numero, null);
        Bundle extras = new Bundle();
        // 2.6: con bocina 0 no se pide ruta. 2.7 raíz: tampoco se pide, porque Telecom aplica el extra
        // en el HAL al momento de ACTIVE y rompe el path MM2→Incall_Music (la voz al modem va por tinyplay).
        if (bocina && !rutaRaiz && !rutaAyudante) extras.putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true);
        try {
            PhoneAccountHandle cuenta = telecom.getDefaultOutgoingPhoneAccount("tel");
            if (cuenta != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, cuenta);
        } catch (SecurityException e) {
            Bitacora.log("No se pudo leer la cuenta de voz por defecto: " + e.getMessage());
        }
        try {
            telecom.placeCall(tel, extras);
            Bitacora.log(bocina ? "placeCall enviado (altavoz solicitado al marcar)." : "placeCall enviado (bocina 0: sin pedir ruta; la deja Telecom).");
        } catch (SecurityException e) {
            Bitacora.log("placeCall rechazado (" + e.getMessage() + "). Probando ACTION_CALL…");
            try {
                Intent llamada = new Intent(Intent.ACTION_CALL, tel);
                if (bocina && !rutaRaiz && !rutaAyudante) llamada.putExtra(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true);
                llamada.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(llamada);
                Bitacora.log("ACTION_CALL enviado.");
            } catch (Exception e2) {
                Bitacora.log("No se pudo marcar: " + e2.getMessage());
                terminar("sin marcar");
            }
        }
    }

    /** OFFHOOK: la línea quedó en curso (en salientes llega al EMPEZAR a marcar, no al contestar). */
    private void marcarActiva() {
        if ("active".equals(estadoLlamada) || "ended".equals(estadoLlamada)) return;
        if (MODO_SOLO_MARCAR.equals(modo)) {
            estadoLlamada = "active";
            actualizarNotificacion("En llamada", numero);
            Bitacora.log("Línea activa (OFFHOOK). Modo Solo marcar: no se capta ni se reproduce; el audio lo pone quien esté junto al cel.");
            if (rutaRaiz || rutaAyudante) {
                Bitacora.log(rutaAyudante ? "Ruta SIN ROOT: skip ponerAltavoz (el audio se extrae/inyecta digitalmente, no por la bocina)."
                        : "Ruta RAÍZ: skip ponerAltavoz (setCommunicationDevice resetea el path del HAL y rompe el mixer Incall_Music).");
            } else {
                ponerAltavoz();
            }
            dispararWavContestar("OFFHOOK (solo_marcar)");
            return;
        }
        // MODO_LLAMAR. OFFHOOK llega durante el timbre (en salientes, al empezar a marcar). La sesión ya está
        // abierta desde antes de marcar; aquí solo se decide cuándo empieza la conversación: con el
        // InCallService, en STATE_ACTIVE real; sin él, aproximada en 1 s y con el tono de llamada filtrado.
        if (appopIncall) {
            Bitacora.log("OFFHOOK (marcando). Appop concedido: 1.5 s para que el sistema ligue el InCallService.");
            temporizadores.schedule(() -> enAccion(this::decidirTrasOffhook), 1500, TimeUnit.MILLISECONDS);
        } else {
            Bitacora.log("OFFHOOK (marcando). RUTA CLÁSICA (APROX): la conversación empieza en 1 s (con el tono filtrado).");
            temporizadores.schedule(() -> enAccion(this::aperturaClasicaAprox), 1000, TimeUnit.MILLISECONDS);
        }
    }

    // Tras el margen: si el InCallService quedó ligado, esperamos su STATE_ACTIVE. Si no: con la ruta estricta se
    // espera hasta 5 s desde OFFHOOK (en el A72 nunca se midió cuánto tarda en ligarse) y luego se cuelga; con el
    // escape de laboratorio, ruta clásica.
    static final long ESPERA_LIGADO_MS = 5000;

    private void decidirTrasOffhook() {
        if (terminada || "active".equals(estadoLlamada) || enConversacion) return;
        if (ServicioEnLlamada.enLlamada()) {
            Bitacora.log("InCallService ligado: la conversación empieza en STATE_ACTIVE real (al contestar).");
            armarTopeTimbre("OFFHOOK", tOffhookMs != 0 ? tOffhookMs : System.currentTimeMillis()); // si DIALING no lo armó ya
        } else if (rutaClasica) {
            Bitacora.log("EL InCallService NO SE LIGÓ PESE AL APPOP: RUTA CLÁSICA (APROXIMADA) POR --es ruta_clasica 1 (activa aprox, sin tope de timbre).");
            aperturaClasicaAprox();
        } else {
            long desde = tOffhookMs != 0 ? tOffhookMs : System.currentTimeMillis();
            long falta = ESPERA_LIGADO_MS - (System.currentTimeMillis() - desde);
            if (falta > 0) {
                Bitacora.log("El InCallService todavía no se liga; espero hasta 5 s desde OFFHOOK (ruta estricta).");
                temporizadores.schedule(() -> enAccion(this::ultimaOportunidadLigado), falta, TimeUnit.MILLISECONDS);
            } else {
                ultimaOportunidadLigado();
            }
        }
    }

    private void ultimaOportunidadLigado() {
        if (terminada || "active".equals(estadoLlamada) || enConversacion) return;
        if (ServicioEnLlamada.enLlamada()) {
            Bitacora.log("InCallService ligado (tarde): la conversación empieza en STATE_ACTIVE real (al contestar).");
            armarTopeTimbre("OFFHOOK", tOffhookMs != 0 ? tOffhookMs : System.currentTimeMillis());
            return;
        }
        Bitacora.log("El InCallService no se ligó en 5 s pese al appop: cuelgo y cierro Gemini (ruta estricta: sin él no sé cuándo contestan).");
        terminar("InCallService sin ligar (ruta estricta)");
    }

    // Ruta clásica (sin InCallService): la línea se da por activa de forma aproximada. Solo con el escape de laboratorio.
    private void aperturaClasicaAprox() {
        if (terminada || "active".equals(estadoLlamada) || enConversacion) return;
        if (!rutaClasica) { // candado: la ruta estricta nunca llega aquí
            Bitacora.log("Ruta clásica sin --es ruta_clasica 1: no empiezo la conversación; cuelgo (ruta estricta).");
            terminar("ruta clásica no autorizada");
            return;
        }
        estadoLlamada = "active";
        actualizarNotificacion("En llamada", numero);
        Bitacora.log("Línea activa (OFFHOOK). Aprox (sin InCallService); empieza la conversación con el tono filtrado.");
        if (rutaRaiz || rutaAyudante) {
            Bitacora.log(rutaAyudante ? "Ruta SIN ROOT: skip ponerAltavoz (el audio se extrae/inyecta digitalmente, no por la bocina)."
                    : "Ruta RAÍZ: skip ponerAltavoz (setCommunicationDevice resetea el path del HAL y rompe el mixer Incall_Music).");
        } else {
            ponerAltavoz();
        }
        dispararWavContestar("activa aproximada (ruta clásica)");
        empezarConversacion(true, "activa aproximada (puede seguir sonando)");
    }

    private boolean incallConcedido() {
        try {
            AppOpsManager aom = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
            return aom.unsafeCheckOpNoThrow(OP_MANAGE_ONGOING_CALLS, Process.myUid(), getPackageName())
                    == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            Bitacora.log("No se pudo consultar el appop MANAGE_ONGOING_CALLS: " + e.getMessage());
            return false;
        }
    }

    // Candado del modo prueba: wsbase/tokenurl deben apuntar a una IP privada de LAN, nunca a internet.
    private boolean sonLanPrivadas() {
        return hostPrivado(wsBase) && (tokenUrl.isEmpty() || hostPrivado(tokenUrl));
    }

    private static boolean hostPrivado(String url) {
        if (url == null || url.isEmpty()) return false;
        try {
            String h = java.net.URI.create(url).getHost();
            if (h == null) return false;
            if (h.equals("localhost") || h.startsWith("127.")) return true;
            if (h.startsWith("10.") || h.startsWith("192.168.")) return true;
            if (h.startsWith("172.")) {
                int seg = Integer.parseInt(h.split("\\.")[1]);
                return seg >= 16 && seg <= 31;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    // Corta si la llamada nunca llega a OFFHOOK tras marcar (p. ej. no se pudo establecer).
    private void armarMarcadoWatchdog() {
        cancelar(marcadoWatchdog);
        marcadoWatchdog = temporizadores.schedule(() -> enAccion(() -> {
            if (!terminada && !vioOffhook) {
                Bitacora.log("No llegó OFFHOOK en 20 s: la llamada no se estableció. Cierro sin colgar.");
                terminar("no se estableció la llamada (sin OFFHOOK)", true);
            }
        }), 20, TimeUnit.SECONDS);
    }

    // Colgar tras la despedida: la herramienta se contesta al toque, pero se cuelga cuando la cola de
    // voz se vació y ya no llega más audio (≈1.2 s), con tope de 12 s. Así no se corta la despedida.
    private void programarColgarTrasDespedida(long topeMs) {
        if (colgarPendiente) return;
        colgarPendiente = true;
        ultimoAudioMs = System.currentTimeMillis();
        final long tope = System.currentTimeMillis() + topeMs;
        cancelar(drenajeColgar);
        drenajeColgar = temporizadores.scheduleWithFixedDelay(() -> {
            long ahora = System.currentTimeMillis();
            boolean drenado = colaVoz.isEmpty() && !personaHablando && (ahora - ultimoAudioMs) > 1200;
            if (drenado || ahora >= tope) {
                cancelar(drenajeColgar);
                drenajeColgar = null;
                Bitacora.log(drenado ? "La despedida terminó de sonar; cuelgo." : "Tope de despedida alcanzado; cuelgo.");
                enAccion(() -> terminar("Aria colgó"));
            }
        }, 300, 300, TimeUnit.MILLISECONDS);
    }

    // En llamada, la política de captura de Android solo exceptúa la fuente VOICE_RECOGNITION cuando el
    // servicio de accesibilidad de ESTA app está habilitado y enlazado; con VOICE_COMMUNICATION la
    // captura llega en ceros. Fuera de ese caso se respeta el selector (para medir las tres fuentes).
    private int fuenteParaLlamada() {
        if (accesibilidadActiva()) {
            if (fuenteMic != MediaRecorder.AudioSource.VOICE_RECOGNITION) {
                Bitacora.log("Accesibilidad activa: la llamada se capta con fuente reconocimiento (VOICE_RECOGNITION).");
            }
            return MediaRecorder.AudioSource.VOICE_RECOGNITION;
        }
        return fuenteMic;
    }

    private boolean accesibilidadActiva() {
        try {
            AccessibilityManager am2 = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
            if (am2 == null || !am2.isEnabled()) return false;
            for (AccessibilityServiceInfo si : am2.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
                String id = si != null ? si.getId() : null;
                if (id != null && id.contains(getPackageName()) && id.contains("ServicioAccesibilidad")) return true;
            }
        } catch (Exception e) {
            Bitacora.log("No se pudo comprobar la accesibilidad: " + e.getMessage());
        }
        return false;
    }

    // Puentes estáticos que llama el InCallService (ServicioEnLlamada); el trabajo corre en el hilo de acción.
    // Con el appop, el sistema liga el InCallService para CUALQUIER llamada del cel: los puentes solo
    // actúan si la app tiene una llamada o sesión en curso (si no, una llamada a mano de David se colgaría).
    static void alActivaReal() {
        LlamadaService s = activo;
        if (s != null && s.enCurso) s.enAccion(s::activaReal);
    }

    // DIALING del InCallService: marcando o timbrando (en Telecom el timbre de la red es parte de DIALING).
    static void alMarcandoReal() {
        final LlamadaService s = activo;
        if (s == null || !s.enCurso) return;
        final long ahora = System.currentTimeMillis();
        s.enAccion(() -> s.armarTopeTimbre("DIALING", ahora));
    }

    static void alColgadaReal(String motivo) {
        LlamadaService s = activo;
        if (s != null && s.enCurso) s.enAccion(() -> s.terminar(motivo));
    }

    // Fusible l (solo con el InCallService): arma UNA vez por llamada el tope de timbre desde `desdeMs`.
    private void armarTopeTimbre(String desde, long desdeMs) {
        if (!MODO_LLAMAR.equals(modo) || terminada || !enCurso) return;
        final int seg = maxTimbreS;
        long restaMs = topeTimbre.armar(seg * 1000L, desdeMs, System.currentTimeMillis(), () -> enAccion(() -> vencioTimbre(seg)));
        if (restaMs >= 0) {
            Bitacora.log("Tope de timbre armado desde " + desde + ": " + seg + " s (faltan " + Math.round(restaMs / 1000.0) + " s).");
        }
    }

    private void vencioTimbre(int seg) {
        if (terminada || !enCurso || topeTimbre.contestada()) return;
        Bitacora.log("Timbre de " + seg + " s sin STATE_ACTIVE: no contestaron. Cuelgo antes del buzón y cierro Gemini"
                + (enConversacion ? " (iba la conversación aproximada)." : "; el micrófono no llegó a abrirse."));
        terminar("timbre de " + seg + " s sin contestar");
    }

    // STATE_ACTIVE real (tras contestar): aquí empieza la conversación. Idempotente.
    private void activaReal() {
        if (!MODO_LLAMAR.equals(modo) || terminada || !enCurso) return;
        topeTimbre.contestaron(); // fusible l: ya contestaron (o el buzón; ver README)
        String trasMarcar = tMarcadoMs != 0
                ? String.format(Locale.US, " a los %.1f s de marcar", (System.currentTimeMillis() - tMarcadoMs) / 1000.0) : "";
        if (enConversacion) {
            if (conversacionAprox) {
                // Primero llegó la aproximada (OFFHOOK) y ahora la de verdad: el reloj del saludo vuelve a empezar.
                conversacionAprox = false;
                tConversacionMs = System.currentTimeMillis();
                Bitacora.log("Línea ACTIVA (STATE_ACTIVE real del InCallService" + trasMarcar + ") después de la aproximada: ahora sí contestaron.");
            }
            return;
        }
        estadoLlamada = "active";
        actualizarNotificacion("En llamada", numero);
        Bitacora.log("Línea ACTIVA (STATE_ACTIVE real del InCallService" + trasMarcar + "). Empieza la conversación.");
        if (rutaRaiz || rutaAyudante) {
            Bitacora.log(rutaAyudante ? "Ruta SIN ROOT: skip ponerAltavoz (el audio se extrae/inyecta digitalmente, no por la bocina)."
                    : "Ruta RAÍZ: skip ponerAltavoz (setCommunicationDevice resetea el path del HAL y rompe el mixer Incall_Music).");
        } else {
            ponerAltavoz();
        }
        dispararWavContestar("STATE_ACTIVE real");
        empezarConversacion(false, "contestaron");
    }

    // --- WAV al contestar (2.7, --es wav_contestar) --------------------------

    /**
     * 2.7: si la orden pidió `--es wav_contestar <ruta>` y `--es raiz 1` está activo, dispara UNA sola vez por orden
     * un hilo que lee el WAV (PCM 16-bit mono 16 kHz) y lo manda a la ruta Incall_Music vía SumideroRaiz. El hilo
     * se guarda en `hiloWavContestar` para que terminar()/onDestroy() lo interrumpan y suelten el sumidero.
     */
    private void dispararWavContestar(String desde) {
        if (wavContestarDisparado || terminada) return;
        final String ruta = wavContestar;
        if (ruta == null || ruta.isEmpty()) return;
        if (!rutaRaiz) {
            wavContestarDisparado = true;
            Bitacora.log("wav_contestar: pedido pero --es raiz no está activo; no se dispara el WAV (la ruta I-3 es necesaria).");
            return;
        }
        // L3 (bugs laterales 2.8): si vamos a arrancar también la conversación bidireccional en el
        // mismo flow (modo llamar), DOS SumideroRaiz competirían por hw:0,1 y el segundo tinyplay
        // fallaría con "cannot open device 1". Mientras el WAV no se multiplexe por el mismo
        // SumideroRaiz que la conversación, saltamos el WAV con log claro.
        if (MODO_LLAMAR.equals(modo)) {
            wavContestarDisparado = true;
            Bitacora.log("wav_contestar: pedido con --es llamar en ruta raíz; NO lo disparo (dos tinyplay chocarían por hw:0,1). Usa --es solo_marcar si quieres el WAV.");
            return;
        }
        wavContestarDisparado = true;
        final int uso = usoAudio;
        hiloWavContestar = new Thread(() -> ejecutarWavContestar(ruta, uso, desde), "wav-contestar");
        hiloWavContestar.setDaemon(true);
        hiloWavContestar.start();
    }

    private void ejecutarWavContestar(String ruta, int uso, String desde) {
        File f = new File(ruta);
        if (!f.isFile()) {
            Bitacora.log("wav_contestar: no existe el archivo «" + ruta + "».");
            return;
        }
        byte[] pcm;
        try {
            pcm = leerWavMono16k(f);
        } catch (IOException e) {
            Bitacora.log("wav_contestar: no pude leer «" + ruta + "» (" + e.getMessage() + ").");
            return;
        } catch (IllegalArgumentException e) {
            Bitacora.log("wav_contestar: formato no admitido en «" + ruta + "» (" + e.getMessage() + "). Se espera PCM 16-bit mono a 16 kHz.");
            return;
        }
        if (pcm.length == 0) {
            Bitacora.log("wav_contestar: «" + ruta + "» no tiene datos PCM.");
            return;
        }
        SumideroAudio track = construirReproductor(uso, RATE_MIC);
        if (track == null || track.getState() != SumideroAudio.ESTADO_LISTO) {
            Bitacora.log("wav_contestar: no se pudo abrir el reproductor para el WAV (ruta raíz).");
            if (track != null) track.release();
            return;
        }
        sumideroWavContestar = track;
        Bitacora.log("wav_contestar: disparo (" + desde + ") → " + ruta + " · " + pcm.length + " B PCM a 16 kHz mono.");
        int escrito = 0;
        try {
            track.play();
            while (escrito < pcm.length && !Thread.currentThread().isInterrupted()) {
                int n = track.write(pcm, escrito, pcm.length - escrito);
                if (n <= 0) {
                    Bitacora.log("wav_contestar: la escritura devolvió " + n + "; corto en " + escrito + "/" + pcm.length + " B.");
                    break;
                }
                escrito += n;
            }
            if (Thread.currentThread().isInterrupted()) {
                Bitacora.log("wav_contestar: interrumpido tras " + escrito + "/" + pcm.length + " B.");
            } else {
                // write() mete chunks al cola en memoria; el pacer drena al pipe a 32 B/ms (16 kHz mono 16-bit).
                // Hay que esperar que la cola + el pipe del tinyplay se vacíen ANTES de stop(), si no el stop
                // cierra el pipe y tinyplay va a Draining antes de que el A55 oiga todo el WAV.
                long msEspera = (long)(pcm.length / 32) + 800;
                Bitacora.log("wav_contestar: WAV cargado al pacer (" + escrito + "/" + pcm.length + " B); dreno " + msEspera + " ms…");
                Thread.sleep(msEspera);
                Bitacora.log("wav_contestar: drenaje terminado.");
            }
        } catch (Exception e) {
            Bitacora.log("wav_contestar: error durante la reproducción (" + e.getMessage() + ").");
        } finally {
            try { track.stop(); } catch (Exception ignorado) {}
            try { track.release(); } catch (Exception ignorado) {}
            sumideroWavContestar = null;
        }
    }

    /** Interrumpe el hilo del WAV y suelta el sumidero. Idempotente; vale llamarla aunque nunca se haya disparado. */
    private void detenerWavContestar() {
        Thread h = hiloWavContestar;
        hiloWavContestar = null;
        SumideroAudio t = sumideroWavContestar;
        sumideroWavContestar = null;
        if (h != null) {
            h.interrupt();
            try { h.join(500); } catch (InterruptedException ignorado) { Thread.currentThread().interrupt(); }
        }
        if (t != null) {
            try { t.stop(); } catch (Exception ignorado) {}
            try { t.release(); } catch (Exception ignorado) {}
        }
    }

    /** Lee un WAV RIFF/PCM mono 16-bit a 16 kHz y devuelve los bytes de datos PCM (little-endian). Rechaza otros formatos. */
    private static byte[] leerWavMono16k(File f) throws IOException {
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r")) {
            long largoArchivo = raf.length();
            if (largoArchivo < 44) throw new IOException("archivo muy chico (" + largoArchivo + " B)");
            byte[] cab = new byte[12];
            raf.readFully(cab);
            if (cab[0] != 'R' || cab[1] != 'I' || cab[2] != 'F' || cab[3] != 'F'
                    || cab[8] != 'W' || cab[9] != 'A' || cab[10] != 'V' || cab[11] != 'E') {
                throw new IllegalArgumentException("no es RIFF/WAVE");
            }
            int formato = -1, canales = -1, rate = -1, bits = -1;
            long posData = -1;
            long tamData = -1;
            while (raf.getFilePointer() + 8 <= largoArchivo) {
                byte[] id = new byte[4];
                raf.readFully(id);
                long tam = leerLE32(raf) & 0xFFFFFFFFL;
                if (id[0] == 'f' && id[1] == 'm' && id[2] == 't' && id[3] == ' ') {
                    if (tam < 16) throw new IllegalArgumentException("fmt corto (" + tam + ")");
                    formato = leerLE16(raf);
                    canales = leerLE16(raf);
                    rate = leerLE32(raf);
                    leerLE32(raf); // byteRate
                    leerLE16(raf); // blockAlign
                    bits = leerLE16(raf);
                    long saltar = tam - 16;
                    if (saltar > 0) raf.skipBytes((int) Math.min(saltar, Integer.MAX_VALUE));
                } else if (id[0] == 'd' && id[1] == 'a' && id[2] == 't' && id[3] == 'a') {
                    posData = raf.getFilePointer();
                    tamData = tam;
                    break;
                } else {
                    raf.skipBytes((int) Math.min(tam, Integer.MAX_VALUE));
                    if ((tam & 1L) == 1L && raf.getFilePointer() < largoArchivo) raf.skipBytes(1);
                }
            }
            if (formato != 1) throw new IllegalArgumentException("no es PCM lineal (formato=" + formato + ")");
            if (canales != 1) throw new IllegalArgumentException("no es mono (" + canales + " canales)");
            if (bits != 16) throw new IllegalArgumentException("no es 16-bit (" + bits + ")");
            if (rate != 16000) throw new IllegalArgumentException("no es 16 kHz (rate=" + rate + ")");
            if (posData < 0 || tamData < 0) throw new IllegalArgumentException("sin bloque data");
            long disponible = largoArchivo - posData;
            int leer = (int) Math.min(tamData, disponible);
            if (leer <= 0) return new byte[0];
            byte[] pcm = new byte[leer];
            raf.seek(posData);
            raf.readFully(pcm);
            return pcm;
        }
    }

    private static int leerLE16(java.io.RandomAccessFile r) throws IOException {
        int b0 = r.readUnsignedByte();
        int b1 = r.readUnsignedByte();
        return b0 | (b1 << 8);
    }

    private static int leerLE32(java.io.RandomAccessFile r) throws IOException {
        int b0 = r.readUnsignedByte();
        int b1 = r.readUnsignedByte();
        int b2 = r.readUnsignedByte();
        int b3 = r.readUnsignedByte();
        return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }

    // --- Sesión de Gemini ----------------------------------------------------

    /** Token + apertura en su propio hilo (el Worker puede tardar o pedir esperar); lo demás sigue en `accion`. */
    private void prepararSesion() {
        final int generacion = ++generacionSesion;
        new Thread(() -> {
            final String t = obtenerToken();
            enAccion(() -> {
                if (terminada || generacion != generacionSesion) return;
                if (t == null || t.isEmpty()) {
                    Bitacora.log("Sin token no se abre la sesión de Aria. Pásalo con --es token … o configura el Worker.");
                    terminar(MODO_LLAMAR.equals(modo) ? "sin token: no marqué" : "sin token", true);
                    return;
                }
                abrirSesionCon(t);
            });
        }, "prepara-sesion").start();
    }

    private void abrirSesionCon(String t) {
        ultimoDelServidor = System.currentTimeMillis();
        ultimoMicrofono = System.currentTimeMillis();
        final SesionGemini[] ref = new SesionGemini[1];
        ref[0] = new SesionGemini(t, apiGemini, (modoPrueba ? wsBase : ""), modeloToken, new OyenteSesion(ref));
        sesion = ref[0];
        sesion.abrir();
        armarAperturaWatchdog();
    }

    // Si no llega setupComplete en 10 s, se trata como cierre antes del setup (espec §9).
    private void armarAperturaWatchdog() {
        cancelar(aperturaWatchdog);
        aperturaWatchdog = temporizadores.schedule(() -> enAccion(() -> {
            if (!terminada && !sesionFueLista && sesion != null) falloSesion(false, "Gemini no confirmó el setup en 10 s");
        }), 10, TimeUnit.SECONDS);
    }

    /**
     * Token para la sesión: el de adb (sirve una vez y se olvida) o el del Worker con la tabla de §2.1.
     * Corre en el hilo «prepara-sesion». Null = no hay token.
     */
    private String obtenerToken() {
        tokenDelWorker = false;
        modeloToken = "";
        String deAdb = token;
        if (!deAdb.isEmpty()) {
            token = ""; // uses: 1 → no se reutiliza en otra llamada
            return deAdb;
        }
        String url = (modoPrueba && !tokenUrl.isEmpty()) ? tokenUrl : workerUrl;
        if (url.isEmpty()) return null;
        if (!modoPrueba && !url.startsWith("https://")) {
            Bitacora.log("El Worker debe ser https:// (solo el modo prueba usa http a la LAN); no pido token.");
            return null;
        }
        String secreto = (modoPrueba && !secretoPrueba.isEmpty()) ? secretoPrueba : Tokens.secreto(this);
        if (secreto.isEmpty()) {
            Bitacora.log("No hay secreto del dispositivo guardado; no se puede pedir token al Worker.");
            return null;
        }
        if (modoPrueba) Bitacora.log("MODO PRUEBA: pido token al Worker local en " + Tokens.urlDeToken(url) + ".");
        Tokens.Resultado r = Tokens.pedirAlWorker(url, secreto, "es", maxMin, modoPreambulo, tareaLlamada, direccionEntrante);
        if (!tareaLlamada.isEmpty()) Bitacora.log("Tarea de esta llamada: " + tareaLlamada.length() + " caracteres.");
        if (!r.ok()) return null;
        tokenDelWorker = true;
        modeloToken = r.modelo;
        venceTokenMs = r.venceMs;
        if (r.maxMin > 0 && r.maxMin < maxMin) {
            Bitacora.log("El token salió para " + r.maxMin + " min y el techo era " + maxMin + ": la llamada se corta a los " + r.maxMin + " min.");
            maxMin = r.maxMin;
        }
        return r.token;
    }

    /** setupComplete: en MODO_LLAMAR ahora sí se marca; en MODO_PERSONA empieza la conversación. */
    private void sesionLista() {
        sesionFueLista = true;
        cancelar(aperturaWatchdog);
        aperturaWatchdog = null;
        ultimoDelServidor = System.currentTimeMillis();
        avisarGrabacionAAria(); // 2.5: antes de marcar o de empezar la conversación
        // El reproductor NO se abre aquí: en MODO_LLAMAR todavía no hay llamada (se abre al empezar la conversación,
        // como en las versiones medidas en el A72).
        if (MODO_PERSONA.equals(modo)) {
            Bitacora.log("Aria conectada. Escuchando.");
            armarVigilante();
            empezarConversacion(false, "Aria sin llamada");
            return;
        }
        if (marcarAlEstarLista) {
            marcarAlEstarLista = false;
            if (entrante) {
                contestarEntrante();
                return;
            }
            Bitacora.log("Aria conectada (setupComplete). Ahora sí marco.");
            marcarAhora();
        }
    }

    /**
     * 2.5: con `grabar`, Aria recibe el aviso como contexto (clientContent sin turnComplete) para decirlo al
     * presentarse. Si no se puede grabar o el aviso no sale, esta llamada no se graba: nunca hay grabación sin aviso.
     */
    private void avisarGrabacionAAria() {
        if (!grabar) return;
        String motivo = Grabacion.revisar(getExternalFilesDir(null));
        SesionGemini s = sesion;
        if (motivo == null && (s == null || !s.enviarContexto(Grabacion.TEXTO_AVISO))) motivo = "no pude mandarle el aviso a Aria";
        if (motivo != null) {
            grabar = false;
            Bitacora.log("Grabación: " + motivo + "; esta llamada sigue SIN grabar.");
            return;
        }
        Bitacora.log("Grabación: le avisé a Aria (contexto, sin pedirle que hable) que esta llamada se graba; lo dirá al presentarse.");
    }

    /** 2.5: abre la grabación de ESTA llamada (solo si la orden la pidió y ya se le avisó a Aria). */
    private void abrirGrabacion(String motivo) {
        if (!grabar || grabacion != null) return;
        try {
            Grabacion g = Grabacion.abrir(getExternalFilesDir(null), encabezadoGrabacion(motivo), System.currentTimeMillis());
            grabacion = g;
            Bitacora.log("Grabación abierta en " + g.carpeta.getPath() + " (micrófono, voz de Aria y transcripción).");
        } catch (IOException | RuntimeException e) {
            grabar = false;
            Bitacora.log("Grabación: no pude abrirla (" + e.getMessage() + "); la llamada sigue SIN grabar y le pido a Aria que no lo mencione.");
            SesionGemini s = sesion;
            if (s != null) s.enviarContexto(Grabacion.TEXTO_SIN_GRABAR);
        }
    }

    /** Encabezado de la transcripción: qué orden y qué app grabaron. El número marcado NO va. */
    private String encabezadoGrabacion(String motivo) {
        String ruta = MODO_PERSONA.equals(modo) ? "sin llamada"
                : conversacionAprox ? "ruta clásica (aproximada)" : "ruta estricta (InCallService)";
        return "Orden " + modo + " · modo de Aria " + modoPreambulo + " · techo " + maxMin + " min · " + ruta
                + " · empieza: " + motivo + " · app " + versionApp() + ". El número marcado no se anota.\n"
                + "Aviso que recibió Aria al abrir la sesión: «" + Grabacion.TEXTO_AVISO + "»";
    }

    private String versionApp() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), PackageManager.PackageInfoFlags.of(0));
            return pi.versionName + "-" + pi.getLongVersionCode();
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return "?";
        }
    }

    /** 2.5, respaldo del aviso: Aria terminó un turno sin decir que se graba; se le pide UNA vez. */
    private void recordarAvisoDeGrabacion() {
        SesionGemini s = sesion;
        if (terminada || colgarPendiente || s == null || !s.estaLista() || grabacion == null || grabacionMencionada) return;
        Bitacora.log("Grabación: Aria terminó su turno sin decir que se graba; le pido que lo diga ahora (una sola vez).");
        s.enviarSistema(Grabacion.SISTEMA_RECORDATORIO);
        anotarSistema(Grabacion.SISTEMA_RECORDATORIO);
    }

    /** 2.5: los avisos «Sistema:» que la app le manda a Aria también van a la transcripción. */
    private void anotarSistema(String texto) {
        Grabacion g = grabacion;
        if (g != null) g.sistema(texto);
    }

    /** 2.5: cierra la grabación sin esperar al disco (el escritor termina lo pendiente y lo anota). */
    private void cerrarGrabacion() {
        Grabacion g = grabacion;
        grabacion = null;
        if (g != null) g.cerrar();
    }

    /** Cierre o error de la sesión que la app no pidió. Antes del setup: otro token UNA vez (§9) o no se marca. */
    private void falloSesion(boolean error, String motivo) {
        if (terminada) return;
        Bitacora.log(error ? "Gemini: error — " + motivo : "Gemini: sesión cerrada — " + motivo);
        if (!sesionFueLista) {
            cancelar(aperturaWatchdog);
            aperturaWatchdog = null;
            SesionGemini s = sesion;
            sesion = null;
            if (s != null) s.cerrar();
            if (tokenDelWorker && !reintentoTokenUsado) {
                reintentoTokenUsado = true;
                Bitacora.log("Gemini cerró antes del setupComplete: pido otro token al Worker (una sola vez, espec §9).");
                prepararSesion();
                return;
            }
            if (MODO_LLAMAR.equals(modo)) {
                Bitacora.log("No marqué: la sesión de Aria no abrió.");
                terminar("sin sesión: no marqué", true);
            } else {
                terminar(error ? "error de Gemini" : "sesión de Gemini cerrada");
            }
            return;
        }
        if (!error && motivo != null && motivo.contains("(1011)")) {
            Bitacora.log("Google cerró con 1011 (token vencido): es el fin de la llamada; cuelgo sin reconectar.");
            terminar("token de Gemini vencido (1011)");
            return;
        }
        terminar(error ? "error de Gemini" : "sesión de Gemini cerrada"); // espec §9: fatal, cuelga sin reintentar
    }

    /** Desde aquí el micrófono va a Gemini (sin el tono de llamada) y corren el techo y los avisos. */
    private void empezarConversacion(boolean aprox, String motivo) {
        if (terminada || enConversacion) return;
        SesionGemini s = sesion;
        if (s == null || !s.estaLista()) {
            Bitacora.log("La sesión de Aria no está lista al empezar la conversación; termino.");
            terminar("sin sesión al contestar");
            return;
        }
        long ahora = System.currentTimeMillis();
        enConversacion = true;
        conversacionAprox = aprox;
        tConversacionMs = ahora;
        ultimoDelServidor = ahora;
        ultimoMicrofono = ahora;
        abrirGrabacion(motivo); // 2.5: antes de la bocina y del micrófono, para que las pistas empiecen juntas
        if (rutaRaiz && muteMicFix == 1) silenciarMicFisicoRaiz(); // v7.1: FIX A opt-in; default 0 preserva v6-exacto (uplink OK, eco acústico presente)
        iniciarReproduccion();
        iniciarCaptura();
        armarTechoLlamada();
        Bitacora.log("Conversación: " + motivo + ". Aria espera a que hablen (saludo de respaldo a los "
                + (aprox ? 20 : 12) + " s si nadie habla).");
        if (saludarAlContestar) {
            final String texto = (fraseSaludo != null && !fraseSaludo.isEmpty())
                    ? (fraseSaludo.toLowerCase(Locale.ROOT).startsWith("sistema:") ? fraseSaludo : "Sistema: " + fraseSaludo)
                    : SISTEMA_SALUDO;
            String estrategia;
            if (demoraSaludoS == -1) estrategia = "500 ms de margen (compat --es demora_saludo_s -1)";
            else if (demoraSaludoS > 0) estrategia = "delay fijo " + demoraSaludoS + " s (--es demora_saludo_s " + demoraSaludoS + ")";
            else if (aprox) estrategia = "al terminar el ringback o al oír al interlocutor; tope " + (SALUDO_TOPE_MS / 1000) + " s";
            else estrategia = "500 ms de margen (STATE_ACTIVE real: ya contestaron)";
            Bitacora.log("Flag «saludar»: pediré a Aria que salude · " + estrategia
                    + (texto == SISTEMA_SALUDO ? "." : " · con frase a medida."));
            programarSaludoInmediato(texto, aprox);
        }
    }

    // Umbrales de la detección de fin de ringback para el saludo inmediato (Ajuste V5).
    // 6 s cubre un ciclo completo del tono mx (1 s sí + 4 s no) + margen; mismo umbral que quizaSaludoRespaldo.
    private static final long SALUDO_UMBRAL_FIN_TONO_MS = 6000;
    // Si NUNCA llega el tono (carrier mudo, Bluetooth, etc.) se saluda a los 8 s: no tiene sentido esperar más.
    private static final long SALUDO_UMBRAL_SIN_TONO_MS = 8000;
    private static final long SALUDO_TOPE_MS = 90_000;
    private static final long SALUDO_POLL_MS = 500;

    /**
     * Programa el saludo inmediato cuando --es saludar 1. En ruta estricta (`!aprox`, STATE_ACTIVE real) usa el
     * margen clásico de 500 ms: ya contestaron. En ruta clásica (`aprox`), según `demoraSaludoS`:
     *   -1 → compat 500 ms (como v4);  0 → detección de fin de ringback (default, ver revisarFinDeTonoParaSaludar);
     *   N>0 → delay fijo de N s.
     */
    private void programarSaludoInmediato(final String texto, final boolean aprox) {
        if (terminada || saludoPedido) return;
        if (demoraSaludoS == -1 || !aprox) {
            final String motivo = (demoraSaludoS == -1) ? "compat 500 ms" : "500 ms (STATE_ACTIVE real)";
            temporizadores.schedule(() -> enAccion(() -> enviarSaludoInmediato(texto, motivo)),
                    500, TimeUnit.MILLISECONDS);
            return;
        }
        if (demoraSaludoS > 0) {
            final int seg = demoraSaludoS;
            temporizadores.schedule(() -> enAccion(() -> enviarSaludoInmediato(texto, "delay fijo " + seg + " s")),
                    seg * 1000L, TimeUnit.MILLISECONDS);
            return;
        }
        // Default inteligente: aprox + demora_saludo_s=0.
        revisarFinDeTonoParaSaludar(texto, System.currentTimeMillis());
    }

    /**
     * Reagenda cada 500 ms hasta que se cumpla alguna condición para saludar:
     *   - activaReal() cambió conversacionAprox a false (llegó STATE_ACTIVE real tardío) → saludo ya;
     *   - tPrimeraVozMs != 0 (Gemini oyó al interlocutor) → saludo ya;
     *   - el filtro de tono vio ringback y lleva >=6 s sin oírlo (fin del tono real) → saludo ya;
     *   - nunca se detectó ringback en 8 s (sin ringback, Bluetooth, etc.) → saludo ya;
     *   - tope de seguridad 90 s → saludo ya (en la práctica el fusible «nadie contesto en 90 s» ya cerró la llamada).
     */
    private void revisarFinDeTonoParaSaludar(final String texto, final long t0) {
        if (terminada || saludoPedido || !enConversacion) return;
        SesionGemini s = sesion;
        if (s == null || !s.estaLista()) {
            temporizadores.schedule(() -> enAccion(() -> revisarFinDeTonoParaSaludar(texto, t0)),
                    SALUDO_POLL_MS, TimeUnit.MILLISECONDS);
            return;
        }
        long ahora = System.currentTimeMillis();
        long transcurridoMs = ahora - t0;
        boolean activaRealLlego = !conversacionAprox;
        boolean hablo = tPrimeraVozMs != 0;
        boolean finTono = ultimoTonoMs != 0 && !enTonoAhora && ahora - ultimoTonoMs >= SALUDO_UMBRAL_FIN_TONO_MS;
        boolean sinTonoNunca = ultimoTonoMs == 0 && transcurridoMs >= SALUDO_UMBRAL_SIN_TONO_MS;
        boolean topeAlcanzado = transcurridoMs >= SALUDO_TOPE_MS;
        if (activaRealLlego || hablo || finTono || sinTonoNunca || topeAlcanzado) {
            String motivo = activaRealLlego ? "STATE_ACTIVE real tras la aprox"
                    : hablo ? "oí al interlocutor"
                    : finTono ? "fin del tono de llamada (" + ((ahora - ultimoTonoMs) / 1000) + " s sin ringback)"
                    : sinTonoNunca ? "sin tono en " + (SALUDO_UMBRAL_SIN_TONO_MS / 1000) + " s (¿carrier sin ringback?)"
                    : "tope de seguridad " + (SALUDO_TOPE_MS / 1000) + " s";
            enviarSaludoInmediato(texto, motivo + " a los " + String.format(Locale.US, "%.1f", transcurridoMs / 1000.0) + " s");
            return;
        }
        temporizadores.schedule(() -> enAccion(() -> revisarFinDeTonoParaSaludar(texto, t0)),
                SALUDO_POLL_MS, TimeUnit.MILLISECONDS);
    }

    private void enviarSaludoInmediato(String texto, String motivo) {
        SesionGemini s = sesion;
        if (terminada || saludoPedido || s == null || !s.estaLista()) return;
        saludoPedido = true;
        Bitacora.log("Saludo inmediato (" + motivo + "): pido a Aria que salude ya.");
        s.enviarSistema(texto);
        anotarSistema(texto);
    }

    /** Oyente de UNA sesión: lo que llegue de una sesión vieja o ya cerrada se ignora. */
    private final class OyenteSesion implements SesionGemini.Oyente {
        private final SesionGemini[] ref;

        OyenteSesion(SesionGemini[] ref) {
            this.ref = ref;
        }

        private boolean vigente() {
            return ref[0] != null && ref[0] == sesion;
        }

        @Override
        public void onLista() {
            if (!vigente()) return;
            ultimoDelServidor = System.currentTimeMillis();
            enAccion(() -> {
                if (vigente() && !terminada) sesionLista();
            });
        }

        @Override
        public void onVozPersona(byte[] pcm24k) {
            if (!vigente()) return;
            long ahora = System.currentTimeMillis();
            ultimoDelServidor = ahora;
            if (tPrimerAudioMs == 0) tPrimerAudioMs = ahora;
            marcas.primerTrozo(pcm24k); // antes de encolarlo: la bocina lo reconoce al escribirlo
            encolarVoz(pcm24k);
        }

        @Override
        public void onPersonaHabla(boolean on, String motivo) {
            if (!vigente()) return;
            long ahora = System.currentTimeMillis();
            ultimoDelServidor = ahora;
            personaHablando = on;
            if (on) {
                turnoConVoz = true;
                for (String linea : marcas.alPrimerAudio(ahora)) Bitacora.log(linea);
            } else {
                personaHablaHastaMs = ahora + 500; // cola del medio dúplex
                ultimaActividadMs = ahora;
                if ("interrumpida".equals(motivo)) vaciarReproduccion();
                Grabacion g = grabacion;
                if (g != null) g.finTurno("interrumpida".equals(motivo));
                synchronized (turnoPersona) {
                    turnoPersona.setLength(0);
                }
                boolean conVoz = turnoConVoz;
                turnoConVoz = false;
                // 2.5: terminó un turno con voz sin decir que se graba (el contexto no bastó): se le pide UNA vez.
                if ("fin".equals(motivo) && conVoz && g != null && !grabacionMencionada && !recordatorioGrabacion) {
                    recordatorioGrabacion = true;
                    enAccion(() -> {
                        if (vigente()) recordarAvisoDeGrabacion();
                    });
                }
            }
        }

        @Override
        public void onTexto(String quien, String texto) {
            if (!vigente()) return;
            ultimoDelServidor = System.currentTimeMillis();
            Bitacora.log(("persona".equals(quien) ? "Aria" : "Interlocutor") + ": " + texto);
            Grabacion g = grabacion;
            if (g != null) g.texto(quien, texto);
            if ("persona".equals(quien) && grabar && !grabacionMencionada) {
                synchronized (turnoPersona) {
                    turnoPersona.append(texto); // el turno entero: «grab» puede venir partido en dos fragmentos
                    if (Grabacion.mencionaGrabacion(turnoPersona)) grabacionMencionada = true;
                }
            }
        }

        @Override
        public void onActividadInterlocutor(String tipo) {
            if (!vigente()) return;
            long ahora = System.currentTimeMillis();
            ultimoDelServidor = ahora;
            ultimaVozMs = ahora;
            ultimaActividadMs = ahora;
            if ("inicio".equals(tipo)) interlocutorHablando = true;
            else if ("fin".equals(tipo)) {
                interlocutorHablando = false;
                marcas.alFinDeVozGemini(ahora);
            }
            if (tPrimeraVozMs == 0 && enConversacion) {
                tPrimeraVozMs = ahora;
                Bitacora.log("Primera voz del interlocutor a " + ((ahora - tConversacionMs) / 1000) + " s de empezar la conversación.");
            }
        }

        @Override
        public void onColgar(long topeMs) {
            if (!vigente()) return;
            Bitacora.log("Cuelgo cuando la despedida termine de sonar (tope " + (topeMs / 1000) + " s).");
            programarColgarTrasDespedida(topeMs);
        }

        @Override
        public void onAviso(String aviso) {
            if (vigente()) Bitacora.log(aviso);
        }

        @Override
        public void onError(String motivo) {
            if (!vigente()) return;
            enAccion(() -> {
                if (vigente()) falloSesion(true, motivo);
            });
        }

        @Override
        public void onCerrada(String motivo) {
            if (!vigente()) return;
            enAccion(() -> {
                if (vigente()) falloSesion(false, motivo);
            });
        }
    }

    /** Encola en el hilo de acción; si el servicio ya se está destruyendo, se ignora. */
    private void enAccion(Runnable r) {
        try {
            accion.execute(r);
        } catch (java.util.concurrent.RejectedExecutionException ignorado) {
            // el servicio terminó: no queda nada que hacer
        }
    }

    // --- Fusibles ------------------------------------------------------------

    // Cada segundo: fusibles de inactividad, «nadie contestó», saludo de respaldo y aviso de silencio.
    private void armarVigilante() {
        cancelar(vigilante);
        vigilante = temporizadores.scheduleWithFixedDelay(() -> enAccion(this::vigilar), 1, 1, TimeUnit.SECONDS);
    }

    private void vigilar() {
        if (terminada) return;
        long t = System.currentTimeMillis();
        SesionGemini sw = sesion;
        if (sw != null) sw.revisarHueco(); // anota un hueco del servidor cuya ventana de 300 ms ya cerró
        long trabada = sw != null ? sw.msEscribiendo() : 0;
        if (trabada > RED_ATORADA_MS) { // fusible m: la red no deja salir nada desde hace 5 s
            Bitacora.log("Red atorada: " + (trabada / 1000) + " s sin poder escribirle a Gemini; cierro la sesión y cuelgo.");
            terminar("red atorada");
            return;
        }
        if (!enConversacion) {
            if ("dialing".equals(estadoLlamada) && tMarcadoMs != 0 && t - tMarcadoMs > 90_000) {
                Bitacora.log("Nadie contestó en 90 s; cuelgo.");
                terminar("nadie contestó en 90 s");
            }
            return;
        }
        if (sesion == null) return;
        // El servidor calla mientras nadie habla: este fusible cuenta desde que hubo voz de alguien.
        boolean hablaron = tPrimerAudioMs != 0 || tPrimeraVozMs != 0;
        if (hablaron && t - ultimoDelServidor > 30_000) {
            Bitacora.log("Vigilante: 30 s sin respuesta del servidor; cerrando.");
            terminar("vigilante: servidor callado");
            return;
        }
        if (capturando && t - ultimoMicrofono > 10_000) {
            Bitacora.log("Vigilante: 10 s sin micrófono; cerrando.");
            terminar("vigilante: micrófono callado");
            return;
        }
        if (conversacionAprox && tPrimeraVozMs == 0 && tPrimerAudioMs == 0 && ultimoTonoMs != 0
                && t - ultimoTonoMs < 6000 && tMarcadoMs != 0 && t - tMarcadoMs > 90_000) {
            Bitacora.log("Sigue sonando a los 90 s: nadie contestó; cuelgo.");
            terminar("sigue sonando a los 90 s (nadie contestó)");
            return;
        }
        quizaSaludoRespaldo(t);
        quizaAvisoSilencio(t);
    }

    /** Espec §11.3: solo si Aria no ha hablado, sin tono reciente, sin voz en curso ni respuesta por llegar. */
    private void quizaSaludoRespaldo(long t) {
        SesionGemini s = sesion;
        if (saludoPedido || tPrimerAudioMs != 0 || s == null || !s.estaLista()) return;
        if (colgarPendiente || personaHablando) return;
        long espera = conversacionAprox ? 20_000 : 12_000;
        if (t - tConversacionMs < espera) return;
        if (enTonoAhora || (ultimoTonoMs != 0 && t - ultimoTonoMs < 6000)) return; // sigue sonando (1 s sí, 4 s no)
        if (interlocutorHablando || (ultimaVozMs != 0 && t - ultimaVozMs < 4000)) return; // habla, o Gemini está por contestar
        saludoPedido = true;
        Bitacora.log("Saludo de respaldo: " + ((t - tConversacionMs) / 1000) + " s sin que Aria hable; le pido que salude.");
        s.enviarSistema(SISTEMA_SALUDO);
        anotarSistema(SISTEMA_SALUDO);
        cancelar(saludoReintento);
        saludoReintento = temporizadores.schedule(() -> enAccion(() -> {
            SesionGemini s2 = sesion;
            if (!terminada && tPrimerAudioMs == 0 && s2 != null && s2.estaLista()) {
                Bitacora.log("Saludo de respaldo: sin audio a los 8 s; lo pido otra vez por realtimeInput.");
                s2.enviarSistemaRealtime(SISTEMA_SALUDO);
                anotarSistema(SISTEMA_SALUDO);
            }
        }), 8, TimeUnit.SECONDS);
    }

    /** Después del primer audio de Aria: 12 s sin actividad de nadie → pregunta si la escuchan (máx. 2). */
    private void quizaAvisoSilencio(long t) {
        SesionGemini s = sesion;
        if (empujones >= 2 || tPrimerAudioMs == 0 || s == null || !s.estaLista()) return;
        if (colgarPendiente || personaHablando || !colaVoz.isEmpty()) return;
        if (ultimaActividadMs == 0 || t - ultimaActividadMs <= 12_000) return;
        empujones++;
        ultimaActividadMs = t;
        Bitacora.log("Silencio: 12 s sin oír a nadie; Aria pregunta si la escuchan (" + empujones + "/2).");
        s.enviarSistema(SISTEMA_SILENCIO);
        anotarSistema(SISTEMA_SILENCIO);
    }

    // Techo (fusible b) desde que empieza la conversación, con aviso de tiempo antes (como el puente).
    private void armarTechoLlamada() {
        cancelar(techoLlamada);
        cancelar(avisoTiempo);
        long techoMs = maxMin * 60_000L;
        // Fusible n (2.4): Google corta 86 ms después del expireTime del token (sesión 6). Si el token vence antes del
        // techo, el techo se adelanta 5 s antes del vencimiento para que el aviso y la despedida alcancen.
        long vence = venceTokenMs;
        if (vence > 0) {
            long margen = vence - System.currentTimeMillis() - 5_000L;
            if (margen < techoMs) {
                techoMs = Math.max(15_000L, margen);
                Bitacora.log("El token vence antes del techo: corto a los " + (techoMs / 1000) + " s para que Aria alcance a despedirse.");
            }
        }
        final long maxMs = techoMs;
        final String cual = maxMs == maxMin * 60_000L ? maxMin + " min" : (maxMs / 1000) + " s (vida del token)";
        final long avisoMs = Math.max(maxMs - 25_000L, (long) (maxMs * 0.75));
        final long segs = Math.round((maxMs - avisoMs) / 1000.0);
        avisoTiempo = temporizadores.schedule(() -> enAccion(() -> avisarTiempo(segs, 0)), avisoMs, TimeUnit.MILLISECONDS);
        techoLlamada = temporizadores.schedule(() -> {
            Bitacora.log("Techo de " + cual + " alcanzado; Aria se despide y la app cuelga.");
            terminar("techo de " + cual);
        }, maxMs, TimeUnit.MILLISECONDS);
    }

    /** turnComplete:true corta lo que Aria esté diciendo: el aviso espera a que se calle (≤ 8 s). */
    private void avisarTiempo(final long segs, final int intentos) {
        SesionGemini s = sesion;
        if (terminada || colgarPendiente || s == null) return;
        if ((personaHablando || !colaVoz.isEmpty()) && intentos < 32) {
            avisoTiempo = temporizadores.schedule(() -> enAccion(() -> avisarTiempo(segs, intentos + 1)), 250, TimeUnit.MILLISECONDS);
            return;
        }
        Bitacora.log("Aviso de tiempo: faltan ~" + segs + " s; le pido a Aria que se despida.");
        s.enviarSistema(sistemaAviso(segs));
        anotarSistema(sistemaAviso(segs));
    }

    private void cancelarTemporizadores() {
        cancelar(vigilante);
        cancelar(techoLlamada);
        cancelar(marcadoWatchdog);
        cancelar(drenajeColgar);
        cancelar(aperturaWatchdog);
        cancelar(avisoTiempo);
        cancelar(saludoReintento);
        topeTimbre.reiniciar();
        vigilante = null;
        techoLlamada = null;
        marcadoWatchdog = null;
        drenajeColgar = null;
        aperturaWatchdog = null;
        avisoTiempo = null;
        saludoReintento = null;
        colgarPendiente = false;
    }

    private static void cancelar(ScheduledFuture<?> f) {
        if (f != null) f.cancel(false);
    }

    // --- Fin ordenado --------------------------------------------------------

    private void terminar(String motivo) {
        terminar(motivo, false);
    }

    private synchronized void terminar(String motivo, boolean noColgar) {
        if (terminada) return;
        terminada = true;
        if (campanaActiva && resultadoIntento.isEmpty()) {
            resultadoIntento = enConversacion ? "contestada"
                    : (motivo.contains("nadie contest") || motivo.contains("sin contestar") || motivo.contains("sigue sonando")) ? "no_contesto"
                    : campanaParar ? "cancelado" : "fallo";
        }
        generacionSesion++; // una preparación de sesión en curso ya no abre nada
        marcarAlEstarLista = false;
        estadoLlamada = "ended";
        cancelarTemporizadores();
        // Primero cortar el gasto de Gemini (fusibles a/b/d/h/m: en ≤ 1 s) sin esperar a la red: se avisa a la
        // captura y a la bocina, se cierra la sesión (≤ 300 ms aunque la red esté atorada) y se cuelga; después
        // se espera a los hilos de audio.
        capturando = false;
        reproduciendo = false;
        final SesionGemini s = sesion;
        sesion = null;
        // Cada paso con su guardia: si uno truena, los demás (sobre todo colgar) corren igual.
        if (s != null) paso("cerrar la sesión", s::cerrar);
        paso("parar el tono", this::pararTonoSostenido);
        if (!noColgar && !MODO_PERSONA.equals(modo) && !(entrante && !entranteContestada)) paso("colgar", this::colgarLinea);
        if (waMarcadaPorMi) { waMarcadaPorMi = false; paso("colgar la llamada de WhatsApp", this::colgarWhatsapp); }
        paso("detener la captura", this::detenerCaptura);
        paso("detener la bocina", this::detenerReproduccion);
        paso("parar el WAV al contestar", this::detenerWavContestar);
        paso("cerrar la grabación", this::cerrarGrabacion);
        paso("soltar el altavoz", this::soltarAltavoz);
        if (rutaRaiz && muteMicFix == 1) paso("desmutear el mic físico", this::desmutearMicFisicoRaiz); // v7.1: solo si activamos FIX A por flag. onDestroy aún llama al desmutear como safety net (idempotente por el guard isMicrophoneMute()).
        paso("soltar los candados", this::soltarCandados);
        paso("quitar el seguimiento de la línea", this::quitarCallback);
        if (rutaRaiz) paso("cerrar los mixers de la ruta I-3", RaizUtil::cerrarAmbosMixers);
        if (trozosVozTirados > 0) {
            Bitacora.log("Cola de voz: " + trozosVozTirados + " trozos tirados en la llamada (estaba llena: " + MAX_CHUNKS_VOZ + ").");
        }
        Bitacora.log("Terminado (" + motivo + ").");
        estadoLlamada = "idle";
        enConversacion = false;
        enCurso = false;
        entrante = false;
        entranteContestada = false;
        entranteWaContestada = false;
        if (!campanaActiva && !guardia) {
            paso("quitar el primer plano", () -> stopForeground(STOP_FOREGROUND_REMOVE));
            enPrimerPlano = false;
            stopSelf();
        } else if (!campanaActiva) {
            actualizarNotificacion("Entrantes", "Esperando llamadas entrantes");
        }
        intentoCerrado = true;
    }

    /** Un paso de terminar(): si lanza una excepción se anota y se sigue con lo demás. */
    private static void paso(String nombre, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            Bitacora.log("Al terminar falló «" + nombre + "» (" + e + "); sigo con lo demás.");
        }
    }

    // endCall() SÍ funciona en AOSP 14 para una app normal con ANSWER_PHONE_CALLS (verificado por
    // `arquitecto`): el fusible b vale aun sin InCallService. Está deprecado a favor de InCallService,
    // pero sigue disponible; con el InCallService ligado preferimos Call.disconnect().
    @SuppressWarnings("deprecation")
    private void colgarLinea() {
        if (ServicioEnLlamada.enLlamada()) {
            ServicioEnLlamada.colgar();
            Bitacora.log("Colgado por InCallService (Call.disconnect()).");
            return;
        }
        try {
            boolean ok = telecom.endCall();
            Bitacora.log("endCall devolvió " + ok + (ok ? "" : " (quizá ya no había llamada)"));
        } catch (SecurityException e) {
            Bitacora.log("endCall rechazado (falta ANSWER_PHONE_CALLS): " + e.getMessage());
        }
    }

    // --- Altavoz -------------------------------------------------------------

    // setSpeakerphoneOn/isSpeakerphoneOn están deprecados desde API 31 a favor de setCommunicationDevice;
    // se llaman a propósito como respaldo y para registrar cuál método quedó en efecto.
    @SuppressWarnings("deprecation")
    private void ponerAltavoz() {
        if (!bocina) { // 2.6: no se pide ninguna ruta; se anota la que puso Telecom
            Bitacora.log("Bocina 0: no pido el altavoz. Ruta de la llamada según Telecom: " + ServicioEnLlamada.rutaActual() + ".");
            return;
        }
        if (ServicioEnLlamada.enLlamada()) {
            ServicioEnLlamada.rutaAltavoz();
            Bitacora.log("Altavoz por InCallService (setAudioRoute ROUTE_SPEAKER).");
            return;
        }
        altavozPedido = true; // se suelta en terminar()/onDestroy(): si no, la petición queda para otras apps
        boolean porDispositivo = false;
        try {
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                    porDispositivo = am.setCommunicationDevice(d);
                    break;
                }
            }
            Bitacora.log("Altavoz por setCommunicationDevice: " + (porDispositivo ? "aceptado" : "no aceptado"));
        } catch (Exception e) {
            Bitacora.log("setCommunicationDevice falló: " + e.getMessage());
        }
        try {
            am.setSpeakerphoneOn(true);
        } catch (Exception e) {
            Bitacora.log("setSpeakerphoneOn falló: " + e.getMessage());
        }
        try {
            AudioDeviceInfo dev = am.getCommunicationDevice();
            String tipo = dev != null ? nombreTipoDispositivo(dev.getType()) : "ninguno";
            Bitacora.log("Dispositivo de comunicación en efecto: " + tipo + " · altavoz=" + am.isSpeakerphoneOn());
        } catch (Exception ignorado) {
        }
    }

    /** Suelta lo que pidió ponerAltavoz (Android solo lo suelta al morir el proceso). Hallazgo de `dispositivo`. */
    @SuppressWarnings("deprecation")
    private void soltarAltavoz() {
        if (!altavozPedido) return;
        altavozPedido = false;
        try {
            am.clearCommunicationDevice();
        } catch (Exception ignorado) {
        }
        try {
            am.setSpeakerphoneOn(false);
        } catch (Exception ignorado) {
        }
        Bitacora.log("Altavoz soltado (clearCommunicationDevice y setSpeakerphoneOn(false)).");
    }

    // --- Mute del mic físico en ruta raíz ------------------------------------

    /**
     * En ruta raíz el mic físico NO alimenta nada que la app necesite: el DL del interlocutor
     * entra por tinycap (MM9 ← VOC_REC_DL) y la voz de Aria sube por tinyplay
     * (PCM 0,1 → MM2 → Incall_Music → modem UP). Dejarlo abierto significa que capta lo que
     * suena por el earpiece del A72 (la voz del interlocutor en DL) y lo retransmite por
     * VoiceMMode1_Tx al UP del modem → el A55 oye eco. Lo muteamos a nivel AudioManager:
     * el camino kernel sigue abierto (el modem no se queja) pero envía silencio digital.
     */
    private void silenciarMicFisicoRaiz() {
        try {
            if (am != null && !am.isMicrophoneMute()) {
                am.setMicrophoneMute(true);
                Bitacora.log("Ruta RAÍZ: mic FÍSICO muteado · el DL llega por tinycap (MM9), el UP sale por tinyplay (MM2); así el earpiece no se re-emite acústicamente por el mic.");
            }
        } catch (Exception e) {
            Bitacora.log("Ruta RAÍZ: no pude mutear el mic físico (" + e.getMessage() + "); el eco acústico puede seguir.");
        }
    }

    private void desmutearMicFisicoRaiz() {
        try {
            if (am != null && am.isMicrophoneMute()) {
                am.setMicrophoneMute(false);
                Bitacora.log("Ruta RAÍZ: mic físico desmuteado al terminar.");
            }
        } catch (Exception ignorado) {}
    }

    // --- Captura del micrófono ----------------------------------------------

    private void iniciarCaptura() {
        if (capturando) return;
        capturando = true;
        hiloCaptura = new Thread(this::bucleCaptura, "captura-mic");
        hiloCaptura.start();
    }

    private void bucleCaptura() {
        FuenteAudio rec = null;
        prioridadDeAudio();
        try {
            int fuente = fuenteParaLlamada();
            rec = construirGrabadora(fuente, RATE_MIC);
            if (rec == null || rec.getState() != FuenteAudio.ESTADO_LISTO) {
                Bitacora.log("No se pudo abrir el micrófono (fuente " + nombreFuente(fuente) + ").");
                return;
            }
            int sid = rec.getAudioSessionId();
            if (sid > 0) aplicarEco(sid);
            rec.startRecording();
            Bitacora.log("Micrófono abierto: " + (rutaRaiz ? "RAÍZ VOC_REC_DL" : nombreFuente(fuente)) + " 16 kHz mono, tramas de 20 ms.");
            byte[] trama = new byte[TRAMA_MIC_BYTES];
            long ultimoAviso = 0;
            boolean dispositivoAnotado = false; // 2.6: de dónde toma Android el micrófono (una vez, tras la primera trama)
            FiltroTono filtroTono = new FiltroTono(RATE_MIC);
            while (capturando) {
                int n = rec.read(trama, 0, trama.length);
                if (n <= 0) {
                    if (n < 0) {
                        Bitacora.log("Lectura del micrófono devolvió error " + n + "; se detiene la captura.");
                        break;
                    }
                    continue;
                }
                ultimoMicrofono = System.currentTimeMillis();
                if (!dispositivoAnotado) {
                    dispositivoAnotado = true;
                    Bitacora.log("Micrófono: Android lo toma de " + nombreDispositivo(rec.getDispositivoRuta()) + ".");
                }
                Grabacion g = grabacion;
                if (g != null) g.microfono(trama, n); // 2.5: lo que capta el micrófono, antes del filtro y del medio dúplex
                // Medio dúplex: no mandar mientras Aria habla y 500 ms después.
                boolean silenciarEnvio = personaHablando || System.currentTimeMillis() < personaHablaHastaMs;
                // Filtro del tono de llamada: una copia por trama (el filtro retiene referencias).
                byte[] copia = java.util.Arrays.copyOf(trama, n);
                SesionGemini s = sesion;
                MarcasLatencia m = marcas;
                for (byte[] f : filtroTono.filtra(copia)) {
                    if (!silenciarEnvio && s != null && s.enviarMicrofono(f, f.length)) {
                        m.alEnviarTrama(System.currentTimeMillis(), Wav.rms(f, f.length)); // fin de la voz local
                    }
                }
                boolean tono = filtroTono.enTono();
                enTonoAhora = tono;
                if (tono) ultimoTonoMs = System.currentTimeMillis();

                long ahora = System.currentTimeMillis();
                if (ahora - ultimoAviso > 3000) {
                    ultimoAviso = ahora;
                    boolean silenciado = rec.isClientSilenced();
                    Bitacora.log(String.format(Locale.US, "Mic: RMS %.0f · %s%s%s", Wav.rms(trama, n),
                            silenciado ? "SILENCIADO por Android" : "con señal",
                            silenciarEnvio ? " · (medio dúplex: no se envía)" : "",
                            filtroTono.enTono() ? " · TONO de llamada (no se envía)" : ""));
                }
            }
        } catch (Exception e) {
            Bitacora.log("Error en la captura: " + e.getMessage());
        } finally {
            if (cancelaEco != null) {
                try { cancelaEco.release(); } catch (Exception ignorado) {}
                cancelaEco = null;
            }
            if (rec != null) {
                try { rec.stop(); } catch (Exception ignorado) {}
                rec.release();
            }
        }
    }

    /** Conexión con el ayudante sin root; null (y la razón en la bitácora) si no responde o no hay llamada activa.
     *  Si el ayudante no está corriendo (nadie escucha en su puerto), intenta arrancarlo UNA vez con el ADB local. */
    private synchronized ConexionAyudante conectarAyudante() {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) { Bitacora.log("Ayudante: no hay carpeta externa de la app para el token."); return null; }
            String token = ConexionAyudante.asegurarToken(dir);
            String modoAyudante = ayudanteVoip ? "voip " + paqueteWa() : "";
            try {
                return ConexionAyudante.tomar(token, ConexionAyudante.PUERTO, Bitacora::log, modoAyudante);
            } catch (java.net.ConnectException sinAyudante) {
                Bitacora.log("Ayudante: no estaba corriendo; intento arrancarlo desde la app (ADB local).");
                if (!arrancarAyudanteLocal(false)) return null;
                return ConexionAyudante.tomar(token, ConexionAyudante.PUERTO, Bitacora::log, modoAyudante);
            }
        } catch (Exception e) {
            Bitacora.log("Ayudante: no pude conectar (" + e.getMessage() + "). ¿Hay una llamada activa?");
            return null;
        }
    }

    private static final String JAR_AYUDANTE_TMP = "/data/local/tmp/sondeo.jar";
    private static final String LOG_AYUDANTE_TMP = "/data/local/tmp/ayudante.log";

    /** Corre un comando de shell por el ADB local (127.0.0.1:5555) con la llave propia de la app. */
    private String shellLocal(String comando) throws Exception {
        // En campaña, si adbd se reinicia un momento (el Wi-Fi o el sistema lo hacen a veces) se reintenta unos segundos antes de rendirse.
        for (int intento = 1; ; intento++) {
            try {
                return AdbLocal.ejecutar(new File(getFilesDir(), "adb_llave.b64"), "127.0.0.1", AdbLocal.PUERTO, comando, 60000, Bitacora::log);
            } catch (java.net.ConnectException e) {
                if (!campanaActiva || intento >= 8 || campanaParar) throw e;
                if (intento == 1) Bitacora.log("ADB local: no responde; reintento unos segundos por si se está reiniciando.");
                Thread.sleep(3000);
            }
        }
    }

    /**
     * Arranca el ayudante sin root sin computadora: saca sondeo.jar de los assets, lo deja donde «shell» lo lee y lo lanza
     * por el ADB local. Requiere adbd en TCP (adb tcpip 5555, una vez tras cada reinicio) y, la primera vez, aceptar la llave en el cel.
     * @param avisaSiFalla true cuando lo pidió la persona con «iniciar_ayudante» (explica el requisito si falla).
     */
    private synchronized boolean arrancarAyudanteLocal(boolean avisaSiFalla) {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) { Bitacora.log("Ayudante: no hay carpeta externa de la app."); return false; }
            File jar = new File(dir, "sondeo.jar");
            try (java.io.InputStream in = getAssets().open("sondeo.jar"); java.io.FileOutputStream o = new java.io.FileOutputStream(jar)) {
                byte[] b = new byte[16384];
                for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            }
            String origen = "/sdcard/Android/data/" + getPackageName() + "/files/sondeo.jar";
            shellLocal("pkill -f '[s]ondeo.Ayudante'");
            String copia = shellLocal("rm -f " + JAR_AYUDANTE_TMP + "; cp " + origen + " " + JAR_AYUDANTE_TMP + " && echo copiado");
            if (!copia.contains("copiado")) { Bitacora.log("Ayudante: no pude copiar el jar (" + copia.trim() + ")."); return false; }
            String salida = shellLocal("CLASSPATH=" + JAR_AYUDANTE_TMP + " setsid nohup app_process /system/bin sondeo.Ayudante </dev/null >"
                    + LOG_AYUDANTE_TMP + " 2>&1 & sleep 2; cat " + LOG_AYUDANTE_TMP);
            if (salida.contains("escuchando")) { Bitacora.log("Ayudante sin root arrancado desde la app (127.0.0.1:" + ConexionAyudante.PUERTO + ")."); return true; }
            Bitacora.log("Ayudante: no confirmó que esté escuchando. Su bitácora: " + salida.trim());
            return false;
        } catch (java.net.ConnectException e) {
            Bitacora.log("Ayudante: " + AdbLocal.AYUDA_TCPIP + ".");
            return false;
        } catch (Exception e) {
            Bitacora.log("Ayudante: no pude arrancarlo desde la app (" + e + ")." + (avisaSiFalla ? " Revisa que aceptaste «¿Permitir depuración USB?» en el cel." : ""));
            return false;
        }
    }

    // ---- Llamada de WhatsApp sin tocar el celular: ADB local + volcados de pantalla (uiautomator) + toques (input tap) ----

    private List<UiWhatsapp.Nodo> pantallaWa() throws Exception {
        return UiWhatsapp.parsear(shellLocal("uiautomator dump /sdcard/wa_ui.xml >/dev/null 2>&1; cat /sdcard/wa_ui.xml"));
    }

    private void tocarWa(UiWhatsapp.Nodo n) throws Exception {
        shellLocal("input tap " + n.cx() + " " + n.cy());
    }

    private volatile boolean waBotonDirecto;

    /** Espera el botón de llamada del chat: «Llamar» (con menú) o «Llamada» suelto junto a «Videollamada». Deja waBotonDirecto. */
    private UiWhatsapp.Nodo esperarBotonLlamadaWa(long topeMs) throws Exception {
        long fin = SystemClock.elapsedRealtime() + topeMs;
        waBotonDirecto = false;
        do {
            if (cancelaMarcaWa) return null;
            List<UiWhatsapp.Nodo> p = pantallaWa();
            UiWhatsapp.Nodo n = UiWhatsapp.buscar(p, UiWhatsapp.BOTON_LLAMAR, 0, 400);
            if (n != null) return n;
            n = UiWhatsapp.llamadaDirecta(p);
            if (n != null) { waBotonDirecto = true; return n; }
            Thread.sleep(700);
        } while (SystemClock.elapsedRealtime() < fin);
        return null;
    }

    /** Espera hasta tope ms a que aparezca un nodo que cuadre; null si no aparece (o si cancelaron). */
    private UiWhatsapp.Nodo esperarWa(java.util.regex.Pattern p, int yMin, int yMax, long topeMs) throws Exception {
        long fin = SystemClock.elapsedRealtime() + topeMs;
        do {
            if (cancelaMarcaWa) return null;
            UiWhatsapp.Nodo n = UiWhatsapp.buscar(pantallaWa(), p, yMin, yMax);
            if (n != null) return n;
            Thread.sleep(700);
        } while (SystemClock.elapsedRealtime() < fin);
        return null;
    }

    /**
     * Abre el chat con wa.me, toca «Llamar» → «Llamada», espera el cronómetro (= contestaron) y entonces abre la sesión de Aria.
     * Si no contestan en el tope de timbre, cuelga y no abre Gemini (cero gasto). Requiere la pantalla encendida y desbloqueada.
     */
    private void marcarWhatsapp(String digitos) {
        waDestino = digitos;
        try {
            fotoWa(false);
            Bitacora.log("WhatsApp: marcando a " + digitos.substring(0, Math.min(4, digitos.length())) + "… (la pantalla debe estar encendida y desbloqueada).");
            shellLocal("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard");
            if (waDesdeCero) {
                Bitacora.log("WhatsApp: lo cierro y lo vuelvo a abrir para que el chat salga limpio.");
                shellLocal("am force-stop " + paqueteWa());
                Thread.sleep(2000);
            }
            // Al abrir WhatsApp de cero, el enlace del chat a veces se pierde y queda la lista de chats: se pide hasta 3 veces.
            UiWhatsapp.Nodo llamar = null;
            for (int intento = 1; intento <= 3 && llamar == null && !cancelaMarcaWa; intento++) {
                if (intento > 1) Bitacora.log("WhatsApp: el chat no abrió; lo pido otra vez (intento " + intento + " de 3).");
                shellLocal("am start -a android.intent.action.VIEW -d https://wa.me/" + digitos + " -p " + paqueteWa());
                llamar = esperarBotonLlamadaWa(intento == 1 && waDesdeCero ? 15000 : 9000);
            }
            final boolean directa = waBotonDirecto;
            if (llamar == null) {
                try { // qué había en pantalla (sin datos de nadie: solo etiquetas de la interfaz)
                    StringBuilder v = new StringBuilder();
                    for (UiWhatsapp.Nodo n : pantallaWa()) { if (!n.etiqueta().isEmpty() && v.length() < 400) v.append('«').append(n.etiqueta().length() > 30 ? n.etiqueta().substring(0, 30) : n.etiqueta()).append("» "); }
                    Bitacora.log("WhatsApp: en pantalla había: " + (v.length() == 0 ? "(nada legible)" : v));
                } catch (Exception ignorado) { /* solo diagnóstico */ }
                falloMarcaWa("no encontré el botón «Llamar» del chat");
                return;
            }
            tocarWa(llamar);
            // Dos formas de chat: un botón «Llamar» que abre un menú (Llamada, Videollamada, Enlace), o dos botones sueltos
            // «Videollamada» y «Llamada» en la barra (entonces ya se tocó el de voz y no hay menú).
            UiWhatsapp.Nodo voz = directa ? null : esperarWa(UiWhatsapp.OPCION_VOZ, 0, Integer.MAX_VALUE, 5000);
            if (directa) Bitacora.log("WhatsApp: este chat trae el botón «Llamada» directo en la barra; lo toqué.");
            else if (voz != null) tocarWa(voz);
            else {
                Bitacora.log("WhatsApp: no salió el menú de llamada; espero por si la llamada empezó sola.");
                try { Bitacora.log("WhatsApp: tras tocar «Llamar» había: " + UiWhatsapp.resumen(pantallaWa())); } catch (Exception ignorado) { /* solo diagnóstico */ }
            }
            waMarcadaPorMi = true;
            // «Contestaron» = Telecom ve la llamada de WhatsApp (autogestionada) en ACTIVE. La pantalla de llamada no se puede leer
            // (uiautomator: «could not get idle state»), pero `dumpsys telecom` sí dice el estado.
            long tope = Math.max(10, maxTimbreS) * 1000L;
            long fin = SystemClock.elapsedRealtime() + tope;
            String estado = null, anterior = "";
            long sinLlamada = SystemClock.elapsedRealtime();
            while (SystemClock.elapsedRealtime() < fin && !cancelaMarcaWa) {
                estado = estadoTelecomWa();
                String visto = estado == null ? "(sin llamada)" : estado;
                if (!visto.equals(anterior)) { Bitacora.log("WhatsApp: estado de la llamada en Telecom → " + visto); anterior = visto; }
                if ("ACTIVE".equals(estado)) break;
                if (estado != null) sinLlamada = SystemClock.elapsedRealtime();
                else if (SystemClock.elapsedRealtime() - sinLlamada > 12000) break; // la llamada nunca se creó
                Thread.sleep(800);
            }
            if (!"ACTIVE".equals(estado)) {
                falloMarcaWa(cancelaMarcaWa ? "cancelado" : estado == null ? "WhatsApp no inició la llamada" : "no contestaron en " + (tope / 1000) + " s");
                return;
            }
            if (cancelaMarcaWa) { falloMarcaWa("cancelado"); return; }
            Bitacora.log("WhatsApp: contestaron; abro la sesión de Aria.");
            marcandoWa = false;
            enAccion(() -> iniciar(MODO_PERSONA));
        } catch (java.net.ConnectException e) {
            Bitacora.log("WhatsApp: " + AdbLocal.AYUDA_TCPIP + ".");
            marcandoWa = false;
            errorDeConexion = true;
            resultadoIntento = "fallo";
            intentoCerrado = true;
        } catch (Exception e) {
            falloMarcaWa("error (" + e + ")");
        }
    }

    /**
     * Llamada de WhatsApp que esta app marcó o contestó: Telecom es quien sabe si sigue viva (el InCallService no ve las
     * autogestionadas). Si deja de verla dos veces seguidas (cada 3 s), colgaron: se cierra a Aria sin esperar al tope.
     */
    private void armarVigilanteWa() {
        new Thread(() -> {
            int sin = 0;
            long ultimoTelecom = 0;
            try {
                while (enCurso && !terminada && ayudanteVoip) {
                    Thread.sleep(1000);
                    if (terminada || !enCurso) return;
                    boolean colgaron = false;
                    // 1) Telecom: la llamada que sigo (por id) ya no está o terminó, dos veces seguidas (cada 3 s).
                    if (System.currentTimeMillis() - ultimoTelecom >= 3000) {
                        ultimoTelecom = System.currentTimeMillis();
                        String e = estadoTelecomWa();
                        sin = e == null ? sin + 1 : 0;
                        if (sin >= 2) { colgaron = true; Bitacora.log("WhatsApp: la llamada terminó (Telecom ya no la ve)."); }
                    }
                    // 2) La notificación de la llamada en curso desapareció y no volvió: señal más rápida, pero se confirma con Telecom.
                    if (!colgaron && NotificacionesWa.enCursoQuitada()) {
                        String e = estadoTelecomWa();
                        if (!"ACTIVE".equals(e)) { colgaron = true; Bitacora.log("WhatsApp: la llamada terminó (se quitó su notificación y Telecom ya no la da por activa)."); }
                    }
                    if (colgaron) {
                        // Colgaron en medio de la llamada: si la persona lo activó, Aria deja un mensaje (la sesión sigue abierta unos segundos).
                        enviarMensajeWa(waDestino, waNombre, MSG_CORTE);
                        enAccion(() -> {
                            if (terminada) return;
                            Bitacora.log("WhatsApp: cierro a Aria.");
                            terminar("la otra persona colgó");
                        });
                        return;
                    }
                }
            } catch (Exception ignorado) { /* sin ADB local no se puede vigilar: el tope de la llamada sigue mandando */ }
        }, "vigilante-wa").start();
    }

    private void falloMarcaWa(String motivo) {
        Bitacora.log("WhatsApp: no se completó la llamada (" + motivo + ").");
        try { colgarWhatsapp(); } catch (Exception ignorado) {}
        waMarcadaPorMi = false;
        // No contestaron: si la persona lo activó, Aria deja un mensaje escrito (antes de cerrar el intento: la campaña espera).
        if (!cancelaMarcaWa && motivo.startsWith("no contestaron")) enviarMensajeWa(waDestino, waNombre, MSG_SALIENTE);
        marcandoWa = false;
        resultadoIntento = cancelaMarcaWa ? "cancelado" : motivo.startsWith("no contestaron") ? "no_contesto" : "fallo";
        intentoCerrado = true;
    }

    /** Estado (DIALING, ACTIVE…) de la llamada de WhatsApp según Telecom; null si no hay ninguna. */
    private String estadoTelecomWa() throws Exception {
        String salida = shellLocal("dumpsys telecom | grep 'tpac=ComponentInfo{" + paqueteWa() + "/'");
        String[] r = UiWhatsapp.seguir(salida, paqueteWa(), waPrevios, waId);
        if (r == null) return null;
        if (!r[0].isEmpty() && waId.isEmpty() && waPrevios != null) { // WhatsApp Business deja llamadas «fantasma»: se sigue SOLO esta
            waId = r[0];
            Bitacora.log("WhatsApp: sigo la llamada " + waId + " en Telecom.");
        }
        return r[1];
    }

    /**
     * Foto de lo que Telecom ya tiene de WhatsApp antes de contestar o marcar, para no confundir llamadas fantasma anteriores con
     * esta. En una entrante la que suena ya existe y es la de ahora.
     */
    private void fotoWa(boolean entrante) throws Exception {
        NotificacionesWa.reiniciarEnCurso();
        waId = "";
        String salida = shellLocal("dumpsys telecom | grep 'tpac=ComponentInfo{" + paqueteWa() + "/'");
        waPrevios = UiWhatsapp.idsPrevios(salida, paqueteWa(), entrante);
        if (!waPrevios.isEmpty()) {
            java.util.Map<String, Integer> porEstado = new java.util.TreeMap<>();
            for (String e : UiWhatsapp.llamadas(salida, paqueteWa()).values()) porEstado.merge(e, 1, Integer::sum);
            Bitacora.log("WhatsApp: Telecom ya tenía " + waPrevios.size() + " llamada(s) vieja(s) de este WhatsApp " + porEstado + "; las ignoro.");
        }
    }

    /**
     * Cuelga la llamada de WhatsApp: primero la tecla de colgar del sistema (Telecom la termina aunque sea autogestionada);
     * se comprueba con `dumpsys telecom`. Si sigue, intenta el botón «Finalizar llamada» (la pantalla de llamada suele no poder leerse).
     */
    private void colgarWhatsapp() {
        try {
            if (estadoTelecomWa() == null) { Bitacora.log("WhatsApp: la llamada ya había terminado."); return; }
            // Lo más limpio: el botón «Colgar» de la notificación de la llamada (WhatsApp cuelga y avisa al otro teléfono al instante).
            if (NotificacionesWa.colgar(this)) {
                for (int k = 0; k < 6; k++) {
                    Thread.sleep(500);
                    if (estadoTelecomWa() == null) { Bitacora.log("WhatsApp: llamada colgada con el botón «Colgar» de su notificación."); return; }
                }
                Bitacora.log("WhatsApp: el botón «Colgar» de la notificación no la terminó; pruebo otros medios.");
            }
            // Del más suave al más duro; cada paso se comprueba con Telecom. WhatsApp es autogestionada: la tecla de colgar
            // del sistema no siempre la termina y su pantalla de llamada no se puede leer.
            String[] pasos = {"input keyevent KEYCODE_ENDCALL"}; // NO usar HEADSETHOOK: es tecla de medios y arranca Spotify u otro reproductor
            for (String paso : pasos) {
                shellLocal(paso);
                for (int k = 0; k < 4; k++) {
                    Thread.sleep(500);
                    if (estadoTelecomWa() == null) { Bitacora.log("WhatsApp: llamada colgada (" + paso.substring(paso.lastIndexOf(' ') + 1) + ")."); return; }
                }
            }
            // Último recurso: cerrar WhatsApp a la fuerza. Termina la llamada; WhatsApp vuelve a abrirse solo con el siguiente mensaje o llamada.
            shellLocal("am force-stop " + paqueteWa());
            String resto = estadoTelecomWa();
            for (int k = 0; k < 8 && resto != null; k++) { Thread.sleep(700); resto = estadoTelecomWa(); }
            Bitacora.log(resto == null ? "WhatsApp: llamada colgada (cerré WhatsApp a la fuerza)." : "WhatsApp: no pude colgar (Telecom aún dice " + resto + "). Cuelga a mano.");
        } catch (Exception e) {
            Bitacora.log("WhatsApp: no pude colgar (" + e + "). Cuelga a mano.");
        }
    }

    private void pararAyudanteLocal() {
        try { shellLocal("pkill -f '[s]ondeo.Ayudante'"); Bitacora.log("Ayudante apagado."); }
        catch (java.net.ConnectException e) { Bitacora.log("Ayudante: " + AdbLocal.AYUDA_TCPIP + "."); }
        catch (Exception e) { Bitacora.log("Ayudante: no pude apagarlo (" + e + ")."); }
    }

    private FuenteAudio construirGrabadora(int fuente, int rate) {
        if (rutaAyudante) {
            if (rate != 16000) { Bitacora.log("Ayudante: la bajada es de 16 kHz y se pidió " + rate + "."); return null; }
            ConexionAyudante c = conectarAyudante();
            return c == null ? null : new FuenteAyudante(c);
        }
        if (rutaRaiz) {
            FuenteRaiz fr = new FuenteRaiz(rate, getFilesDir().getAbsolutePath());
            if (fr.getState() != FuenteAudio.ESTADO_LISTO) { fr.release(); return null; }
            return fr;
        }
        int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = TRAMA_MIC_BYTES * 8;
        int buffer = Math.max(min, TRAMA_MIC_BYTES * 8);
        try {
            AudioRecord ar = new AudioRecord.Builder()
                    .setAudioSource(fuente)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build())
                    .setBufferSizeInBytes(buffer)
                    .build();
            return new FuenteNativa(ar);
        } catch (Exception e) {
            Bitacora.log("No se pudo construir AudioRecord: " + e.getMessage());
            return null;
        }
    }

    private void aplicarEco(int sessionId) {
        if ("default".equals(aec)) return;
        if (!AcousticEchoCanceler.isAvailable()) {
            Bitacora.log("La cancelación de eco por hardware no está disponible en este cel.");
            return;
        }
        try {
            cancelaEco = AcousticEchoCanceler.create(sessionId);
            if (cancelaEco != null) {
                cancelaEco.setEnabled("on".equals(aec));
                Bitacora.log("Cancelación de eco del cel: " + ("on".equals(aec) ? "encendida" : "apagada") + ".");
            }
        } catch (Exception e) {
            Bitacora.log("No se pudo ajustar la cancelación de eco: " + e.getMessage());
        }
    }

    // Hallazgo 6 del arquitecto: captura y bocina con prioridad de audio (la de Android para hilos de audio).
    private static void prioridadDeAudio() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        } catch (Exception e) {
            Bitacora.log("No pude subir la prioridad del hilo de audio: " + e.getMessage());
        }
    }

    private void detenerCaptura() {
        capturando = false;
        if (hiloCaptura != null) {
            try { hiloCaptura.join(500); } catch (InterruptedException ignorado) { Thread.currentThread().interrupt(); }
            hiloCaptura = null;
        }
    }

    // --- Reproducción de la voz de Aria ----------------------------------

    private void iniciarReproduccion() {
        if (reproduciendo) return;
        reproduciendo = true;
        colaVoz.clear();
        hiloReproduccion = new Thread(this::bucleReproduccion, "reproduce-voz");
        hiloReproduccion.start();
    }

    private void bucleReproduccion() {
        SumideroAudio track = null;
        prioridadDeAudio();
        try {
            track = construirReproductor(usoAudio, RATE_VOZ);
            if (track == null || track.getState() != SumideroAudio.ESTADO_LISTO) {
                Bitacora.log("No se pudo abrir el reproductor de la voz de Aria.");
                return;
            }
            reproductor = track;
            track.play();
            Bitacora.log("Reproductor de voz abierto: 24 kHz mono, uso " + (rutaRaiz ? "RAÍZ Incall_Music" : nombreUso(usoAudio))
                    + (rutaRaiz && gananciaTtsDecimas != 10
                        ? " · ganancia TTS x" + String.format(Locale.US, "%.1f", gananciaTtsDecimas / 10.0f) + " (clamp int16; grabación en nivel natural)"
                        : "")
                    + (rutaRaiz && preenfasisCentesimas > 0
                        ? " · pre-énfasis α=" + String.format(Locale.US, "%.2f", preenfasisCentesimas / 100.0f) + " (brillo contra rolloff AMR-WB)"
                        : "")
                    + (rutaRaiz && softclipKneeDecimas != 10
                        ? " · softclip knee x" + String.format(Locale.US, "%.1f", softclipKneeDecimas / 10.0f) + " (headroom tanh)"
                        : "")
                    + (rutaRaiz && hpfHz > 0
                        ? " · HPF 1er orden a " + hpfHz + " Hz (quita rumble sub-fc antes de la ganancia)"
                        : "")
                    + ".");
            boolean dispositivoAnotado = false; // 2.6: por dónde sale la voz (una vez, tras el primer trozo)
            while (reproduciendo) {
                byte[] chunk = colaVoz.poll(200, TimeUnit.MILLISECONDS);
                if (chunk == null) continue;
                Grabacion g = grabacion;
                if (g != null) g.persona(chunk); // 2.5: la voz tal como entra a la bocina (nivel natural, antes de la ganancia)
                String marca = marcas.alEscribirBocina(chunk, System.currentTimeMillis());
                if (marca != null) Bitacora.log(marca);
                // Ajuste V5: solo en ruta raíz amplificamos digitalmente la voz de Aria (en la ruta nativa
                // AudioTrack.setVolume ya cubre el volumen y el camino MM2→Incall_Music no expone un control
                // tipo AudioTrack.setVolume). Si clipa, bajar --es ganancia_tts.
                // V7: pre-énfasis (FIX A) y knee del soft-clip (FIX D) también solo en ruta raíz; con
                // ganancia=10 (×1.0) y preenfasis=0 el chunk pasa sin tocar (comportamiento v6 exacto).
                // V7.4: HPF 1er orden pre-pipe (hpf_hz>0) añadido al condicional; con hpf_hz=0 el loop
                // interno no entra en la rama HPF y el comportamiento es v7.3 bit-a-bit.
                boolean aplicaCadena = rutaRaiz && (gananciaTtsDecimas != 10 || preenfasisCentesimas > 0 || hpfHz > 0);
                byte[] chunkAEscribir = aplicaCadena
                        ? aplicarGananciaPcm16(chunk, gananciaTtsDecimas / 10.0f, preenfasisCentesimas, softclipKneeDecimas, hpfHz)
                        : chunk;
                int escrito = 0;
                while (escrito < chunkAEscribir.length && reproduciendo) {
                    int n = track.write(chunkAEscribir, escrito, chunkAEscribir.length - escrito);
                    if (n <= 0) {
                        Bitacora.log("Error al reproducir: " + n);
                        return;
                    }
                    escrito += n;
                }
                if (!dispositivoAnotado) {
                    dispositivoAnotado = true;
                    Bitacora.log("Voz de Aria: Android la saca por " + nombreDispositivo(track.getDispositivoRuta()) + ".");
                }
            }
        } catch (InterruptedException ignorado) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            Bitacora.log("Error en la reproducción: " + e.getMessage());
        } finally {
            // Si el while se rompió por write<=0 (pacer murió, tinyplay zombie, etc.),
            // bajar reproduciendo deja el estado consistente para getEstado/logs y para
            // cualquier futura reapertura. En cierre ordenado (detenerReproduccion) ya
            // viene en false; esto es defensivo para el camino anormal.
            reproduciendo = false;
            reproductor = null;
            if (track != null) {
                try { track.pause(); track.flush(); track.stop(); } catch (Exception ignorado) {}
                track.release();
            }
        }
    }

    /** Aria fue interrumpida: tira el audio viejo para que no siga sonando. */
    private synchronized void vaciarReproduccion() {
        colaVoz.clear();
        SumideroAudio t = reproductor;
        if (t != null) {
            try {
                t.pause();
                t.flush();
                t.play();
            } catch (Exception ignorado) {
            }
        }
    }

    private SumideroAudio construirReproductor(int uso, int rate) {
        if (rutaAyudante) {
            if (rate != 24000) { Bitacora.log("Ayudante: la subida es de 24 kHz y se pidió " + rate + "."); return null; }
            ConexionAyudante c = conectarAyudante();
            return c == null ? null : new SumideroAyudante(c);
        }
        if (rutaRaiz) {
            SumideroRaiz sr = new SumideroRaiz(rate, getFilesDir().getAbsolutePath(), prefillTtsMs, ditherTts);
            if (sr.getState() != SumideroAudio.ESTADO_LISTO) { sr.release(); return null; }
            return sr;
        }
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = rate / 5 * 2;
        int buffer = Math.max(min, rate / 5 * 2); // ~200 ms
        try {
            AudioTrack at = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(uso)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(buffer)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            return new SumideroNativo(at);
        } catch (Exception e) {
            Bitacora.log("No se pudo construir AudioTrack: " + e.getMessage());
            return null;
        }
    }

    private void detenerReproduccion() {
        reproduciendo = false;
        if (hiloReproduccion != null) {
            try { hiloReproduccion.join(500); } catch (InterruptedException ignorado) { Thread.currentThread().interrupt(); }
            hiloReproduccion = null;
        }
        colaVoz.clear();
    }

    // La cola de voz guarda hasta 60 trozos (mediana 320 ms cada uno, espec §5); si se llena tira lo más viejo,
    // lo avisa UNA vez y al terminar dice cuántos tiró (hallazgo 5 del arquitecto: antes lo hacía en silencio).
    private void encolarVoz(byte[] pcm) {
        ultimoAudioMs = System.currentTimeMillis();
        if (!reproduciendo) return;
        while (colaVoz.size() >= MAX_CHUNKS_VOZ) {
            if (colaVoz.poll() != null && ++trozosVozTirados == 1) {
                Bitacora.log("Cola de voz llena (" + MAX_CHUNKS_VOZ + " trozos): tiro lo más viejo. Aviso único; el total sale al terminar.");
            }
        }
        colaVoz.offer(pcm);
    }

    /**
     * Ajuste V5 (soft-clip) + V7 (pre-énfasis y knee ajustable): aplica ganancia digital
     * a un chunk PCM 16-bit LE mono con saturación suave (tanh), para que los picos de
     * consonantes oclusivas/silbantes amplificados ×3.0 no entren al modem como armónicos
     * de intermodulación por clip duro. Para muestras pequeñas es casi lineal (y ≈ g·x);
     * para muestras grandes satura a ±32767 con derivada continua. No muta el original (la
     * grabación conserva el nivel natural; eso lo hace la copia en el bucle de reproducción).
     *
     * V7 FIX A — pre-énfasis IIR 1er orden `y[n] = x[n] − α·x[n−1]` (α = alpha/100,
     * alpha=0..30, típico 12 → α=0.12). Compensa el rolloff perceptual del AMR-WB en
     * 4-7 kHz: devuelve brillo a sibilantes y consonantes fricativas. El estado `prev`
     * se guarda en `preenfasisEstado` entre chunks del MISMO reproductor (se resetea en
     * reiniciarEstado()). alpha=0 → sin pre-énfasis (v6 exacto, default v7).
     *
     * V7 FIX D — knee del soft-clip ajustable: `tanh(g·x / (ESCALA · kneeDec/10))`. kneeDec=10
     * → tanh clásico v6; kneeDec=11..15 → knee más alto, más headroom antes de saturar
     * (señal media más lineal, pico final sigue ±ESCALA). Útil con ganancias altas que
     * saturan constantemente el rango medio.
     */
    private byte[] aplicarGananciaPcm16(byte[] in, float g, int alpha, int kneeDec, int hpfHzLocal) {
        byte[] out = new byte[in.length];
        int n = in.length / 2;
        final float ESCALA = 32767f;
        final float ESCALA_KNEE = ESCALA * (kneeDec / 10.0f);
        int prev = preenfasisEstado;
        final boolean conPreenfasis = alpha > 0;
        final float ALPHA = alpha / 100.0f;
        // V7.4 HPF 1er orden topología RC equivalente: y[n] = α·(y[n-1] + x[n] − x[n-1]).
        // Estado (hpfXPrev, hpfYPrev) persiste entre chunks del mismo reproductor; reset en
        // reiniciarEstado(). Con hpf_hz=0, conHpf=false y la rama HPF del loop no se ejecuta:
        // la cadena recorre exactamente las mismas líneas de v7.3 (pre-énfasis, tanh, clamp)
        // y por tanto es bit-a-bit idéntica a v7.3.
        final boolean conHpf = hpfHzLocal > 0;
        final float HPF_ALPHA = conHpf
                ? 1f / (1f + (float) (2.0 * Math.PI) * hpfHzLocal / 24000f)
                : 1f;
        float hpfX1 = hpfXPrev, hpfY1 = hpfYPrev;
        for (int i = 0; i < n; i++) {
            int lo = in[i * 2] & 0xFF;
            int hi = in[i * 2 + 1];
            int muestra = (short) (lo | (hi << 8));
            int x = muestra;
            if (conHpf) {
                // IIR 1er orden pre-pipe: HPF a hpfHzLocal Hz. Atenúa contenido sub-fc que
                // de otro modo robaría headroom al tanh cuando ganancia_tts es alta.
                float xf = (float) x;
                float yf = HPF_ALPHA * (hpfY1 + xf - hpfX1);
                hpfX1 = xf;
                hpfY1 = yf;
                x = Math.round(yf);
            }
            if (conPreenfasis) {
                // IIR 1er orden: y[n] = x[n] − α·x[n−1]. Puede exceder int16 momentáneamente;
                // el soft-clip tanh que viene abajo lo doma de vuelta a ±32767.
                // V7.4: `prev` guarda la señal pre-pre-énfasis (post-HPF si conHpf, equivalente
                // a la muestra original si !conHpf → preserva v7.3 bit-a-bit).
                int preIn = x;
                x = x - (int) (ALPHA * prev);
                prev = preIn;
            }
            float y = (float) (ESCALA * Math.tanh(g * x / ESCALA_KNEE));
            int gan = Math.round(y);
            if (gan > 32767) gan = 32767;
            else if (gan < -32768) gan = -32768;
            out[i * 2]     = (byte) gan;
            out[i * 2 + 1] = (byte) (gan >> 8);
        }
        if (conPreenfasis) preenfasisEstado = prev;
        if (conHpf) {
            hpfXPrev = hpfX1;
            hpfYPrev = hpfY1;
        }
        return out;
    }

    // --- Diagnóstico ---------------------------------------------------------

    private void diagTono() {
        Bitacora.log("Diagnóstico: tono de 1 kHz, 2 s (uso " + nombreUso(usoAudio) + ")"
                + ("active".equals(estadoLlamada) ? "" : " · OJO: no hay llamada activa"));
        reproducirBloqueante(tonoSenoidal(1000, 2.0, RATE_VOZ), RATE_VOZ, usoAudio);
        Bitacora.log("Diagnóstico: tono terminado. ¿El interlocutor lo oyó?");
    }

    // Tono continuo para medir la ruta de audio (sobre todo uso=media) ANTES de marcar
    // y ver si sobrevive al conectar la llamada. Se corta con parar_tono o colgar.
    private void diagTonoSostenido() {
        if (tonoSostenido) { Bitacora.log("Diagnóstico: el tono sostenido ya estaba sonando."); return; }
        tonoSostenido = true;
        final int uso = usoAudio;
        Bitacora.log("Diagnóstico: tono SOSTENIDO iniciado (uso " + nombreUso(uso) + "). "
                + "Marca ahora; se corta con cmd=parar_tono o cmd=colgar.");
        hiloTono = new Thread(() -> {
            SumideroAudio track = construirReproductor(uso, RATE_VOZ);
            if (track == null || track.getState() != SumideroAudio.ESTADO_LISTO) {
                Bitacora.log("Diagnóstico: no se pudo abrir el reproductor del tono sostenido.");
                tonoSostenido = false;
                return;
            }
            byte[] buffer = tonoLoop(1000, RATE_VOZ); // 1 s; con 1 kHz a 24 kHz repite sin clic
            try {
                track.play();
                while (tonoSostenido) {
                    int escrito = 0;
                    while (escrito < buffer.length && tonoSostenido) {
                        int n = track.write(buffer, escrito, buffer.length - escrito);
                        if (n <= 0) { tonoSostenido = false; break; }
                        escrito += n;
                    }
                }
            } catch (Exception e) {
                Bitacora.log("Diagnóstico: tono sostenido interrumpido: " + e.getMessage());
            } finally {
                try { track.stop(); } catch (Exception ignorado) {}
                track.release();
            }
        }, "tono-sostenido");
        hiloTono.start();
    }

    private void pararTonoSostenido() {
        if (!tonoSostenido && hiloTono == null) { Bitacora.log("Diagnóstico: no había tono sostenido."); return; }
        tonoSostenido = false;
        if (hiloTono != null) {
            try { hiloTono.join(500); } catch (InterruptedException ignorado) { Thread.currentThread().interrupt(); }
            hiloTono = null;
        }
        Bitacora.log("Diagnóstico: tono sostenido detenido.");
    }

    private static byte[] tonoLoop(double hz, int rate) {
        int muestras = rate; // 1 s exacto
        byte[] pcm = new byte[muestras * 2];
        double paso = 2 * Math.PI * hz / rate;
        for (int i = 0; i < muestras; i++) {
            short v = (short) (Math.sin(paso * i) * 12000);
            pcm[i * 2] = (byte) v;
            pcm[i * 2 + 1] = (byte) (v >> 8);
        }
        return pcm;
    }

    private void diagTts() {
        final String frase = "Prueba de Aria: uno, dos, tres.";
        Bitacora.log("Diagnóstico: voz del sistema con uso " + nombreUso(usoAudio) + ".");
        final int uso = usoAudio;
        if (tts != null) { tts.shutdown(); tts = null; }
        tts = new TextToSpeech(this, estado -> {
            if (estado != TextToSpeech.SUCCESS) {
                Bitacora.log("La voz del sistema no está disponible (estado " + estado + ").");
                return;
            }
            if (tts == null) return;
            int disp = tts.setLanguage(new Locale("es", "MX"));
            if (disp == TextToSpeech.LANG_MISSING_DATA || disp == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(new Locale("es", "ES"));
            }
            tts.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(uso)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            tts.speak(frase, TextToSpeech.QUEUE_FLUSH, null, "diag");
            Bitacora.log("Diagnóstico: hablando «" + frase + "». ¿El interlocutor la oyó?");
        });
    }

    private void diagGrabar() {
        boolean reanudar = capturando;
        if (reanudar) detenerCaptura();
        int fuente = fuenteMic;
        String nombre = "mic_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date())
                + "_" + nombreFuente(fuente) + ".wav";
        File destino = new File(getExternalFilesDir(null), nombre);
        Bitacora.log("Diagnóstico: grabando 5 s del micrófono (" + nombreFuente(fuente) + ") → " + nombre
                + ("active".equals(estadoLlamada) ? "" : " · OJO: no hay llamada activa"));
        FuenteAudio rec = null;
        Wav wav = null;
        try {
            rec = construirGrabadora(fuente, RATE_MIC);
            if (rec == null || rec.getState() != FuenteAudio.ESTADO_LISTO) {
                Bitacora.log("Diagnóstico: no se pudo abrir el micrófono.");
                return;
            }
            wav = new Wav(destino.getAbsolutePath(), RATE_MIC);
            rec.startRecording();
            byte[] buf = new byte[TRAMA_MIC_BYTES];
            long fin = System.currentTimeMillis() + 5000;
            double sumaRms = 0, maxRms = 0;
            int bloques = 0;
            boolean silenciado = false;
            while (System.currentTimeMillis() < fin) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) continue;
                wav.escribir(buf, n);
                double r = Wav.rms(buf, n);
                sumaRms += r;
                maxRms = Math.max(maxRms, r);
                bloques++;
                if (bloques == 10) silenciado = rec.isClientSilenced();
            }
            double media = bloques > 0 ? sumaRms / bloques : 0;
            Bitacora.log(String.format(Locale.US, "Diagnóstico: grabados %d KB · RMS medio %.0f · pico %.0f · %s",
                    wav.bytesPcm() / 1024, media, maxRms, silenciado ? "Android SILENCIÓ el micrófono" : "micrófono con señal"));
            Bitacora.log("Baja el WAV: adb pull " + destino.getAbsolutePath());
        } catch (Exception e) {
            Bitacora.log("Diagnóstico: error al grabar: " + e.getMessage());
        } finally {
            if (rec != null) {
                try { rec.stop(); } catch (Exception ignorado) {}
                rec.release();
            }
            if (wav != null) {
                try { wav.cerrar(); } catch (Exception ignorado) {}
            }
            if (reanudar && "active".equals(estadoLlamada)) iniciarCaptura();
        }
    }

    private void reproducirBloqueante(byte[] pcm, int rate, int uso) {
        SumideroAudio track = construirReproductor(uso, rate);
        if (track == null || track.getState() != SumideroAudio.ESTADO_LISTO) {
            Bitacora.log("Diagnóstico: no se pudo abrir el reproductor del tono.");
            return;
        }
        try {
            track.play();
            int escrito = 0;
            while (escrito < pcm.length) {
                int n = track.write(pcm, escrito, pcm.length - escrito);
                if (n <= 0) break;
                escrito += n;
            }
            Thread.sleep(250);
        } catch (InterruptedException ignorado) {
            Thread.currentThread().interrupt();
        } finally {
            try { track.stop(); } catch (Exception ignorado) {}
            track.release();
        }
    }

    private static byte[] tonoSenoidal(double hz, double segundos, int rate) {
        int muestras = (int) (segundos * rate);
        byte[] pcm = new byte[muestras * 2];
        double paso = 2 * Math.PI * hz / rate;
        int r = rate / 100;
        for (int i = 0; i < muestras; i++) {
            double rampa = 1.0;
            if (i < r) rampa = (double) i / r;
            else if (i > muestras - r) rampa = (double) (muestras - i) / r;
            short v = (short) (Math.sin(paso * i) * 24000 * rampa);
            pcm[i * 2] = (byte) v;
            pcm[i * 2 + 1] = (byte) (v >> 8);
        }
        return pcm;
    }

    // --- Estado de la llamada (TelephonyCallback) ----------------------------

    private void registrarCallback() {
        if (callback != null) return;
        if (!tienePermiso(Manifest.permission.READ_PHONE_STATE)) {
            Bitacora.log("Sin READ_PHONE_STATE no se puede seguir el estado de la llamada (fusible a).");
            return;
        }
        callback = new EstadoLlamada();
        try {
            telefonia.registerTelephonyCallback(hiloTelefonia, callback);
        } catch (SecurityException e) {
            Bitacora.log("No se pudo registrar el seguimiento del estado: " + e.getMessage());
            callback = null;
        }
    }

    private void quitarCallback() {
        if (callback != null) {
            try { telefonia.unregisterTelephonyCallback(callback); } catch (Exception ignorado) {}
            callback = null;
        }
    }

    private final class EstadoLlamada extends TelephonyCallback implements TelephonyCallback.CallStateListener {
        @Override
        public void onCallStateChanged(int estado) {
            switch (estado) {
                case TelephonyManager.CALL_STATE_OFFHOOK:
                    if (tOffhookMs == 0) tOffhookMs = System.currentTimeMillis();
                    vioOffhook = true;
                    cancelar(marcadoWatchdog);
                    marcadoWatchdog = null;
                    marcarActiva();
                    break;
                case TelephonyManager.CALL_STATE_IDLE:
                    if (vioOffhook && ("active".equals(estadoLlamada) || "dialing".equals(estadoLlamada))) {
                        Bitacora.log("Fusible a: la línea pasó a IDLE; cerrando Gemini y colgando.");
                        terminar("la línea quedó libre (colgaron)"); // fusible a
                    }
                    break;
                default:
                    // RINGING entrante: no nos toca
            }
        }
    }

    // --- Candados ------------------------------------------------------------

    private void adquirirCandados() {
        try {
            if (!wake.isHeld()) wake.acquire(30 * 60 * 1000L);
            if (!wifiLock.isHeld()) wifiLock.acquire();
        } catch (Exception e) {
            Bitacora.log("No se pudieron tomar los candados de energía/Wi-Fi: " + e.getMessage());
        }
    }

    private void soltarCandados() {
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignorado) {}
        try { if (wifiLock != null && wifiLock.isHeld()) wifiLock.release(); } catch (Exception ignorado) {}
    }

    // --- Notificación --------------------------------------------------------

    private Notification notificacion(String titulo, String texto) {
        PendingIntent abrir = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CANAL)
                .setSmallIcon(R.drawable.ic_persona_noti)
                .setContentTitle(titulo)
                .setContentText(texto)
                .setContentIntent(abrir)
                .setOngoing(true)
                .build();
    }

    // --- Campaña: una cola de llamadas, una tras otra ---------------------------

    /** La cola la dejó la pantalla en files/campana_cola.txt (ya sin números repetidos ni inválidos). Solo números que aceptaron la llamada. */
    private void iniciarCampana(Intent intent) {
        List<Campana.Item> cola;
        try {
            File f = new File(getFilesDir(), "campana_cola.txt");
            cola = Campana.cargar(new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException e) {
            Bitacora.log("Campaña: no pude leer la cola (" + e.getMessage() + ").");
            return;
        }
        if (cola.isEmpty()) { Bitacora.log("Campaña: la cola está vacía; no marqué."); return; }
        final boolean wa = "1".equals(valor(intent.getStringExtra(EXTRA_WHATSAPP)));
        final int pausa = Math.max(10, Math.min(600, parseInt(intent.getStringExtra(EXTRA_PAUSA), 30)));
        campanaActiva = true;
        campanaParar = false;
        final List<Campana.Item> items = cola;
        new Thread(() -> correrCampana(items, wa, pausa, intent), "campana").start();
    }

    private void correrCampana(List<Campana.Item> cola, boolean wa, int pausaS, Intent cfg) {
        File res = new File(getExternalFilesDir(null), "campana_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".csv");
        int contestadas = 0, hechas = 0, fallosSeguidos = 0;
        Progreso.total = cola.size(); Progreso.actual = 0; Progreso.contestadas = 0; Progreso.sinRespuesta = 0; Progreso.fallos = 0;
        Progreso.detenida = false; Progreso.motivo = ""; Progreso.ahora = "Empezando…"; Progreso.archivo = res.getName(); Progreso.activa = true;
        Bitacora.log("Campaña: " + cola.size() + " llamadas (" + (wa ? "WhatsApp" : "teléfono") + "), pausa de " + pausaS + " s. Resultados en " + res.getName() + ".");
        try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(res), java.nio.charset.StandardCharsets.UTF_8)) {
            w.write("numero,etiqueta,resultado,hora,segundos\n");
            for (int k = 0; k < cola.size() && !campanaParar; k++) {
                Campana.Item it = cola.get(k);
                actualizarNotificacion("Campaña de Aria", "Llamada " + (k + 1) + " de " + cola.size());
                Bitacora.log("Campaña: llamada " + (k + 1) + "/" + cola.size() + " a " + it.numero.substring(0, Math.min(4, it.numero.length())) + "… (" + it.etiqueta + ").");
                if ((wa || cfg.hasExtra(EXTRA_AYUDANTE)) && !prepararAyudanteCampana()) {
                    Progreso.motivo = "No hay ADB local (el puerto 5555 está apagado). Corre windows\\1_conectar_celular.bat en la PC y empieza de nuevo. No se gastó ningún token.";
                    Bitacora.log("Campaña: detenida ANTES de llamar a la fila " + (k + 1) + ": no hay ADB local ni ayudante (no gasté tokens).");
                    break;
                }
                Progreso.actual = k + 1;
                Progreso.ahora = "Llamando a " + it.numero.substring(0, Math.min(4, it.numero.length())) + "… (" + it.etiqueta + ")";
                long t0 = System.currentTimeMillis();
                String r;
                try { r = intentarLlamada(it, wa, cfg); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                long seg = (System.currentTimeMillis() - t0) / 1000;
                hechas++;
                if ("contestada".equals(r)) { contestadas++; Progreso.contestadas = contestadas; }
                else if ("no_contesto".equals(r) || "cancelado".equals(r)) Progreso.sinRespuesta++;
                else Progreso.fallos++;
                w.write(Campana.filaResultado(it, r, new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()), seg) + "\n");
                w.flush();
                Bitacora.log("Campaña: resultado «" + r + "» (" + seg + " s).");
                if (errorDeConexion) { Bitacora.log("Campaña: detenida porque no hay ADB local (" + AdbLocal.AYUDA_TCPIP + ")."); break; }
                fallosSeguidos = "fallo".equals(r) ? fallosSeguidos + 1 : 0;
                if (fallosSeguidos >= 3) { Bitacora.log("Campaña: detenida por 3 fallos técnicos seguidos (no cuentan los que no contestaron)."); break; }
                if (k < cola.size() - 1 && !campanaParar) Progreso.ahora = "Pausa de " + pausaS + " s antes de la siguiente…";
                try {
                    for (int s = 0; s < pausaS && k < cola.size() - 1 && !campanaParar; s++) Thread.sleep(1000);
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
        } catch (IOException e) {
            Bitacora.log("Campaña: no pude escribir los resultados (" + e.getMessage() + ").");
        } finally {
            Bitacora.log("Campaña terminada: " + hechas + " de " + cola.size() + " llamadas hechas, " + contestadas + " contestadas" + (campanaParar ? " (detenida)" : "") + ".");
            campanaActiva = false;
            Progreso.detenida = campanaParar || hechas < cola.size();
            Progreso.ahora = Progreso.detenida ? "Detenida" : "Terminada";
            Progreso.activa = false;
            enAccion(() -> {
                if (!enCurso && !marcandoWa && !guardia) {
                    paso("quitar el primer plano", () -> stopForeground(STOP_FOREGROUND_REMOVE));
                    enPrimerPlano = false;
                    stopSelf();
                }
            });
        }
    }

    /** ¿Alguien escucha en el puerto del ayudante? */
    private static boolean ayudanteVivo() {
        try (java.net.Socket sk = new java.net.Socket()) {
            sk.connect(new java.net.InetSocketAddress("127.0.0.1", ConexionAyudante.PUERTO), 800);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Antes de cada llamada de campaña: el ayudante tiene que estar corriendo (se arranca si no); si no se puede, no se llama ni se pide token. */
    private boolean prepararAyudanteCampana() {
        if (ayudanteVivo()) return true;
        Depuracion.encender(this);
        Bitacora.log("Campaña: el ayudante no está corriendo; lo arranco antes de llamar.");
        return arrancarAyudanteLocal(false);
    }

    /** Una llamada de la campaña; espera a que termine (contestada, sin respuesta o fallo) y devuelve el resultado. */
    private String intentarLlamada(Campana.Item it, boolean wa, Intent cfg) throws InterruptedException {
        resultadoIntento = "";
        intentoCerrado = false;
        errorDeConexion = false;
        final java.util.concurrent.CountDownLatch lanzada = new java.util.concurrent.CountDownLatch(1);
        enAccion(() -> {
            try {
                prepararOrden();
                aplicarConfig(cfg);
                numero = it.numero;
                tareaLlamada = limpiarTarea(it.tarea);
                if (!cfg.hasExtra(EXTRA_SALUDAR)) saludarAlContestar = true; // Aria saluda primero al contestar, sin esperar un «hola»
                if (wa) {
                    rutaAyudante = true;
                    ayudanteVoip = true;
                    marcandoWa = true;
                    cancelaMarcaWa = false;
                    waDesdeCero = true;
                    waNombre = it.etiqueta;
                    new Thread(() -> marcarWhatsapp(it.numero), "marca-whatsapp").start();
                } else {
                    iniciar(MODO_LLAMAR);
                }
            } catch (RuntimeException e) {
                Bitacora.log("Campaña: no pude lanzar la llamada (" + e + ").");
                resultadoIntento = "fallo";
                intentoCerrado = true;
            } finally {
                lanzada.countDown();
            }
        });
        lanzada.await();
        // Tope duro: techo de la llamada + timbre + margen. Si algo se atora, se corta y se sigue.
        long limite = SystemClock.elapsedRealtime() + (Math.max(1, maxMin) * 60L + Math.max(10, maxTimbreS) + 180L) * 1000L;
        while (!intentoCerrado) {
            if (SystemClock.elapsedRealtime() > limite) {
                Bitacora.log("Campaña: la llamada pasó el tope de tiempo; la corto.");
                if (marcandoWa) cancelaMarcaWa = true;
                enAccion(() -> terminar("tope de tiempo de la campaña"));
                Thread.sleep(3000);
                if (resultadoIntento.isEmpty()) resultadoIntento = "fallo";
                break;
            }
            Thread.sleep(500);
        }
        String r = resultadoIntento;
        return r.isEmpty() ? "fallo" : r;
    }

    private void actualizarNotificacion(String titulo, String texto) {
        getSystemService(NotificationManager.class).notify(ID_NOTIFICACION, notificacion(titulo, texto));
    }

    // --- Utilidades ----------------------------------------------------------

    static final int RATE_MIC = 16000, RATE_VOZ = 24000, TRAMA_MIC_BYTES = 640;

    private boolean tienePermiso(String permiso) {
        return checkSelfPermission(permiso) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hayLlamada() {
        LlamadaService s = activo;
        return s != null && ("active".equals(s.estadoLlamada) || "dialing".equals(s.estadoLlamada));
    }

    private static String limpiarTarea(String s) {
        String t = valor(s).replace("\r\n", "\n").replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " ");
        return t.length() > Campana.TAREA_MAX ? t.substring(0, Campana.TAREA_MAX) : t;
    }

    private static String valor(String s) {
        return s == null ? "" : s.trim();
    }

    private static int parseInt(String s, int porDefecto) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return porDefecto;
        }
    }

    static int fuenteDe(String s) {
        if (s == null) return MediaRecorder.AudioSource.VOICE_COMMUNICATION;
        switch (s.toLowerCase(Locale.US)) {
            case "mic": return MediaRecorder.AudioSource.MIC;
            case "reconocimiento":
            case "vr": return MediaRecorder.AudioSource.VOICE_RECOGNITION;
            default: return MediaRecorder.AudioSource.VOICE_COMMUNICATION;
        }
    }

    static String nombreFuente(int fuente) {
        if (fuente == MediaRecorder.AudioSource.MIC) return "mic";
        if (fuente == MediaRecorder.AudioSource.VOICE_RECOGNITION) return "reconocimiento";
        return "comunicacion";
    }

    static int usoDe(String s) {
        if (s == null) return AudioAttributes.USAGE_VOICE_COMMUNICATION;
        switch (s.toLowerCase(Locale.US)) {
            case "media": return AudioAttributes.USAGE_MEDIA;
            case "asistente": return AudioAttributes.USAGE_ASSISTANT;
            default: return AudioAttributes.USAGE_VOICE_COMMUNICATION;
        }
    }

    static String nombreUso(int uso) {
        if (uso == AudioAttributes.USAGE_MEDIA) return "media";
        if (uso == AudioAttributes.USAGE_ASSISTANT) return "asistente";
        return "voz";
    }

    private static String nombreTipoDispositivo(int tipo) {
        switch (tipo) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "altavoz";
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "auricular";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE: return "altavoz (seguro)";
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: return "micrófono del cel";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "audífonos con cable (con micrófono)";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: return "audífonos con cable (sin micrófono)";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "Bluetooth manos libres (SCO)";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return "Bluetooth A2DP";
            case AudioDeviceInfo.TYPE_BLE_HEADSET: return "Bluetooth LE (audífonos)";
            case AudioDeviceInfo.TYPE_USB_HEADSET: return "audífonos USB";
            case AudioDeviceInfo.TYPE_USB_DEVICE: return "dispositivo USB";
            default: return "tipo " + tipo;
        }
    }

    /** 2.6: el dispositivo por el que Android enruta un AudioTrack o AudioRecord (null hasta que arranca la ruta). */
    private static String nombreDispositivo(AudioDeviceInfo d) {
        if (d == null) return "ruta todavía no asignada";
        CharSequence producto = d.getProductName();
        return nombreTipoDispositivo(d.getType()) + (producto != null && producto.length() > 0 ? " «" + producto + "»" : "");
    }
}
