// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;
import android.telecom.VideoProfile;

/**
 * InCallService OPCIONAL y NO visual (meta-data android.telecom.IN_CALL_SERVICE_UI = false).
 *
 * El sistema solo liga este servicio si el appop MANAGE_ONGOING_CALLS está concedido (por adb en
 * el cel de pruebas de David). Cuando está ligado sirve para cuatro cosas que la ruta clásica no da
 * bien: empezar la conversación en Call.STATE_ACTIVE real (al contestar, no al empezar a marcar),
 * el tope de timbre (DIALING sin ACTIVE en max_timbre_s → cuelga antes del buzón), poner el altavoz
 * con setAudioRoute(ROUTE_SPEAKER) (salvo con `--es bocina 0`, 2.6: entonces no se toca la ruta y solo se
 * anota la que puso Telecom, y cada cambio) y colgar con Call.disconnect().
 *
 * Sigue la llamada SALIENTE de la app. Con el appop, el sistema también le avisa de las entrantes (o de una en
 * espera): se ignoran, salvo que la persona haya activado «Contestar llamadas entrantes» y quien llama esté permitido
 * (Entrantes.permitido): entonces Aria la atiende (LlamadaService.alEntrante).
 *
 * Si el appop no está concedido, el sistema no liga esto y la app funciona igual que antes por la
 * ruta clásica de LlamadaService (OFFHOOK + altavoz al marcar). LlamadaService.EstadoLlamada
 * (TelephonyCallback) sigue como fusible de colgado independiente aunque esto reporte DISCONNECTED.
 */
public class ServicioEnLlamada extends InCallService {

    // volatile: los escribe el hilo principal (callbacks del sistema) y los lee el hilo de acción (hallazgo 4).
    private static volatile ServicioEnLlamada instancia;
    private static volatile Call llamada;

    static boolean enLlamada() {
        return instancia != null && llamada != null;
    }

    // setAudioRoute está deprecado en API 34 a favor de requestCallEndpointChange, pero sigue
    // siendo el camino directo y funcional para forzar el altavoz; se usa a propósito.
    @SuppressWarnings("deprecation")
    static void rutaAltavoz() {
        ServicioEnLlamada s = instancia;
        if (s != null) {
            try {
                s.setAudioRoute(CallAudioState.ROUTE_SPEAKER);
            } catch (Exception e) {
                Bitacora.log("InCallService: setAudioRoute falló: " + e.getMessage());
            }
        }
    }

    /** 2.6: la ruta de audio que tiene la llamada según Telecom (para la bitácora con bocina 0). */
    static String rutaActual() {
        ServicioEnLlamada s = instancia;
        if (s == null) return "InCallService no ligado";
        try {
            return describir(s.getCallAudioState());
        } catch (Exception e) {
            return "no se pudo leer (" + e.getMessage() + ")";
        }
    }

    private static String describir(CallAudioState a) {
        if (a == null) return "desconocida";
        return CallAudioState.audioRouteToString(a.getRoute())
                + (a.getActiveBluetoothDevice() != null ? " (Bluetooth activo)" : "")
                + (a.isMuted() ? " · silenciada" : "");
    }

    /** La entrante que está sonando y que Aria va a contestar ya la atendió Aria (no la persona)? */
    private static volatile boolean contestamosNosotros;

    /** Contesta la llamada entrante que sigue sonando (la que Aria decidió atender). false si ya no suena o el sistema no deja. */
    static boolean contestarEntrante() {
        Call c = llamada;
        if (c == null || c.getState() != Call.STATE_RINGING) return false;
        contestamosNosotros = true;
        try {
            c.answer(VideoProfile.STATE_AUDIO_ONLY);
            return true;
        } catch (Exception e) {
            contestamosNosotros = false;
            Bitacora.log("InCallService: answer() falló: " + e.getMessage());
            return false;
        }
    }

    /** El número de quien llama, o «» si está oculto o no se lee. */
    private static String numeroDe(Call call) {
        try {
            Call.Details d = call.getDetails();
            android.net.Uri h = d == null ? null : d.getHandle();
            return h == null || h.getSchemeSpecificPart() == null ? "" : h.getSchemeSpecificPart();
        } catch (Exception e) {
            return "";
        }
    }

    static void colgar() {
        Call c = llamada;
        if (c != null) {
            try {
                c.disconnect();
            } catch (Exception e) {
                Bitacora.log("InCallService: disconnect falló: " + e.getMessage());
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instancia = this;
        Bitacora.log("InCallService ligado (appop MANAGE_ONGOING_CALLS concedido).");
    }

    @Override
    public void onDestroy() {
        instancia = null;
        llamada = null;
        Bitacora.log("InCallService desligado.");
        super.onDestroy();
    }

    @Override
    public void onCallAdded(Call call) {
        super.onCallAdded(call);
        if (esEntrante(call)) {
            String quien = numeroDe(call);
            if (call.getState() == Call.STATE_RINGING && LlamadaService.quiereEntrante(getApplicationContext(), quien)) {
                llamada = call;
                contestamosNosotros = false;
                call.registerCallback(callback);
                Bitacora.log("InCallService: llamada entrante" + (quien.isEmpty() ? " de número oculto" : " de " + quien) + "; Aria la va a atender.");
                LlamadaService.alEntrante(getApplicationContext(), quien);
            } else {
                Bitacora.log("InCallService: llamada entrante; no es de la app, la ignoro.");
            }
            return;
        }
        llamada = call;
        call.registerCallback(callback);
        int estado = call.getState();
        Bitacora.log("InCallService: llamada agregada (estado " + nombreEstado(estado) + ").");
        if (estado == Call.STATE_ACTIVE) LlamadaService.alActivaReal();
        else if (estado == Call.STATE_DIALING) LlamadaService.alMarcandoReal();
    }

    @Override
    public void onCallRemoved(Call call) {
        super.onCallRemoved(call);
        if (call != llamada) return; // una entrante ignorada, o una que ya no se sigue
        try {
            call.unregisterCallback(callback);
        } catch (Exception ignorado) {
        }
        llamada = null;
        Bitacora.log("InCallService: llamada quitada.");
        LlamadaService.alColgadaReal("la línea se desconectó (InCallService)");
    }

    /** 2.6: cada cambio de ruta de la llamada que la app sigue queda en la bitácora (p. ej. BLUETOOTH → SPEAKER). */
    @Override
    @SuppressWarnings("deprecation")
    public void onCallAudioStateChanged(CallAudioState audioState) {
        super.onCallAudioStateChanged(audioState);
        if (llamada != null) Bitacora.log("InCallService: ruta de audio → " + describir(audioState) + ".");
    }

    private static boolean esEntrante(Call call) {
        try {
            Call.Details d = call.getDetails();
            return d != null && d.getCallDirection() == Call.Details.DIRECTION_INCOMING;
        } catch (Exception e) {
            return false;
        }
    }

    private final Call.Callback callback = new Call.Callback() {
        @Override
        public void onStateChanged(Call call, int estado) {
            Bitacora.log("InCallService: estado → " + nombreEstado(estado) + ".");
            if (estado == Call.STATE_ACTIVE) {
                if (esEntrante(call) && !contestamosNosotros) {
                    LlamadaService.alContestoOtro(); // la contestó la persona: Aria se hace a un lado
                    return;
                }
                LlamadaService.alActivaReal();
            } else if (estado == Call.STATE_DIALING) {
                LlamadaService.alMarcandoReal(); // marcando o timbrando: arma el tope de timbre
            } else if (estado == Call.STATE_DISCONNECTED) {
                LlamadaService.alColgadaReal("la línea se desconectó (InCallService)");
            }
        }
    };

    private static String nombreEstado(int e) {
        switch (e) {
            case Call.STATE_NEW: return "NEW";
            case Call.STATE_CONNECTING: return "CONNECTING";
            case Call.STATE_DIALING: return "DIALING";
            case Call.STATE_RINGING: return "RINGING";
            case Call.STATE_ACTIVE: return "ACTIVE";
            case Call.STATE_HOLDING: return "HOLDING";
            case Call.STATE_DISCONNECTING: return "DISCONNECTING";
            case Call.STATE_DISCONNECTED: return "DISCONNECTED";
            default: return "estado " + e;
        }
    }
}
