// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Llamadas ENTRANTES de WhatsApp (no pasan por Telecom como llamada normal, así que el InCallService no las ve).
 * Lee SOLO las notificaciones de WhatsApp que son una llamada con botón «Contestar»: guarda ese botón y, cuando
 * Aria decide atender, lo activa. No lee mensajes ni guarda su contenido: de cada notificación de llamada solo usa
 * el título (quién llama) y los nombres de sus botones. Apagado salvo que la persona active «También WhatsApp».
 */
public class NotificacionesWa extends NotificationListenerService {
    private static volatile PendingIntent responder;
    private static volatile String claveLlamada = "";
    private static volatile long tClaveMs;
    private static volatile boolean conectado;
    private static volatile PendingIntent colgarLlamada; // botón «Colgar» de la notificación de la llamada en curso (si WhatsApp lo trae)
    private static volatile String claveEnCurso = "";

    static boolean conectado() { return conectado; }

    @Override
    public void onListenerConnected() {
        conectado = true;
        Bitacora.log("Acceso a notificaciones conectado (llamadas entrantes de WhatsApp).");
    }

    @Override
    public void onListenerDisconnected() {
        conectado = false;
        Bitacora.log("Acceso a notificaciones desconectado.");
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null) return;
            String paquete = sbn.getPackageName();
            if (!Ajustes.WA_NORMAL.equals(paquete) && !Ajustes.WA_BUSINESS.equals(paquete)) return;
            // Se atiende el WhatsApp elegido, o los dos si la persona lo pidió.
            boolean atender = Ajustes.whatsappPaquete(this).equals(paquete) || Ajustes.entrantesAmbosWa(this);
            Notification n = sbn.getNotification();
            if (n == null) return;
            PendingIntent contestar = null, colgar = null;
            StringBuilder botones = new StringBuilder();
            if (n.actions != null) {
                for (Notification.Action a : n.actions) {
                    if (a == null || a.title == null) continue;
                    botones.append('«').append(a.title).append("» ");
                    if (contestar == null && Entrantes.esAccionContestar(a.title)) contestar = a.actionIntent;
                    if (colgar == null && Entrantes.esAccionColgar(a.title)) colgar = a.actionIntent;
                }
            }
            boolean categoriaLlamada = Notification.CATEGORY_CALL.equals(n.category);
            if (!categoriaLlamada && contestar == null) return; // un mensaje o aviso cualquiera de WhatsApp: ni se mira
            Bundle e = n.extras;
            String titulo = e == null ? "" : Entrantes.llamanteDeTitulo(e.getCharSequence(Notification.EXTRA_TITLE));
            // Diagnóstico: solo de notificaciones de llamada. Sin el texto del cuerpo.
            Bitacora.log("WhatsApp (notificación de llamada): categoría=" + n.category + ", de «" + titulo + "», botones: "
                    + (botones.length() == 0 ? "(ninguno)" : botones) + (n.fullScreenIntent != null ? ", pantalla completa" : ""));
            if (!atender) {
                Bitacora.log("WhatsApp: ignoro la llamada de " + (Ajustes.WA_BUSINESS.equals(paquete) ? "WhatsApp Business" : "WhatsApp")
                        + " porque en Ajustes › WhatsApp elegiste el otro (marca «contestar de los dos» si quieres los dos).");
                return;
            }
            if (contestar == null) { // la notificación de la llamada en curso (solo «Colgar»): se guarda para poder colgar sin cerrar WhatsApp
                if (colgar != null) { colgarLlamada = colgar; claveEnCurso = sbn.getKey(); }
                return;
            }
            if (!Ajustes.entrantesWhatsapp(this) || !Ajustes.entrantesActivo(this)) return; // contestar solo si la persona lo activó
            long ahora = System.currentTimeMillis();
            // WhatsApp reemite la misma notificación mientras suena (se queda con el botón más nuevo), pero Business no siempre la borra
            // al terminar: una llamada NUEVA llega con la misma clave. Por eso solo cuenta como repetida si es de hace menos de 15 s
            // (antes eran 90 s y la segunda llamada seguida de Business se perdía).
            boolean repetida = sbn.getKey().equals(claveLlamada) && ahora - tClaveMs < 15_000;
            responder = contestar;
            if (repetida) { Bitacora.log("WhatsApp: la notificación de la llamada se actualizó (misma llamada); sigo con ella."); return; }
            claveLlamada = sbn.getKey();
            tClaveMs = ahora;
            if (!LlamadaService.quiereEntranteWa(this, titulo)) return;
            LlamadaService.alEntranteWa(this, titulo, paquete);
        } catch (RuntimeException ex) {
            Bitacora.log("Notificación de WhatsApp: no pude leerla (" + ex.getClass().getSimpleName() + ").");
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        try {
            if (sbn != null && sbn.getKey().equals(claveEnCurso)) { claveEnCurso = ""; colgarLlamada = null; }
            if (sbn != null && sbn.getKey().equals(claveLlamada)) {
                claveLlamada = "";
                responder = null;
                LlamadaService.alQuitarseEntranteWa();
            }
        } catch (RuntimeException ignorado) { /* nada que hacer */ }
    }

    /** Toca el botón «Contestar» de la notificación de la llamada que suena. @return false si no hay botón o no se pudo enviar. */
    static boolean contestar(Context ctx) {
        PendingIntent p = responder;
        if (p == null) return false;
        try {
            Bundle opciones = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle();
            p.send(ctx, 0, null, null, null, null, opciones);
            return true;
        } catch (PendingIntent.CanceledException ex) {
            Bitacora.log("WhatsApp: el botón «Contestar» ya no sirve (la llamada terminó).");
            return false;
        } catch (RuntimeException ex) {
            Bitacora.log("WhatsApp: no pude tocar «Contestar» (" + ex.getClass().getSimpleName() + ").");
            return false;
        }
    }

    /** Toca «Colgar» en la notificación de la llamada en curso. @return false si no hay botón o no se pudo enviar. */
    static boolean colgar(Context ctx) {
        PendingIntent p = colgarLlamada;
        if (p == null) return false;
        try {
            Bundle opciones = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle();
            p.send(ctx, 0, null, null, null, null, opciones);
            return true;
        } catch (PendingIntent.CanceledException ex) {
            return false;
        } catch (RuntimeException ex) {
            Bitacora.log("WhatsApp: no pude tocar «Colgar» (" + ex.getClass().getSimpleName() + ").");
            return false;
        }
    }

    // ---- Dar el permiso de acceso a notificaciones sin ir a Ajustes (usa WRITE_SECURE_SETTINGS, que concede configurar_app) ----

    private static final String CLAVE = "enabled_notification_listeners";

    static ComponentName componente(Context ctx) { return new ComponentName(ctx, NotificacionesWa.class); }

    /** Pregunta al sistema (no al texto del ajuste, que Samsung y otros reescriben): ¿tiene la app el acceso a notificaciones? */
    static boolean permitido(Context ctx) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        return nm != null && nm.isNotificationListenerAccessGranted(componente(ctx));
    }

    /** Orden de ADB que concede el acceso sin pasar por Ajustes (el sistema sí la acepta; escribir el ajuste a mano a veces no). */
    static String ordenAdb(Context ctx) {
        return "cmd notification allow_listener " + componente(ctx).flattenToString();
    }

    /** @return true si ya estaba o se concedió ahora. */
    static boolean permitir(Context ctx) {
        try {
            if (permitido(ctx)) return true;
            String lista = Settings.Secure.getString(ctx.getContentResolver(), CLAVE);
            String nuevo = (lista == null || lista.isEmpty() ? "" : lista + ":") + componente(ctx).flattenToString();
            Settings.Secure.putString(ctx.getContentResolver(), CLAVE, nuevo);
            boolean ok = permitido(ctx);
            Bitacora.log("Acceso a notificaciones: " + (ok ? "concedido a la app." : "escribí el permiso pero el sistema aún no lo acepta; lo pido por ADB."));
            return ok;
        } catch (SecurityException e) {
            Bitacora.log("Acceso a notificaciones: falta el permiso especial (corre configurar_app) o dalo en Ajustes › Notificaciones › Acceso.");
            return false;
        }
    }
}
