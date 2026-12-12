// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Pantalla de «Android Voice Agent» (v2: la app habla directo con Gemini Live desde el cel).
 * Número, token/Worker, techo de minutos, selectores de audio, modo del preámbulo de Aria, y los modos:
 * llamar, solo marcar e «Aria sin llamada». Abajo, la bitácora en vivo (la misma que va a logcat).
 *
 * Contra toques fantasma (2.4): «Llamar con Aria» y «Solo marcar» solo ARMAN la orden por 3 s y muestran el
 * número; marca el botón «Sí, …» que aparece más abajo (otro punto de la pantalla). Ver Confirmacion.
 *
 * Grabar (2.5): el interruptor «Grabar esta llamada» arranca apagado, no se guarda y se apaga después de cada orden;
 * vale para «Llamar con Aria» e «Aria sin llamada». Cambiarlo cancela una confirmación armada.
 *
 * Sin bocina (2.6): el interruptor «Sin bocina» arranca apagado y no se guarda; prendido, la orden sale con `bocina 0`
 * y la app no pide la bocina: la ruta la deja Telecom. Se queda como esté entre órdenes (no es de consentimiento);
 * cambiarlo cancela una confirmación armada.
 */
public class MainActivity extends Activity {
    static final int FONDO = 0xFF0E0F14, TARJETA = 0xFF1A1C24, TEXTO = 0xFFECECF1, SUAVE = 0xFF9A9CAB,
            ACENTO = 0xFFFF5D8F, COLGAR = 0xFFE5484D, OK = 0xFF36B37E, TARJETA_BOTON = 0xFF2A2D3A;

    private static final String[] PERMISOS = {
            Manifest.permission.CALL_PHONE,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.POST_NOTIFICATIONS,
    };

    private static final String[] FUENTES = {"comunicacion", "mic", "reconocimiento"};
    private static final String[] USOS = {"voz", "media", "asistente"};

    private EditText numero, token, worker, maxmin;
    private TextView bitacora, estadoPermisos;
    private ScrollView scrollBitacora;
    private Button btnFuente, btnUso, btnConfirmar;
    private LinearLayout panelDiag;
    private RadioGroup selModo;
    private CheckBox chkGrabar, chkSinBocina, chkRaiz, chkAyudante, chkWhatsapp;
    private EditText gananciaTts, preenfasis, ditherTts, softclipKnee, prefillMs, hpfHz;
    private LinearLayout panelAvanzado;
    private final int[] idsModo = new int[Ajustes.MODOS.length];

    // Campaña: Excel/CSV + prompt por llamada.
    private static final int PEDIR_ARCHIVO = 41;
    private EditText promptCampana, paisCampana, pausaCampana;
    private TextView resumenCampana, resumenProgreso;
    private ProgressBar barraProgreso;
    private CheckBox chkWhatsappC;
    private final Runnable pintarProgresoTic = new Runnable() {
        @Override public void run() { pintarProgreso(); ui.postDelayed(this, 1000); }
    };
    private Campana.Tabla tablaCampana;
    private String archivoCampana = "";

    private int iFuente = 0, iUso = 0;

    // Confirmación contra toques fantasma: la orden armada, el número que se mostró y la cuenta regresiva.
    private final Confirmacion confirmacion = new Confirmacion();
    private String numeroArmado = "";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable tic = this::pintarConfirmar;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        getWindow().setStatusBarColor(FONDO);
        getWindow().setNavigationBarColor(FONDO);

        // Cuatro pestañas abajo (Llamar, Campaña, Ajustes, Bitácora); cada una es una página con sus tarjetas.
        LinearLayout encabezado = new LinearLayout(this);
        encabezado.setOrientation(LinearLayout.VERTICAL);
        encabezado.setPadding(dp(18), dp(16), dp(18), dp(8));
        texto(encabezado, "Android Voice Agent", 22, TEXTO).setTypeface(Typeface.DEFAULT_BOLD);
        texto(encabezado, "Aria habla directo desde tu cel · " + Huella.CREDITO, 11, SUAVE);
        paginas = new LinearLayout[4];
        for (int k = 0; k < 4; k++) {
            paginas[k] = new LinearLayout(this);
            paginas[k].setOrientation(LinearLayout.VERTICAL);
            paginas[k].setPadding(dp(18), dp(0), dp(18), dp(24));
        }
        final LinearLayout pLlamar = paginas[0], pCampana = paginas[1], pAjustes = paginas[2], pBitacora = paginas[3];

        // --- Llamada: lo esencial arriba; lo de laboratorio, en un panel plegado más abajo ---
        final SharedPreferences prefsUi = getSharedPreferences(Tokens.PREFS, MODE_PRIVATE);
        // --- Pantalla activa: botón para que el celular no apague ni bloquee la pantalla por inactividad, con un tope de horas ---
        LinearLayout tpa = tarjeta(pLlamar, "Pantalla encendida");
        estadoPantalla = texto(tpa, "", 13, TEXTO);
        horasPantalla = campo(tpa, "Horas que se mantiene encendida (1 a " + PantallaActiva.HORAS_MAX + ")", String.valueOf(PantallaActiva.horas(this)), InputType.TYPE_CLASS_NUMBER);
        btnPantalla = boton(tpa, "", ACENTO, v -> {
            if (PantallaActiva.activa(this)) {
                PantallaActiva.apagar(this);
            } else {
                int h = PantallaActiva.HORAS_DEFECTO;
                try { h = Integer.parseInt(horasPantalla.getText().toString().trim()); } catch (NumberFormatException ignorado) { /* queda el defecto */ }
                PantallaActiva.encender(this, h);
            }
            pintarPantalla();
        });
        texto(tpa, "Evita que la pantalla se apague y se bloquee sola, para que Aria pueda abrir WhatsApp y escribir sin que desbloquees. No quita tu PIN: si bloqueas con el botón de encendido o reinicias el celular, vuelve a pedirlo. Gasta más batería y deja el celular abierto: úsalo con cargador y en un lugar seguro.", 12, SUAVE);
        pintarPantalla();

        LinearLayout t1 = tarjeta(pLlamar, "Llamar con Aria");
        numero = campo(t1, "Número (tuyo o de alguien que aceptó)", "", InputType.TYPE_CLASS_PHONE);
        maxmin = campo(t1, "Techo de la llamada (minutos)", "3", InputType.TYPE_CLASS_NUMBER);
        final LinearLayout panelLab = new LinearLayout(this);
        panelLab.setOrientation(LinearLayout.VERTICAL);
        panelLab.setVisibility(View.GONE);
        // Llamada de WhatsApp (u otra app VoIP) en vez de llamada por chip: equivale a --es ayudante voip. Aria entra a la
        // llamada de WhatsApp que ya esté activa (con el micrófono de WhatsApp SIN silenciar). Gana sobre «Modo SIN ROOT».
        chkWhatsapp = new CheckBox(this);
        chkWhatsapp.setText("Llamar por WhatsApp (sin marcar = llamada normal por chip). Pantalla encendida y micrófono de WhatsApp sin silenciar.");
        chkWhatsapp.setTextColor(TEXTO);
        chkWhatsapp.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkWhatsapp.setChecked(prefsUi.getBoolean("ui_whatsapp_default", false));
        chkWhatsapp.setSaveEnabled(false);
        chkWhatsapp.setOnCheckedChangeListener((b, encendido) -> {
            prefsUi.edit().putBoolean("ui_whatsapp_default", encendido).apply();
            cancelarConfirmacion("Cambiaste «Llamada de WhatsApp»: la confirmación se cancela; no marqué. Vuelve a empezar.");
        });
        t1.addView(chkWhatsapp);

        boton(t1, "Llamar con Aria", ACENTO, v -> tocarMarcar("llamar"));
        boton(t1, "Colgar", COLGAR, v -> {
            cancelarConfirmacion(null);
            enviar("colgar");
        });
        // Segundo paso de la confirmación: aparece aquí abajo, lejos de los botones que la arman.
        btnConfirmar = boton(t1, "", OK, v -> confirmarMarcar());
        btnConfirmar.setVisibility(View.GONE);

        LinearLayout tl = tarjeta(pLlamar, "Pruebas y laboratorio");
        texto(tl, "Opciones para probar el audio y la ruta de la llamada. No hace falta tocarlas para el uso normal.", 12, SUAVE);
        boton(tl, "Mostrar u ocultar opciones avanzadas", TARJETA_BOTON, v -> panelLab.setVisibility(panelLab.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        tl.addView(panelLab);
        boton(panelLab, "Aria sin llamada (prueba de voz)", TARJETA_BOTON, v -> pedirYEnviar("persona"));
        boton(panelLab, "Solo marcar (sin Aria)", TARJETA_BOTON, v -> tocarMarcar("solo_marcar"));
        LinearLayout filaSel = filaHorizontal(panelLab);
        btnFuente = botonTenue(filaSel, "Mic: " + FUENTES[iFuente], v -> {
            iFuente = (iFuente + 1) % FUENTES.length;
            btnFuente.setText("Mic: " + FUENTES[iFuente]);
        });
        btnUso = botonTenue(filaSel, "Salida: " + USOS[iUso], v -> {
            iUso = (iUso + 1) % USOS.length;
            btnUso.setText("Salida: " + USOS[iUso]);
        });
        // Modo del preámbulo que acuña el Worker (servicios | persona | flexible). Arranca en el que guardó `config`;
        // lo de aquí vale para la orden que salga de esta pantalla (no se guarda).
        texto(panelLab, "Modo de Aria", 12, SUAVE);
        selModo = new RadioGroup(this);
        selModo.setOrientation(RadioGroup.HORIZONTAL);
        String guardado = Ajustes.modo(this);
        for (int k = 0; k < Ajustes.MODOS.length; k++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(Ajustes.MODOS[k]);
            rb.setTextColor(TEXTO);
            rb.setButtonTintList(ColorStateList.valueOf(ACENTO));
            idsModo[k] = View.generateViewId();
            rb.setId(idsModo[k]);
            rb.setPadding(0, 0, dp(14), 0);
            selModo.addView(rb);
            if (Ajustes.MODOS[k].equals(guardado)) selModo.check(idsModo[k]);
        }
        panelLab.addView(selModo);

        // Grabar (2.5): solo para la orden que sale de aquí; arranca apagado, no se guarda y se apaga al enviar.
        chkGrabar = new CheckBox(this);
        chkGrabar.setText("Grabar esta llamada (Aria avisa que se graba)");
        chkGrabar.setTextColor(TEXTO);
        chkGrabar.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkGrabar.setChecked(false);
        chkGrabar.setSaveEnabled(false); // ni al girar la pantalla se restaura
        chkGrabar.setOnCheckedChangeListener((b, encendido) ->
                cancelarConfirmacion("Cambiaste «Grabar»: la confirmación se cancela; no marqué. Vuelve a empezar."));
        panelLab.addView(chkGrabar);

        // Sin bocina (2.6): la orden sale con bocina 0 y la app no pide la bocina (la ruta la deja Telecom: auricular,
        // audífonos o Bluetooth). Arranca apagado, no se guarda y se queda como esté entre órdenes.
        chkSinBocina = new CheckBox(this);
        chkSinBocina.setText("Sin bocina: dejar la ruta como la ponga el cel (auricular, audífonos o Bluetooth)");
        chkSinBocina.setTextColor(TEXTO);
        chkSinBocina.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkSinBocina.setChecked(false);
        chkSinBocina.setSaveEnabled(false);
        chkSinBocina.setOnCheckedChangeListener((b, encendido) ->
                cancelarConfirmacion("Cambiaste «Sin bocina»: la confirmación se cancela; no marqué. Vuelve a empezar."));
        panelLab.addView(chkSinBocina);

        // 2.7 (RAÍZ): opt-in que enciende la ruta root (SumideroRaiz tinyplay MM2 + FuenteRaiz tinycap MM9) para que el
        // audio sí entre al modem; apagado = ruta clásica (AudioTrack bocina + AudioRecord del mic Android), como antes.
        // A diferencia de «Grabar» y «Sin bocina», ESTE SÍ persiste entre sesiones para que David lo deje puesto y marque
        // desde la UI. Equivale al --es raiz 1 que llega por adb. El sondeo real (su + binarios + mixers I-3) lo hace
        // RaizUtil dentro de LlamadaService; si falla, se cae a la ruta nativa (lo registra la bitácora).
        chkRaiz = new CheckBox(this);
        chkRaiz.setText("Modo RAÍZ (ruta root VoLTE: tinyplay/tinycap vía su)");
        chkRaiz.setTextColor(TEXTO);
        chkRaiz.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkRaiz.setChecked(prefsUi.getBoolean("ui_raiz_default", false));
        chkRaiz.setSaveEnabled(false); // la persistencia la lleva SharedPreferences, no el restore de la vista
        chkRaiz.setOnCheckedChangeListener((b, encendido) -> {
            prefsUi.edit().putBoolean("ui_raiz_default", encendido).apply();
            cancelarConfirmacion("Cambiaste «Modo RAÍZ»: la confirmación se cancela; no marqué. Vuelve a empezar.");
        });
        panelLab.addView(chkRaiz);

        // Sin root: el audio de la llamada pasa por el ayudante de «shell» (iniciar_ayudante.sh/.ps1, una vez tras cada
        // reinicio del cel). Equivale a --es ayudante 1. Persiste como el Modo RAÍZ. Si están los dos, gana este.
        chkAyudante = new CheckBox(this);
        chkAyudante.setText("Modo SIN ROOT (ayudante de adb; ver iniciar_ayudante)");
        chkAyudante.setTextColor(TEXTO);
        chkAyudante.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkAyudante.setChecked(prefsUi.getBoolean("ui_ayudante_default", false));
        chkAyudante.setSaveEnabled(false);
        chkAyudante.setOnCheckedChangeListener((b, encendido) -> {
            prefsUi.edit().putBoolean("ui_ayudante_default", encendido).apply();
            cancelarConfirmacion("Cambiaste «Modo SIN ROOT»: la confirmación se cancela; no marqué. Vuelve a empezar.");
        });
        panelLab.addView(chkAyudante);

        // v7.3: palanca directa de volumen de la voz de Aria en ruta RAÍZ. Default 30 (×3.0) =
        // v6-exacto; subir a 45-60 (×4.5-×6.0) cuando el A55 reporta que suena bajito. Clamp del
        // servicio: 10..50; tanh protege picos. Persiste en Tokens.PREFS (ui_ganancia_tts) y se
        // manda en cada orden como --es ganancia_tts N. No cancela la confirmación (es un número que
        // David puede estar ajustando mientras arma la orden).
        int gananciaDef = prefsUi.getInt("ui_ganancia_tts", 30);
        gananciaTts = campo(panelLab, "Volumen TTS (décimas; 10=×1.0 … 30=×3.0 default … 50=×5.0; sube a 45-60 si suena bajito)",
                String.valueOf(gananciaDef), InputType.TYPE_CLASS_NUMBER);

        // v7.3: bloque "Audio avanzado" oculto por default. Expone las palancas v7 que hoy solo
        // llegaban por --es desde adb (pre-énfasis, dither, soft-clip knee, prefill). Todas tienen
        // default v6-exacto; mientras no se toquen, el Intent sale idéntico a v7.2. Patrón de
        // panelDiag (línea 190): botón que alterna visibilidad.
        boton(panelLab, "Audio avanzado (opt-in; solo ruta RAÍZ)", TARJETA_BOTON, v -> {
            boolean ver = panelAvanzado.getVisibility() != View.VISIBLE;
            panelAvanzado.setVisibility(ver ? View.VISIBLE : View.GONE);
        });
        panelAvanzado = new LinearLayout(this);
        panelAvanzado.setOrientation(LinearLayout.VERTICAL);
        panelAvanzado.setVisibility(View.GONE);
        panelLab.addView(panelAvanzado);
        int preenDef = prefsUi.getInt("ui_preenfasis", 0);
        preenfasis = campo(panelAvanzado, "Pre-énfasis α×100 (0..30; 0=off default v6; 12=α=0.12 compensa rolloff AMR-WB)",
                String.valueOf(preenDef), InputType.TYPE_CLASS_NUMBER);
        int dithDef = prefsUi.getInt("ui_dither_tts", 0);
        ditherTts = campo(panelAvanzado, "Dither TTS ±int16 (0..8; 0=cero puro v6; 2=anti-DTX ≈-84 dBFS)",
                String.valueOf(dithDef), InputType.TYPE_CLASS_NUMBER);
        int kneeDef = prefsUi.getInt("ui_softclip_knee", 10);
        softclipKnee = campo(panelAvanzado, "Soft-clip knee ×0.1 (10..20; 10=v6; 11..15 más headroom)",
                String.valueOf(kneeDef), InputType.TYPE_CLASS_NUMBER);
        int prefillDef = prefsUi.getInt("ui_prefill_ms", 500);
        prefillMs = campo(panelAvanzado, "Prefill ms (100..2000; 500=v6; 250 recorta latencia del primer saludo)",
                String.valueOf(prefillDef), InputType.TYPE_CLASS_NUMBER);
        // v7.4: HPF 1er orden pre-pipe. Default 0=off (v7.3 bit-a-bit). 80..120 Hz típico para
        // quitar rumble sub-grave que roba headroom al tanh cuando ganancia_tts es alta.
        int hpfDef = prefsUi.getInt("ui_hpf_hz", 0);
        hpfHz = campo(panelAvanzado, "HPF Hz (0..200; 0=off default v7.3; 80-120 quita rumble sub-grave y libera headroom al tanh)",
                String.valueOf(hpfDef), InputType.TYPE_CLASS_NUMBER);

        // --- Campaña ---
        LinearLayout tp = tarjeta(pCampana, "Avance de la campaña");
        resumenProgreso = texto(tp, "Sin campaña en marcha.", 13, TEXTO);
        barraProgreso = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barraProgreso.setProgressTintList(ColorStateList.valueOf(ACENTO));
        tp.addView(barraProgreso, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10)));
        boton(tp, "Detener campaña", COLGAR, v -> {
            cancelarConfirmacion(null);
            enviar("campana_parar");
        });

        LinearLayout tc = tarjeta(pCampana, "Preparar campaña (4 pasos)");
        texto(tc, "Aria llama una por una, solo a números que aceptaron recibir la llamada.", 12, SUAVE);
        texto(tc, "1. ¿Por dónde llamar?", 14, TEXTO).setTypeface(Typeface.DEFAULT_BOLD);
        chkWhatsappC = new CheckBox(this);
        chkWhatsappC.setText("Por WhatsApp (sin marcar = llamada telefónica normal)");
        chkWhatsappC.setTextColor(TEXTO);
        chkWhatsappC.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkWhatsappC.setChecked(chkWhatsapp.isChecked());
        chkWhatsappC.setSaveEnabled(false);
        chkWhatsappC.setOnCheckedChangeListener((b, encendido) -> chkWhatsapp.setChecked(encendido));
        chkWhatsapp.setOnCheckedChangeListener((b, encendido) -> {
            prefsUi.edit().putBoolean("ui_whatsapp_default", encendido).apply();
            chkWhatsappC.setChecked(encendido);
            cancelarConfirmacion("Cambiaste «Llamada de WhatsApp»: la confirmación se cancela; no marqué. Vuelve a empezar.");
        });
        tc.addView(chkWhatsappC);
        texto(tc, "2. ¿Qué hará Aria en cada llamada?", 14, TEXTO).setTypeface(Typeface.DEFAULT_BOLD);
        texto(tc, "Escribe {{columna}} para meter el dato de cada fila (ej. «Saluda a {{nombre}} y recuérdale su cita de {{fecha}}»).", 12, SUAVE);
        boton(tc, "Cargar uno de mis prompts guardados…", TARJETA_BOTON, v -> elegirPromptParaCampana());
        promptCampana = campo(tc, "Prompt de esta campaña (máx. 1500 caracteres; si lo dejas vacío, rige el ★ de salientes)",
                prefsUi.getString("ui_campana_prompt", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        promptCampana.setMinLines(4);
        promptCampana.setGravity(Gravity.TOP);
        LinearLayout filaC = filaHorizontal(tc);
        paisCampana = campoEnFila(filaC, "Código de país", prefsUi.getString("ui_campana_pais", "57"), InputType.TYPE_CLASS_NUMBER, 1);
        pausaCampana = campoEnFila(filaC, "Pausa entre llamadas (s)", prefsUi.getString("ui_campana_pausa", "30"), InputType.TYPE_CLASS_NUMBER, 1);
        texto(tc, "3. Elige tu archivo", 14, TEXTO).setTypeface(Typeface.DEFAULT_BOLD);
        texto(tc, "Un Excel (.xlsx) o CSV con una fila de títulos (ej. nombre, telefono) y una fila por persona. Se abre el selector de archivos del celular: busca el archivo en Descargas o Drive.", 12, SUAVE);
        boton(tc, "Elegir archivo Excel o CSV", ACENTO, v -> { guardarAjustesCampana(); elegirArchivoCampana(); });
        resumenCampana = texto(tc, "Aún no hay archivo.", 12, TEXTO);
        texto(tc, "4. Empieza", 14, TEXTO).setTypeface(Typeface.DEFAULT_BOLD);
        boton(tc, "Empezar campaña", OK, v -> pedirCampana());

        // --- Prompts de Aria (guardados en el Worker): dos favoritos, uno para salientes y otro para entrantes ---
        LinearLayout tpr = tarjeta(pAjustes, "Prompts de Aria");
        texto(tpr, "Guardados en tu Worker. «★ Salientes» lo usa Aria cuando ella llama; «★ Entrantes», cuando contesta. Si no marcas uno de entrantes, contesta con el de salientes. Las reglas fijas de Aria siempre mandan.", 12, SUAVE);
        lblPrompts = texto(tpr, "Cargando prompts…", 13, TEXTO);
        LinearLayout filaP = filaHorizontal(tpr);
        botonEnFila(filaP, "Elegir…", v -> elegirPrompt());
        botonEnFila(filaP, "Borrar", v -> borrarPromptElegido());
        LinearLayout filaP2 = filaHorizontal(tpr);
        botonEnFila(filaP2, "★ Salientes", v -> marcarPromptFavorito(false));
        botonEnFila(filaP2, "★ Entrantes", v -> marcarPromptFavorito(true));
        promptEditor = campo(tpr, "Texto del prompt (máx. 1500 caracteres)", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        promptEditor.setMinLines(5);
        promptEditor.setGravity(Gravity.TOP);
        boton(tpr, "Guardar este prompt", ACENTO, v -> guardarPromptActual());
        refrescarPrompts("");

        // --- Llamadas entrantes ---
        LinearLayout te = tarjeta(pAjustes, "Llamadas entrantes");
        texto(te, "Aria contesta, se presenta como agente artificial y platica con el «★ Entrantes» de la tarjeta de prompts (si no hay, el de salientes). Cada una gasta una llamada de las que da tu Worker al día.", 12, SUAVE);
        chkEntrantes = new CheckBox(this);
        chkEntrantes.setText("Contestar llamadas entrantes");
        chkEntrantes.setTextColor(TEXTO);
        chkEntrantes.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkEntrantes.setChecked(Ajustes.entrantesActivo(this));
        chkEntrantes.setSaveEnabled(false);
        te.addView(chkEntrantes);
        listaEntrantes = campo(te, "Solo estos números (separados por coma)", Ajustes.entrantesLista(this), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        chkEntCualquiera = new CheckBox(this);
        chkEntCualquiera.setText("Contestar también a números que no están en la lista (y a números ocultos)");
        chkEntCualquiera.setTextColor(TEXTO);
        chkEntCualquiera.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkEntCualquiera.setChecked(Ajustes.entrantesCualquiera(this));
        chkEntCualquiera.setSaveEnabled(false);
        te.addView(chkEntCualquiera);
        chkEntWa = new CheckBox(this);
        chkEntWa.setText("También llamadas de WhatsApp (experimental)");
        chkEntWa.setTextColor(TEXTO);
        chkEntWa.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkEntWa.setChecked(Ajustes.entrantesWhatsapp(this));
        chkEntWa.setSaveEnabled(false);
        te.addView(chkEntWa);
        LinearLayout filaE = filaHorizontal(te);
        timbresEntrantes = campoEnFila(filaE, "Contestar tras (timbres)", String.valueOf(Ajustes.entrantesTimbres(this)), InputType.TYPE_CLASS_NUMBER, 1);
        maxDiaEntrantes = campoEnFila(filaE, "Máximo por día", String.valueOf(Ajustes.entrantesMaxDia(this)), InputType.TYPE_CLASS_NUMBER, 1);
        estadoEntrantes = texto(te, "", 12, TEXTO);
        boton(te, "Guardar entrantes", ACENTO, v -> guardarEntrantes());
        pintarEntrantes();

        // --- WhatsApp: cuál usar y el mensaje escrito cuando una llamada no se concreta ---
        LinearLayout tw = tarjeta(pAjustes, "WhatsApp");
        TextView lblWa = texto(tw, "¿Qué WhatsApp usa Aria? (para entrantes, salientes y campañas)", 13, TEXTO);
        rgWa = new RadioGroup(this);
        rgWa.setOrientation(RadioGroup.VERTICAL);
        rbWaNormal = radioWa("WhatsApp", Ajustes.WA_NORMAL);
        rbWaBusiness = radioWa("WhatsApp Business", Ajustes.WA_BUSINESS);
        rgWa.addView(rbWaNormal);
        rgWa.addView(rbWaBusiness);
        (Ajustes.WA_BUSINESS.equals(Ajustes.whatsappPaquete(this)) ? rbWaBusiness : rbWaNormal).setChecked(true);
        rgWa.setOnCheckedChangeListener((g, id) -> {
            Ajustes.guardarWhatsappPaquete(this, id == rbWaBusiness.getId() ? Ajustes.WA_BUSINESS : Ajustes.WA_NORMAL);
            pintarEntrantes();
        });
        tw.addView(rgWa);
        chkMsgSal = new CheckBox(this);
        chkMsgSal.setText("Si no me contestan una llamada que hizo Aria");
        chkMsgSal.setTextColor(TEXTO);
        chkMsgSal.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkMsgSal.setChecked(Ajustes.mensajeWaSaliente(this));
        chkMsgSal.setSaveEnabled(false);
        chkWaAmbos = new CheckBox(this);
        chkWaAmbos.setText("Contestar entrantes de los dos (WhatsApp y WhatsApp Business)");
        chkWaAmbos.setTextColor(TEXTO);
        chkWaAmbos.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkWaAmbos.setChecked(Ajustes.entrantesAmbosWa(this));
        chkWaAmbos.setSaveEnabled(false);
        chkWaAmbos.setOnCheckedChangeListener((b, marcado) -> { Ajustes.guardarEntrantesAmbosWa(this, marcado); pintarEntrantes(); });
        tw.addView(chkWaAmbos);
        texto(tw, "Mensaje escrito", 13, TEXTO).setTypeface(Typeface.DEFAULT_BOLD);
        texto(tw, "Aria puede dejar un mensaje en el chat cuando la llamada no se concreta. Siempre aclara que es una inteligencia artificial. Si Aria llama primero: máximo uno por número cada 12 horas y 20 al día. Si te llamaron a ti y Aria contestó: puede escribirle cada vez (con un respiro de 1 minuto). La pantalla debe estar encendida y desbloqueada. {nombre} se cambia por el nombre de la fila (en campañas).", 12, SUAVE);
        tw.addView(chkMsgSal);
        txtMsgSal = campo(tw, "Mensaje para salientes", Ajustes.mensajeWaTextoSaliente(this).isEmpty() ? MensajeWa.DEFECTO_SALIENTE : Ajustes.mensajeWaTextoSaliente(this),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        chkMsgEnt = new CheckBox(this);
        chkMsgEnt.setText("Si me llaman por WhatsApp y cuelgan antes de que Aria conteste");
        chkMsgEnt.setTextColor(TEXTO);
        chkMsgEnt.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkMsgEnt.setChecked(Ajustes.mensajeWaEntrante(this));
        chkMsgEnt.setSaveEnabled(false);
        tw.addView(chkMsgEnt);
        txtMsgEnt = campo(tw, "Mensaje para entrantes", Ajustes.mensajeWaTextoEntrante(this).isEmpty() ? MensajeWa.DEFECTO_ENTRANTE : Ajustes.mensajeWaTextoEntrante(this),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        chkMsgCor = new CheckBox(this);
        chkMsgCor.setText("Si cuelgan en medio de la llamada");
        chkMsgCor.setTextColor(TEXTO);
        chkMsgCor.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkMsgCor.setChecked(Ajustes.mensajeWaCorte(this));
        chkMsgCor.setSaveEnabled(false);
        tw.addView(chkMsgCor);
        txtMsgCor = campo(tw, "Mensaje si cuelgan en medio", Ajustes.mensajeWaTextoCorte(this).isEmpty() ? MensajeWa.DEFECTO_CORTE : Ajustes.mensajeWaTextoCorte(this),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        chkMsgEsperar = new CheckBox(this);
        chkMsgEsperar.setText("Si el celular está bloqueado, enviar el mensaje cuando lo desbloquee");
        chkMsgEsperar.setTextColor(TEXTO);
        chkMsgEsperar.setButtonTintList(ColorStateList.valueOf(ACENTO));
        chkMsgEsperar.setChecked(Ajustes.mensajeWaEsperarDesbloqueo(this));
        chkMsgEsperar.setSaveEnabled(false);
        tw.addView(chkMsgEsperar);
        texto(tw, "WhatsApp no le da a Aria el número de quien llama, solo su nombre. Si el nombre no coincide con tus Contactos, escribe aquí "
                + "a quién corresponde (nombre tal como sale en la llamada = número, uno por línea). Sin número, Aria no escribe.", 12, TEXTO);
        txtAgendaWa = campo(tw, "Quién es quién (ej.: Graziany Gómez = 3001234567)", Ajustes.agendaWa(this),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        estadoMsgWa = texto(tw, "", 12, TEXTO);
        boton(tw, "Guardar WhatsApp", ACENTO, v -> guardarMensajesWa());

        // --- Conexión ---
        LinearLayout tt = tarjeta(pAjustes, "Conexión con tu Worker (la llave nunca va al cel)");
        token = campo(tt, "Token efímero (se pega o llega por adb; no se guarda)", "", InputType.TYPE_CLASS_TEXT);
        worker = campo(tt, "URL del Worker (opcional; acuña el token con el secreto del dispositivo)", "", InputType.TYPE_CLASS_TEXT);

        // --- Diagnóstico ---
        LinearLayout t2 = tarjeta(pAjustes, "Diagnóstico (para la matriz del audio en llamada)");
        texto(t2, "Durante una llamada activa: ¿el interlocutor me oye?, ¿yo grabo lo que sale del altavoz?", 12, SUAVE);
        boton(t2, "Abrir diagnóstico", TARJETA_BOTON, v -> {
            boolean ver = panelDiag.getVisibility() != View.VISIBLE;
            panelDiag.setVisibility(ver ? View.VISIBLE : View.GONE);
        });
        panelDiag = new LinearLayout(this);
        panelDiag.setOrientation(LinearLayout.VERTICAL);
        panelDiag.setVisibility(View.GONE);
        t2.addView(panelDiag);
        boton(panelDiag, "Tono de 1 kHz (2 s)", TARJETA_BOTON, v -> enviar("tono"));
        boton(panelDiag, "Voz de prueba (uno, dos, tres)", TARJETA_BOTON, v -> enviar("tts"));
        boton(panelDiag, "Grabar 5 s del micrófono", TARJETA_BOTON, v -> enviar("grabar"));

        // --- Bitácora ---
        LinearLayout t3 = tarjeta(pBitacora, "Bitácora");
        estadoPermisos = texto(t3, "", 12, SUAVE);
        bitacora = texto(t3, "Listo. Pon el token y toca «Aria sin llamada» para probar la voz antes de marcar.", 12, TEXTO);
        bitacora.setTypeface(Typeface.MONOSPACE);
        scrollBitacora = new ScrollView(this);
        t3.removeView(bitacora); // texto() ya lo agregó a t3; aquí va dentro del ScrollView
        scrollBitacora.addView(bitacora);
        LinearLayout.LayoutParams lpB = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(420));
        lpB.topMargin = dp(8);
        t3.addView(scrollBitacora, lpB);
        boton(t3, "Limpiar pantalla", TARJETA_BOTON, v -> bitacora.setText(""));

        // Páginas (cada una con su scroll) y la barra de pestañas con iconos.
        FrameLayout cuerpo = new FrameLayout(this);
        for (int k = 0; k < 4; k++) {
            ScrollView sv = new ScrollView(this);
            sv.addView(paginas[k]);
            scrolls[k] = sv;
            cuerpo.addView(sv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        LinearLayout barra = new LinearLayout(this);
        barra.setOrientation(LinearLayout.HORIZONTAL);
        barra.setBackgroundColor(TARJETA);
        barra.setPadding(0, dp(6), 0, dp(6));
        String[] nombres = {"Llamar", "Campaña", "Ajustes", "Bitácora"};
        int[] iconos = {R.drawable.ic_tab_llamar, R.drawable.ic_tab_campana, R.drawable.ic_tab_ajustes, R.drawable.ic_tab_bitacora};
        for (int k = 0; k < 4; k++) {
            final int idx = k;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(0, dp(4), 0, dp(4));
            ImageView ic = new ImageView(this);
            ic.setImageResource(iconos[k]);
            tab.addView(ic, new LinearLayout.LayoutParams(dp(26), dp(26)));
            TextView tx = new TextView(this);
            tx.setText(nombres[k]);
            tx.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tx.setGravity(Gravity.CENTER);
            tab.addView(tx);
            tab.setOnClickListener(v -> mostrarPagina(idx));
            tabIconos[k] = ic;
            tabTextos[k] = tx;
            barra.addView(tab, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        LinearLayout todo = new LinearLayout(this);
        todo.setOrientation(LinearLayout.VERTICAL);
        todo.setBackgroundColor(FONDO);
        todo.addView(encabezado);
        todo.addView(cuerpo, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        todo.addView(barra);
        todo.setFitsSystemWindows(true);
        mostrarPagina(0);
        setContentView(todo);
    }

    private TextView estadoPantalla;
    private EditText horasPantalla;
    private Button btnPantalla;

    private void pintarPantalla() {
        if (estadoPantalla == null) return;
        long resta = PantallaActiva.restanteMs(this);
        if (resta > 0) {
            long min = resta / 60000;
            estadoPantalla.setText("Encendida: quedan " + (min / 60) + " h " + (min % 60) + " min.");
            btnPantalla.setText("Dejar que se apague sola");
        } else {
            estadoPantalla.setText("Apagada: el celular apaga y bloquea la pantalla como siempre.");
            btnPantalla.setText("Mantener la pantalla encendida");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        PantallaActiva.aplicar(this); // si el proceso se reinició con el botón encendido, vuelve a tomar el wake lock
        pintarPantalla();
        Bitacora.escuchar(this::pintarBitacora);
        ui.removeCallbacks(pintarProgresoTic);
        ui.post(pintarProgresoTic);
        pintarBitacora();
        mostrarPermisos();
        if (Ajustes.entrantesActivo(this)) {
            ordenServicio("guardia"); // la guardia vive en el servicio: al abrir la app se deja encendida (aquí sí puede arrancar)
            if (estadoEntrantes != null) pintarEntrantes();
        }
    }

    @Override
    protected void onPause() {
        cancelarConfirmacion("La pantalla se ocultó: la confirmación se cancela; no marqué.");
        Bitacora.dejarDeEscuchar();
        ui.removeCallbacks(pintarProgresoTic);
        super.onPause();
    }

    // --- Confirmación contra toques fantasma -----------------------------------

    /** Primer paso: arma la orden 3 s y muestra el número; un segundo toque en el mismo botón cancela. */
    private void tocarMarcar(String orden) {
        String num = valor(numero, "");
        if (num.replaceAll("[^0-9+]", "").isEmpty()) {
            Bitacora.log("Escribe primero el número (tuyo o de alguien que aceptó la llamada). No marqué.");
            return;
        }
        boolean armado = confirmacion.tocarBoton(orden, SystemClock.uptimeMillis());
        if (!armado) {
            cancelarConfirmacion("Segundo toque en el mismo botón: cancelado, no marqué (contra toques fantasma).");
            return;
        }
        numeroArmado = num;
        Bitacora.log("Toque en «" + nombreOrden(orden) + "»: para marcar al " + Confirmacion.numeroLegible(num)
                + (grabaLaOrden(orden) ? " y GRABAR" : "") + (chkSinBocina.isChecked() ? " SIN BOCINA" : "")
                + " toca «Sí» abajo antes de 3 s (contra toques fantasma).");
        ui.removeCallbacks(tic);
        pintarConfirmar();
    }

    /** Segundo paso: «Sí, …». Marca solo si la orden sigue vigente y el número es el mismo que se mostró. */
    private void confirmarMarcar() {
        String orden = confirmacion.confirmar(SystemClock.uptimeMillis());
        ui.removeCallbacks(tic);
        btnConfirmar.setVisibility(View.GONE);
        if (orden == null) {
            Bitacora.log("La confirmación ya había vencido: no marqué.");
            return;
        }
        if (!numeroArmado.equals(valor(numero, ""))) {
            Bitacora.log("El número cambió desde el primer toque: no marqué. Vuelve a empezar.");
            return;
        }
        Bitacora.log("Confirmado: " + nombreOrden(orden) + " al " + Confirmacion.numeroLegible(numeroArmado) + ".");
        pedirYEnviar(orden);
    }

    /** Pinta «Sí, … (N s)» cada segundo; al vencer, lo esconde y lo anota. */
    private void pintarConfirmar() {
        long ahora = SystemClock.uptimeMillis();
        String orden = confirmacion.armado(ahora);
        if (orden == null) {
            if (btnConfirmar.getVisibility() == View.VISIBLE) {
                btnConfirmar.setVisibility(View.GONE);
                Bitacora.log("Confirmación vencida: no marqué.");
            }
            return;
        }
        long resta = confirmacion.restaMs(ahora);
        btnConfirmar.setText("Sí, " + ("llamar".equals(orden) ? "llamar con Aria" : "solo marcar")
                + (grabaLaOrden(orden) ? " y GRABAR" : "") + (chkSinBocina.isChecked() ? " sin bocina" : "") + " al "
                + Confirmacion.numeroLegible(numeroArmado) + " (" + ((resta + 999) / 1000) + " s)");
        btnConfirmar.setVisibility(View.VISIBLE);
        ui.postDelayed(tic, Math.min(1000, resta + 50));
    }

    private void cancelarConfirmacion(String motivo) {
        boolean habia = confirmacion.armado(SystemClock.uptimeMillis()) != null || btnConfirmar.getVisibility() == View.VISIBLE;
        confirmacion.cancelar();
        ui.removeCallbacks(tic);
        btnConfirmar.setVisibility(View.GONE);
        if (habia && motivo != null) Bitacora.log(motivo);
    }

    /** ¿Esta orden sale con «grabar»? Solo «llamar» e «persona»: solo marcar no tiene sesión ni captura. */
    private boolean grabaLaOrden(String cmd) {
        return chkGrabar.isChecked() && ("llamar".equals(cmd) || "persona".equals(cmd));
    }

    private static String nombreOrden(String orden) {
        return "llamar".equals(orden) ? "Llamar con Aria" : "Solo marcar";
    }

    private String modoElegido() {
        int id = selModo.getCheckedRadioButtonId();
        for (int k = 0; k < idsModo.length; k++) if (idsModo[k] == id) return Ajustes.MODOS[k];
        return Ajustes.modo(this);
    }

    /** Revisa permisos y, si están, manda el comando; si no, los pide y pide reintentar. */
    private void pedirYEnviar(String cmd) {
        List<String> faltan = new ArrayList<>();
        // «Aria sin llamada» no necesita CALL_PHONE ni READ_PHONE_STATE.
        for (String p : PERMISOS) {
            boolean deLlamada = p.equals(Manifest.permission.CALL_PHONE)
                    || p.equals(Manifest.permission.READ_PHONE_STATE)
                    || p.equals(Manifest.permission.ANSWER_PHONE_CALLS);
            if ("persona".equals(cmd) && deLlamada) continue;
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) faltan.add(p);
        }
        if (!faltan.isEmpty()) {
            Bitacora.log("Pidiendo permisos: " + faltan.size() + " pendientes. Acepta y vuelve a tocar el botón.");
            requestPermissions(faltan.toArray(new String[0]), 1);
            return;
        }
        enviar(cmd);
    }

    private LinearLayout[] paginas;
    private final ScrollView[] scrolls = new ScrollView[4];
    private final ImageView[] tabIconos = new ImageView[4];
    private final TextView[] tabTextos = new TextView[4];

    private void pintarProgreso() {
        if (resumenProgreso == null) return;
        int t = LlamadaService.Progreso.total;
        if (t == 0) { resumenProgreso.setText("Sin campaña en marcha. Prepárala abajo."); barraProgreso.setVisibility(View.GONE); return; }
        barraProgreso.setVisibility(View.VISIBLE);
        barraProgreso.setMax(t);
        int hechas = LlamadaService.Progreso.activa ? Math.max(0, LlamadaService.Progreso.actual - 1) : LlamadaService.Progreso.contestadas + LlamadaService.Progreso.sinRespuesta + LlamadaService.Progreso.fallos;
        barraProgreso.setProgress(hechas);
        resumenProgreso.setText((LlamadaService.Progreso.activa ? "En marcha: llamada " + LlamadaService.Progreso.actual + " de " + t : "Última campaña: " + LlamadaService.Progreso.ahora)
                + "\n✔ " + LlamadaService.Progreso.contestadas + " contestadas   ✖ " + LlamadaService.Progreso.sinRespuesta + " sin respuesta   ⚠ " + LlamadaService.Progreso.fallos + " fallos"
                + (LlamadaService.Progreso.activa ? "\n" + LlamadaService.Progreso.ahora : "")
                + "\nResultados: " + LlamadaService.Progreso.archivo
                + (LlamadaService.Progreso.motivo.isEmpty() ? "" : "\n⚠ " + LlamadaService.Progreso.motivo));
    }

    private void mostrarPagina(int k) {
        for (int i = 0; i < 4; i++) {
            scrolls[i].setVisibility(i == k ? View.VISIBLE : View.GONE);
            int color = i == k ? ACENTO : SUAVE;
            tabIconos[i].setColorFilter(color);
            tabTextos[i].setTextColor(color);
            tabTextos[i].setTypeface(i == k ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private void elegirArchivoCampana() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "text/csv", "text/comma-separated-values",
                "text/plain", "application/csv", "application/octet-stream"});
        startActivityForResult(i, PEDIR_ARCHIVO);
    }

    @Override
    protected void onActivityResult(int codigo, int resultado, Intent datos) {
        super.onActivityResult(codigo, resultado, datos);
        if (codigo != PEDIR_ARCHIVO || resultado != RESULT_OK || datos == null || datos.getData() == null) return;
        final android.net.Uri uri = datos.getData();
        resumenCampana.setText("Leyendo el archivo…");
        new Thread(() -> {
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[16384];
                for (int l; in != null && (l = in.read(b)) > 0; ) {
                    o.write(b, 0, l);
                    if (o.size() > Campana.MAX_BYTES) throw new java.io.IOException("El archivo es muy grande (máximo 8 MB).");
                }
                Campana.Tabla t = Campana.leer(o.toByteArray());
                ui.post(() -> { tablaCampana = t; archivoCampana = uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment(); pintarResumenCampana(); });
            } catch (Exception e) {
                ui.post(() -> { tablaCampana = null; resumenCampana.setText("No pude leer el archivo: " + e.getMessage()); });
            }
        }, "leer-campana").start();
    }

    private void guardarAjustesCampana() {
        getSharedPreferences(Tokens.PREFS, MODE_PRIVATE).edit()
                .putString("ui_campana_prompt", promptCampana.getText().toString())
                .putString("ui_campana_pais", valor(paisCampana, "57"))
                .putString("ui_campana_pausa", valor(pausaCampana, "30"))
                .apply();
    }

    /** Arma la cola con el prompt actual. Null si falta el archivo, el prompt o la columna de teléfonos. */
    private Campana.Cola colaDeCampana() {
        if (tablaCampana == null) { resumenCampana.setText("Primero carga un Excel o CSV."); return null; }
        int col = Campana.columnaTelefono(tablaCampana);
        if (col < 0) { resumenCampana.setText("No encuentro la columna de teléfonos: ponle «Teléfono» o «Celular» al título."); return null; }
        String prompt = promptCampana.getText().toString().trim();
        if (prompt.isEmpty()) { resumenCampana.setText("Escribe el prompt: qué hará Aria en cada llamada."); return null; }
        return Campana.armar(tablaCampana, col, prompt, valor(paisCampana, ""));
    }

    private void pintarResumenCampana() {
        if (tablaCampana == null) return;
        int col = Campana.columnaTelefono(tablaCampana);
        StringBuilder sb = new StringBuilder(archivoCampana + ": " + tablaCampana.filas.size() + " filas, columnas: " + tablaCampana.columnas);
        if (tablaCampana.ignoradasPorTope > 0) sb.append("\n(Solo se leen las primeras ").append(Campana.MAX_FILAS).append("; se ignoraron ").append(tablaCampana.ignoradasPorTope).append(".)");
        if (col < 0) sb.append("\nNo encuentro la columna de teléfonos: ponle «Teléfono» o «Celular» al título.");
        else {
            sb.append("\nTeléfonos en «").append(tablaCampana.columnas.get(col)).append("».");
            String prompt = promptCampana.getText().toString().trim();
            if (!prompt.isEmpty()) {
                Campana.Cola c = Campana.armar(tablaCampana, col, prompt, valor(paisCampana, ""));
                sb.append("\nSe llamará a ").append(c.items.size()).append(" números");
                if (c.invalidos > 0) sb.append("; ").append(c.invalidos).append(" filas sin número válido");
                if (c.repetidos > 0) sb.append("; ").append(c.repetidos).append(" repetidos");
                sb.append('.');
                if (!c.placeholdersSinColumna.isEmpty()) sb.append("\nOJO: el prompt usa ").append(c.placeholdersSinColumna).append(" y no hay esa columna.");
                if (!c.items.isEmpty()) sb.append("\nPrimera llamada → ").append(Confirmacion.numeroLegible(c.items.get(0).numero)).append(":\n").append(c.items.get(0).tarea);
            }
        }
        resumenCampana.setText(sb.toString());
    }

    /** Pide confirmación con el conteo: una campaña llama sola, así que no basta un toque. */
    private void pedirCampana() {
        guardarAjustesCampana();
        pintarResumenCampana();
        final Campana.Cola cola = colaDeCampana();
        if (cola == null) return;
        if (cola.items.isEmpty()) { resumenCampana.setText("No hay ningún número válido en el archivo. No marqué."); return; }
        final boolean wa = chkWhatsapp.isChecked();
        new AlertDialog.Builder(this)
                .setTitle("¿Empezar la campaña?")
                .setMessage("Aria llamará a " + cola.items.size() + " números, uno tras otro, " + (wa ? "por WhatsApp" : "por teléfono")
                        + ", con pausa de " + valor(pausaCampana, "30") + " s y techo de " + valor(maxmin, "3") + " min por llamada.\n\n"
                        + "Hazlo solo si TODAS esas personas aceptaron recibir la llamada de una IA. Aria siempre se presenta como asistente virtual.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Sí, todos aceptaron", (d, w) -> empezarCampana(cola))
                .show();
    }

    private void empezarCampana(Campana.Cola cola) {
        try {
            java.nio.file.Files.write(new java.io.File(getFilesDir(), "campana_cola.txt").toPath(),
                    Campana.guardar(cola.items).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            Bitacora.log("No pude guardar la cola de la campaña (" + e.getMessage() + "). No marqué.");
            return;
        }
        enviar("campana");
    }

    /** Arma el intent de control y arranca el servicio (la Activity está visible: el FGS de micrófono es válido). */
    private void enviar(String cmd) {
        Intent i = new Intent(this, LlamadaService.class);
        i.putExtra(LlamadaService.EXTRA_CMD, cmd);
        boolean campana = "campana".equals(cmd);
        if ("llamar".equals(cmd) || "solo_marcar".equals(cmd) || "persona".equals(cmd) || campana) {
            if (!campana) i.putExtra(LlamadaService.EXTRA_NUMERO, valor(numero, ""));
            else {
                i.putExtra(LlamadaService.EXTRA_PAUSA, valor(pausaCampana, "30"));
                if (chkWhatsapp.isChecked()) i.putExtra(LlamadaService.EXTRA_WHATSAPP, "1");
            }
            i.putExtra(LlamadaService.EXTRA_MAXMIN, valor(maxmin, "3"));
            i.putExtra(LlamadaService.EXTRA_FUENTE, FUENTES[iFuente]);
            i.putExtra(LlamadaService.EXTRA_USO, USOS[iUso]);
            i.putExtra(LlamadaService.EXTRA_MODO, modoElegido());
            String t = valor(token, "");
            String w = valor(worker, "");
            if (!t.isEmpty() && !campana) i.putExtra(LlamadaService.EXTRA_TOKEN, t); // el token de un solo uso no sirve para una cola
            if (!w.isEmpty()) i.putExtra(LlamadaService.EXTRA_WORKER, w);
            if (!campana && grabaLaOrden(cmd)) i.putExtra(LlamadaService.EXTRA_GRABAR, "1");
            if (chkSinBocina.isChecked()) i.putExtra(LlamadaService.EXTRA_BOCINA, "0"); // 2.6: solo esta orden
            if (chkWhatsapp.isChecked()) i.putExtra(LlamadaService.EXTRA_AYUDANTE, "voip"); // WhatsApp: gana sobre el chip
            else if (chkAyudante.isChecked()) i.putExtra(LlamadaService.EXTRA_AYUDANTE, "1");  // sin root: gana sobre el Modo RAÍZ
            if (chkRaiz.isChecked()) i.putExtra(LlamadaService.EXTRA_RAIZ, "1");         // 2.7: ruta root (I-1/I-2/I-3), persiste en prefs
            // v7.3: palancas de calidad del TTS. Persisten en Tokens.PREFS para que David las
            // ajuste una vez y se queden; cada orden las lee y las manda al servicio. Ganancia_tts
            // va SIEMPRE (default 30 = v6-exacto, así David ve el valor en la bitácora del servicio).
            // Las avanzadas sólo van si cambian el default-del-servicio, para no llenar la bitácora
            // de ruido cuando David deja la pantalla sencilla.
            SharedPreferences prefsCal = getSharedPreferences(Tokens.PREFS, MODE_PRIVATE);
            int ganancia = parseIntUi(gananciaTts, 30, 10, 50);
            int preen    = parseIntUi(preenfasis, 0, 0, 30);
            int dith     = parseIntUi(ditherTts, 0, 0, 8);
            int knee     = parseIntUi(softclipKnee, 10, 10, 20);
            int prefill  = parseIntUi(prefillMs, 500, 100, 2000);
            int hpf      = parseIntUi(hpfHz, 0, 0, 200);
            prefsCal.edit()
                    .putInt("ui_ganancia_tts", ganancia)
                    .putInt("ui_preenfasis", preen)
                    .putInt("ui_dither_tts", dith)
                    .putInt("ui_softclip_knee", knee)
                    .putInt("ui_prefill_ms", prefill)
                    .putInt("ui_hpf_hz", hpf)
                    .apply();
            i.putExtra(LlamadaService.EXTRA_GANANCIA_TTS, String.valueOf(ganancia));
            if (preen    != 0)   i.putExtra(LlamadaService.EXTRA_PREENFASIS,    String.valueOf(preen));
            if (dith     != 0)   i.putExtra(LlamadaService.EXTRA_DITHER_TTS,    String.valueOf(dith));
            if (knee     != 10)  i.putExtra(LlamadaService.EXTRA_SOFTCLIP_KNEE, String.valueOf(knee));
            if (prefill  != 500) i.putExtra(LlamadaService.EXTRA_PREFILL_MS,    String.valueOf(prefill));
            if (hpf      != 0)   i.putExtra(LlamadaService.EXTRA_HPF_HZ,        String.valueOf(hpf));
        } else if ("grabar".equals(cmd)) {
            i.putExtra(LlamadaService.EXTRA_FUENTE, FUENTES[iFuente]);
        }
        // Casilla «Llamada de WhatsApp»: «Llamar con Aria» marca por WhatsApp (ADB local + pantalla) en vez de por el chip.
        if (chkWhatsapp.isChecked() && "llamar".equals(cmd)) i.putExtra(LlamadaService.EXTRA_CMD, "llamar_whatsapp");
        startForegroundService(i);
        // 2.5: «Grabar» vale para UNA orden: se apaga al salir cualquier llamada o sesión.
        if ("llamar".equals(cmd) || "solo_marcar".equals(cmd) || "persona".equals(cmd)) chkGrabar.setChecked(false);
    }

    @Override
    public void onRequestPermissionsResult(int codigo, String[] permisos, int[] resultados) {
        super.onRequestPermissionsResult(codigo, permisos, resultados);
        mostrarPermisos();
        boolean todos = true;
        for (int r : resultados) if (r != PackageManager.PERMISSION_GRANTED) todos = false;
        Bitacora.log(todos ? "Permisos concedidos. Vuelve a tocar el botón." : "Faltan permisos; algunos se dan desde Ajustes.");
    }

    private void mostrarPermisos() {
        List<String> faltan = new ArrayList<>();
        for (String p : PERMISOS) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) faltan.add(p.substring(p.lastIndexOf('.') + 1));
        }
        if (faltan.isEmpty()) {
            estadoPermisos.setText("Permisos: todos concedidos.");
            estadoPermisos.setTextColor(OK);
        } else {
            estadoPermisos.setText("Permisos pendientes: " + String.join(", ", faltan));
            estadoPermisos.setTextColor(COLGAR);
        }
    }

    private void pintarBitacora() {
        bitacora.setText(Bitacora.texto());
        scrollBitacora.post(() -> scrollBitacora.fullScroll(View.FOCUS_DOWN));
    }

    // --- Construcción de vistas ---------------------------------------------

    private LinearLayout tarjeta(LinearLayout padre, String titulo) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(16), dp(14), dp(16), dp(16));
        GradientDrawable fondo = new GradientDrawable();
        fondo.setColor(TARJETA);
        fondo.setCornerRadius(dp(18));
        t.setBackground(fondo);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        padre.addView(t, lp);
        texto(t, titulo, 13, ACENTO).setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    // ---- Llamadas entrantes ----
    private CheckBox chkEntrantes, chkEntCualquiera, chkEntWa, chkMsgEsperar;
    private CheckBox chkMsgSal, chkMsgEnt, chkMsgCor, chkWaAmbos;
    private EditText txtMsgSal, txtMsgEnt, txtMsgCor, txtAgendaWa;
    private TextView estadoMsgWa;
    private RadioGroup rgWa;
    private RadioButton rbWaNormal, rbWaBusiness;

    private RadioButton radioWa(String texto, String paquete) {
        RadioButton r = new RadioButton(this);
        boolean instalado = true;
        try { getPackageManager().getPackageInfo(paquete, 0); } catch (Exception e) { instalado = false; }
        r.setText(texto + (instalado ? "" : " (no está instalado)"));
        r.setTextColor(TEXTO);
        r.setButtonTintList(ColorStateList.valueOf(ACENTO));
        r.setId(View.generateViewId());
        r.setSaveEnabled(false);
        return r;
    }
    private EditText listaEntrantes, timbresEntrantes, maxDiaEntrantes;
    private TextView estadoEntrantes;

    private void pintarEntrantes() {
        if (!Ajustes.entrantesActivo(this)) { estadoEntrantes.setText("Apagado: Aria no contesta entrantes."); return; }
        boolean lista = !Ajustes.entrantesLista(this).trim().isEmpty();
        estadoEntrantes.setText("Encendido · " + (Ajustes.entrantesCualquiera(this) ? "a cualquiera" : lista ? "solo la lista" : "⚠ la lista está vacía: no contesta a nadie")
                + " · tras " + Ajustes.entrantesTimbres(this) + " timbres · hoy " + Ajustes.entrantesHoy(this) + " de " + Ajustes.entrantesMaxDia(this) + "."
                + (Ajustes.entrantesWhatsapp(this) ? "\n" + (Ajustes.entrantesAmbosWa(this) ? "WhatsApp y WhatsApp Business" : Ajustes.WA_BUSINESS.equals(Ajustes.whatsappPaquete(this)) ? "WhatsApp Business" : "WhatsApp") + ": " + (NotificacionesWa.permitido(this) ? "acceso a notificaciones concedido." : "⚠ falta el acceso a notificaciones (Ajustes › Notificaciones › Acceso a notificaciones › Aria).") : ""));
    }

    private void ordenServicio(String cmd) {
        Intent i = new Intent(this, LlamadaService.class).putExtra(LlamadaService.EXTRA_CMD, cmd);
        try {
            startForegroundService(i);
        } catch (RuntimeException e) {
            Bitacora.log("No pude mandar «" + cmd + "» al servicio: " + e.getClass().getSimpleName());
        }
    }

    private void guardarMensajesWa() {
        String sal = txtMsgSal.getText().toString().trim(), ent = txtMsgEnt.getText().toString().trim();
        Ajustes.guardarMensajesWa(this, chkMsgSal.isChecked(), chkMsgEnt.isChecked(), sal, ent);
        Ajustes.guardarMensajeWaCorte(this, chkMsgCor.isChecked(), txtMsgCor.getText().toString().trim());
        Ajustes.guardarAgendaWa(this, txtAgendaWa.getText().toString());
        Ajustes.guardarMensajeWaEsperar(this, chkMsgEsperar.isChecked());
        boolean algo = chkMsgSal.isChecked() || chkMsgEnt.isChecked() || chkMsgCor.isChecked();
        estadoMsgWa.setText(algo ? "Guardado. Así saldría un mensaje de salientes: «" + MensajeWa.armar(sal, "Ana", false) + "»" : "Guardado. Aria no escribe mensajes.");
    }

    private void guardarEntrantes() {
        boolean activo = chkEntrantes.isChecked();
        Ajustes.guardarEntrantes(this, activo, listaEntrantes.getText().toString(), chkEntCualquiera.isChecked(),
                parseIntUi(timbresEntrantes, Entrantes.TIMBRES_DEFECTO, 1, Entrantes.TIMBRES_MAX),
                parseIntUi(maxDiaEntrantes, Entrantes.MAX_DIA_DEFECTO, 1, Entrantes.MAX_DIA_TOPE));
        boolean wa = chkEntWa.isChecked();
        Ajustes.guardarEntrantesWhatsapp(this, wa);
        ordenServicio(activo ? "guardia" : "guardia_off");
        if (activo && wa && !NotificacionesWa.permitir(this)) ordenServicio("acceso_notificaciones");
        pintarEntrantes();
    }

    // ---- Prompts guardados (Worker) ----
    private TextView lblPrompts;
    private final List<Prompts.Item> promptsLista = new ArrayList<>();
    private String promptActivo = "";    // id del ★ de salientes
    private String promptEntrante = "";   // id del ★ de entrantes
    private String promptElegidoId = "";
    private EditText promptEditor;

    private void botonEnFila(LinearLayout fila, String etiqueta, View.OnClickListener accion) {
        Button b = botonTenue(fila, etiqueta, accion);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.setMargins(dp(3), dp(6), dp(3), 0);
        b.setLayoutParams(lp);
    }

    private Prompts.Item promptElegido() {
        for (Prompts.Item p : promptsLista) if (p.id.equals(promptElegidoId)) return p;
        return null;
    }

    private void pintarPrompts(String aviso) {
        Prompts.Item e = promptElegido();
        StringBuilder sb = new StringBuilder();
        if (promptsLista.isEmpty()) sb.append("Aún no hay prompts guardados.");
        else {
            sb.append(promptsLista.size()).append(" guardados. Elegido: ").append(e == null ? "ninguno" : e.nombre);
            sb.append("\n★ Salientes: ").append(nombreDePrompt(promptActivo));
            sb.append("\n★ Entrantes: ").append(promptEntrante.isEmpty() ? "ninguno (usa el de salientes)" : nombreDePrompt(promptEntrante));
        }
        if (aviso != null && !aviso.isEmpty()) sb.append("\n").append(aviso);
        lblPrompts.setText(sb.toString());
    }

    private String nombreDePrompt(String id) {
        for (Prompts.Item p : promptsLista) if (p.id.equals(id)) return p.nombre;
        return "ninguno";
    }

    /** Trae la lista del Worker (hilo aparte) y la pinta. */
    private void refrescarPrompts(String avisoOk) {
        final String url = Ajustes.worker(this), secreto = Tokens.secreto(this);
        new Thread(() -> {
            Prompts.Lista l = Prompts.listar(url, secreto);
            runOnUiThread(() -> {
                if (!l.ok) { pintarPrompts("⚠ " + Prompts.explicar(l.error)); return; }
                promptsLista.clear();
                promptsLista.addAll(l.items);
                promptActivo = l.activo;
                promptEntrante = l.entrante;
                if (promptElegido() == null) promptElegidoId = l.activo;
                pintarPrompts(avisoOk);
            });
        }, "prompts-lista").start();
    }

    private void elegirPrompt() {
        if (promptsLista.isEmpty()) { pintarPrompts("Guarda primero uno con «Guardar este»."); return; }
        String[] nombres = new String[promptsLista.size()];
        for (int i = 0; i < nombres.length; i++) {
            Prompts.Item p = promptsLista.get(i);
            nombres[i] = (p.id.equals(promptActivo) ? "★S " : "") + (p.id.equals(promptEntrante) ? "★E " : "") + p.nombre;
        }
        new AlertDialog.Builder(this).setTitle("Prompts guardados").setItems(nombres, (d, i) -> {
            Prompts.Item p = promptsLista.get(i);
            promptElegidoId = p.id;
            promptEditor.setText(p.texto); // queda en el cuadro de abajo para editarlo
            pintarPrompts("Cargado en el cuadro del prompt.");
        }).setNegativeButton("Cancelar", null).show();
    }

    /** Desde «Campaña»: carga uno de los guardados en el prompt de la campaña. */
    private void elegirPromptParaCampana() {
        if (promptsLista.isEmpty()) { resumenCampana.setText("Aún no hay prompts guardados: créalos en Ajustes › Prompts de Aria."); return; }
        String[] nombres = new String[promptsLista.size()];
        for (int i = 0; i < nombres.length; i++) nombres[i] = promptsLista.get(i).nombre;
        new AlertDialog.Builder(this).setTitle("Prompt para la campaña").setItems(nombres, (d, i) ->
                promptCampana.setText(promptsLista.get(i).texto)).setNegativeButton("Cancelar", null).show();
    }

    /** Marca (o, si ya era el favorito, desmarca) el prompt elegido como ★ de salientes o de entrantes. */
    private void marcarPromptFavorito(boolean entrante) {
        Prompts.Item e = promptElegido();
        if (e == null) { pintarPrompts("Primero elige uno con «Elegir…»."); return; }
        final String url = Ajustes.worker(this), secreto = Tokens.secreto(this);
        final boolean yaEs = e.id.equals(entrante ? promptEntrante : promptActivo);
        final String de = entrante ? "entrantes" : "salientes";
        new Thread(() -> {
            String err = Prompts.activar(url, secreto, yaEs ? "" : e.id, entrante);
            runOnUiThread(() -> {
                if (!err.isEmpty()) { pintarPrompts("⚠ " + Prompts.explicar(err)); return; }
                refrescarPrompts(yaEs ? "Ya no hay ★ de " + de + "." : "«" + e.nombre + "» es ahora el ★ de " + de + ".");
            });
        }, "prompts-activo").start();
    }

    private void guardarPromptActual() {
        final String texto = promptEditor.getText().toString().trim();
        if (texto.isEmpty()) { pintarPrompts("Escribe antes el prompt en el cuadro de abajo."); return; }
        if (texto.length() > Campana.TAREA_MAX) { pintarPrompts("El prompt pasa de " + Campana.TAREA_MAX + " caracteres."); return; }
        EditText nombre = new EditText(this);
        nombre.setSingleLine(true);
        nombre.setHint("Nombre (ej. Cobranza amable)");
        Prompts.Item e = promptElegido();
        if (e != null) nombre.setText(e.nombre);
        new AlertDialog.Builder(this).setTitle("Guardar prompt").setMessage("Si el nombre ya existe, se reemplaza su texto.").setView(nombre)
                .setPositiveButton("Guardar", (d, w) -> {
                    String n = nombre.getText().toString().trim();
                    String id = Prompts.idDeNombre(n);
                    if (id.isEmpty() || n.length() > Prompts.NOMBRE_MAX) { pintarPrompts("⚠ " + Prompts.explicar("nombre_invalido")); return; }
                    final String url = Ajustes.worker(this), secreto = Tokens.secreto(this);
                    new Thread(() -> {
                        String err = Prompts.guardar(url, secreto, id, n, texto);
                        runOnUiThread(() -> {
                            if (!err.isEmpty()) { pintarPrompts("⚠ " + Prompts.explicar(err)); return; }
                            promptElegidoId = id;
                            refrescarPrompts("Guardado «" + n + "».");
                        });
                    }, "prompts-guardar").start();
                }).setNegativeButton("Cancelar", null).show();
    }

    private void borrarPromptElegido() {
        Prompts.Item e = promptElegido();
        if (e == null) { pintarPrompts("Primero elige uno con «Elegir…»."); return; }
        new AlertDialog.Builder(this).setTitle("¿Borrar «" + e.nombre + "»?").setMessage("Se borra del Worker; no se puede deshacer.")
                .setPositiveButton("Borrar", (d, w) -> {
                    final String url = Ajustes.worker(this), secreto = Tokens.secreto(this);
                    new Thread(() -> {
                        String err = Prompts.borrar(url, secreto, e.id);
                        runOnUiThread(() -> {
                            if (!err.isEmpty()) { pintarPrompts("⚠ " + Prompts.explicar(err)); return; }
                            promptElegidoId = "";
                            refrescarPrompts("Borrado «" + e.nombre + "».");
                        });
                    }, "prompts-borrar").start();
                }).setNegativeButton("Cancelar", null).show();
    }

    private LinearLayout filaHorizontal(LinearLayout padre) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.HORIZONTAL);
        padre.addView(f, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return f;
    }

    private LinearLayout colEnFila(LinearLayout fila, int peso) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, peso);
        lp.leftMargin = dp(6);
        fila.addView(col, lp);
        return col;
    }

    private TextView texto(LinearLayout padre, String contenido, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(contenido);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setLineSpacing(0, 1.15f);
        v.setPadding(0, dp(4), 0, dp(4));
        padre.addView(v);
        return v;
    }

    private EditText campo(LinearLayout padre, String etiqueta, String porDefecto, int tipo) {
        texto(padre, etiqueta, 12, SUAVE);
        EditText e = new EditText(this);
        e.setText(porDefecto);
        e.setInputType(tipo);
        e.setTextColor(TEXTO);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable fondo = new GradientDrawable();
        fondo.setColor(0xFF12131A);
        fondo.setCornerRadius(dp(10));
        fondo.setStroke(dp(1), 0xFF333646);
        e.setBackground(fondo);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(6);
        padre.addView(e, lp);
        return e;
    }

    private EditText campoEnFila(LinearLayout fila, String etiqueta, String porDefecto, int tipo, int peso) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, peso);
        fila.addView(col, lp);
        return campo(col, etiqueta, porDefecto, tipo);
    }

    private Button boton(LinearLayout padre, String etiqueta, int color, View.OnClickListener accion) {
        Button b = new Button(this);
        b.setText(etiqueta);
        b.setAllCaps(false);
        b.setTextColor(color == TARJETA_BOTON ? TEXTO : 0xFF0E0F14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable fondo = new GradientDrawable();
        fondo.setColor(color);
        fondo.setCornerRadius(dp(14));
        b.setBackground(fondo);
        b.setOnClickListener(accion);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(10);
        padre.addView(b, lp);
        return b;
    }

    private Button botonTenue(LinearLayout padre, String etiqueta, View.OnClickListener accion) {
        Button b = new Button(this);
        b.setText(etiqueta);
        b.setAllCaps(false);
        b.setTextColor(TEXTO);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setGravity(Gravity.CENTER);
        GradientDrawable fondo = new GradientDrawable();
        fondo.setColor(Color.TRANSPARENT);
        fondo.setCornerRadius(dp(12));
        fondo.setStroke(dp(1), 0xFF3A3D4C);
        b.setBackground(fondo);
        b.setPadding(dp(8), 0, dp(8), 0);
        b.setOnClickListener(accion);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        lp.topMargin = dp(8);
        padre.addView(b, lp);
        return b;
    }

    private String valor(EditText e, String porDefecto) {
        String s = e.getText().toString().trim();
        return s.isEmpty() ? porDefecto : s;
    }

    /** v7.3: lee un entero del EditText con clamp a [min, max]; input vacío o malformado cae al default. */
    private int parseIntUi(EditText e, int def, int min, int max) {
        if (e == null) return def;
        try {
            int v = Integer.parseInt(e.getText().toString().trim());
            if (v < min) v = min;
            if (v > max) v = max;
            return v;
        } catch (Exception ex) {
            return def;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
