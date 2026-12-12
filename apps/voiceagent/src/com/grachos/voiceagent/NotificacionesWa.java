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
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.ContactsContract;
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
    /** Un aviso de WhatsApp con respuesta rápida (llamada perdida «Enviar mensaje», o un mensaje «Responder»): sirve para escribir sin abrir WhatsApp. */
    private static final class Rapida {
        final String clave, paquete, titulo;
        final PendingIntent pi;
        final android.app.RemoteInput entrada;
        final long t = System.currentTimeMillis();
        Rapida(String clave, String paquete, String titulo, PendingIntent pi, android.app.RemoteInput entrada) {
            this.clave = clave; this.paquete = paquete; this.titulo = titulo; this.pi = pi; this.entrada = entrada;
        }
    }
    private static final java.util.List<Rapida> rapidas = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final long CADUCA_RAPIDA_MS = 30L * 60 * 1000;

    private static void guardarRapida(StatusBarNotification sbn, Notification n, String paquete) {
        if (n.actions == null || n.extras == null) return;
        String titulo = Entrantes.llamanteDeTitulo(n.extras.getCharSequence(Notification.EXTRA_TITLE));
        if (titulo.isEmpty()) return;
        for (Notification.Action a : n.actions) {
            if (a == null || a.actionIntent == null || a.getRemoteInputs() == null) continue;
            for (android.app.RemoteInput ri : a.getRemoteInputs()) {
                if (ri == null || !ri.getAllowFreeFormInput()) continue;
                long ahora = System.currentTimeMillis();
                for (Rapida r : rapidas) if (ahora - r.t > CADUCA_RAPIDA_MS || (r.paquete.equals(paquete) && r.titulo.equals(titulo))) rapidas.remove(r);
                rapidas.add(new Rapida(sbn.getKey(), paquete, titulo, a.actionIntent, ri));
                return;
            }
        }
    }

    private static Rapida buscarRapida(String paquete, String nombre, long desdeMs) {
        for (Rapida r : rapidas)
            if (r.paquete.equals(paquete) && r.t >= desdeMs && MensajeWa.coincideNombre(nombre, r.titulo) == 2) return r;
        return null;
    }

    /** ¿Hay un aviso (posterior a desdeMs) de ese contacto con respuesta rápida? */
    static boolean hayRapida(String paquete, String nombre, long desdeMs) { return buscarRapida(paquete, nombre, desdeMs) != null; }

    /**
     * Escribe `texto` en el chat de ese contacto por la respuesta rápida de su aviso: WhatsApp lo envía solo, sin abrir pantallas,
     * así que sirve con el celular bloqueado. false si no hay aviso o ya no sirve.
     */
    static boolean responderRapido(Context ctx, String paquete, String nombre, String texto, long desdeMs) {
        Rapida r = buscarRapida(paquete, nombre, desdeMs);
        if (r == null) return false;
        try {
            android.content.Intent i = new android.content.Intent();
            Bundle b = new Bundle();
            b.putCharSequence(r.entrada.getResultKey(), texto);
            android.app.RemoteInput.addResultsToIntent(new android.app.RemoteInput[]{r.entrada}, i, b);
            android.app.RemoteInput.setResultsSource(i, android.app.RemoteInput.SOURCE_FREE_FORM_INPUT);
            r.pi.send(ctx, 0, i);
            rapidas.remove(r);
            return true;
        } catch (PendingIntent.CanceledException ex) {
            Bitacora.log("WhatsApp: la respuesta rápida de ese aviso ya no sirve.");
            rapidas.remove(r);
            return false;
        } catch (RuntimeException ex) {
            Bitacora.log("WhatsApp: no pude usar la respuesta rápida (" + ex.getClass().getSimpleName() + ").");
            return false;
        }
    }

    private static volatile long tUltimaLlamadaMs; // última vez que se vio o se quitó un aviso de llamada (para el diagnóstico de avisos posteriores)
    private static volatile long tPuestaEnCurso, tQuitadaEnCurso; // cuándo se puso / quitó la notificación de la llamada en curso

    /** Antes de contestar o marcar: olvida lo de la llamada anterior. */
    static void reiniciarEnCurso() { tPuestaEnCurso = 0; tQuitadaEnCurso = 0; }

    /** ¿WhatsApp ya puso la notificación de llamada EN CURSO (solo «Colgar») y no se ha quitado? Es que la llamada se contestó. */
    static boolean enCursoPuesta() { return tPuestaEnCurso > 0 && tPuestaEnCurso > tQuitadaEnCurso; }

    /** ¿Se quitó la notificación de la llamada en curso (y no volvió a ponerse en 2,5 s)? Señal de que colgaron. */
    static boolean enCursoQuitada() {
        long q = tQuitadaEnCurso;
        return tPuestaEnCurso > 0 && q > tPuestaEnCurso && System.currentTimeMillis() - q >= 2500;
    }

    static boolean conectado() { return conectado; }

    @Override
    public void onListenerConnected() {
        conectado = true;
        Bitacora.log("Acceso a notificaciones conectado (llamadas entrantes de WhatsApp).");
        PantallaActiva.aplicar(this); // si la pantalla activa seguía encendida y el proceso se reinició, la retoma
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
            guardarRapida(sbn, n, paquete);
            boolean categoriaLlamada = Notification.CATEGORY_CALL.equals(n.category);
            // Solo las notificaciones de CATEGORÍA llamada: un mensaje también trae un botón «Responder» (contestar el mensaje) y
            // antes se confundía con una llamada (se vio con «Marcar como leído» / «Silenciar» a su lado).
            if (!categoriaLlamada) {
                // Diagnóstico: avisos que WhatsApp publica justo después de una llamada (¿«llamada perdida» con respuesta rápida?).
                // Solo categoría y NOMBRES de botones; nunca el texto del aviso ni quién es.
                if (System.currentTimeMillis() - tUltimaLlamadaMs < 5 * 60_000L) {
                    StringBuilder det = new StringBuilder();
                    if (n.actions != null) for (Notification.Action a : n.actions) {
                        if (a == null || a.title == null) continue;
                        det.append('«').append(a.title).append('»');
                        if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) det.append("(respuesta rápida)");
                        det.append(' ');
                    }
                    Bitacora.log("WhatsApp (diagnóstico, aviso tras una llamada): categoría=" + n.category + ", botones: "
                            + (det.length() == 0 ? "(ninguno)" : det.toString().trim()) + (sbn.isOngoing() ? ", en curso" : "") + ".");
                }
                return;
            }
            tUltimaLlamadaMs = System.currentTimeMillis();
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
                if (colgar != null) { colgarLlamada = colgar; claveEnCurso = sbn.getKey(); tPuestaEnCurso = System.currentTimeMillis(); }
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
            String telefono = telefonoDe(this, e, titulo);
            if (!LlamadaService.quiereEntranteWa(this, titulo, telefono)) return;
            LlamadaService.alEntranteWa(this, titulo, telefono, paquete);
        } catch (RuntimeException ex) {
            Bitacora.log("Notificación de WhatsApp: no pude leerla (" + ex.getClass().getSimpleName() + ").");
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        try {
            if (sbn != null) for (Rapida r : rapidas) if (r.clave.equals(sbn.getKey())) rapidas.remove(r);
            if (sbn != null && (sbn.getKey().equals(claveLlamada) || sbn.getKey().equals(claveEnCurso))) tUltimaLlamadaMs = System.currentTimeMillis();
            if (sbn != null && sbn.getKey().equals(claveEnCurso)) {
                claveEnCurso = ""; colgarLlamada = null; tQuitadaEnCurso = System.currentTimeMillis();
                Bitacora.log("WhatsApp: se quitó la notificación de la llamada en curso.");
            }
            if (sbn != null && sbn.getKey().equals(claveLlamada)) {
                claveLlamada = "";
                responder = null;
                LlamadaService.alQuitarseEntranteWa();
            }
        } catch (RuntimeException ignorado) { /* nada que hacer */ }
    }

    /**
     * Número de quien llama: el título si ya es un número; si es un nombre, el teléfono que trae la notificación (personas «tel:») o,
     * con el permiso de Contactos (se da con configurar_app), el único número que tenga ese contacto. «» si no se puede saber.
     */
    private static String telefonoDe(Context ctx, Bundle e, String titulo) {
        String d = MensajeWa.numeroDeTitulo(titulo);
        if (!d.isEmpty()) return d;
        try {
            java.util.ArrayList<android.app.Person> ps = e == null ? null : e.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, android.app.Person.class);
            if (ps != null) for (android.app.Person p : ps) {
                String u = p == null ? null : p.getUri();
                if (u != null && u.startsWith("tel:")) { String x = MensajeWa.numeroDeTitulo(u.substring(4).replace("%20", " ")); if (!x.isEmpty()) return x; }
            }
        } catch (RuntimeException ignorado) { /* sin personas: se sigue por Contactos */ }
        if (titulo == null || titulo.isEmpty()) return "";
        // ¿Algún campo del aviso trae un número? (solo se anotan los NOMBRES de los campos, nunca su contenido)
        if (e != null) {
            java.util.regex.Pattern tel = java.util.regex.Pattern.compile("\\+?\\d[\\d\\s\\-().]{6,18}\\d");
            StringBuilder claves = new StringBuilder();
            for (String k : e.keySet()) {
                claves.append(k.replace("android.", "")).append(' ');
                if (k.equals(Notification.EXTRA_TITLE)) continue;
                Object v = e.get(k);
                if (!(v instanceof CharSequence)) continue;
                java.util.regex.Matcher m = tel.matcher((CharSequence) v);
                while (m.find()) {
                    String x = MensajeWa.numeroDeTitulo(m.group());
                    if (!x.isEmpty()) { Bitacora.log("WhatsApp: el aviso trae el número en el campo «" + k.replace("android.", "") + "»."); return x; }
                }
            }
            Bitacora.log("WhatsApp: el aviso de la llamada no trae un número (campos: " + claves.toString().trim() + ").");
        }
        String deAgenda = MensajeWa.buscarEnAgenda(Ajustes.agendaWa(ctx), titulo);
        if (!deAgenda.isEmpty()) { Bitacora.log("WhatsApp: el número de «" + titulo + "» sale de tu agenda en Ajustes › WhatsApp."); return deAgenda; }
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            Bitacora.log("WhatsApp: no sé el número de «" + titulo + "» (falta el permiso de Contactos: corre configurar_app); no podré escribirle.");
            return "";
        }
        // Se leen los contactos con teléfono y se comparan los nombres sin tildes ni mayúsculas; si no hay uno igual, se acepta uno
        // que contenga al otro («Graziany» / «Graziany Gómez») solo si en total sale UN número.
        java.util.Map<String, String> iguales = new java.util.LinkedHashMap<>(), parecidos = new java.util.LinkedHashMap<>();
        int revisados = 0;
        try (Cursor c = ctx.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                revisados++;
                String n = c.getString(1) == null ? "" : c.getString(1).replaceAll("[^0-9]", "");
                if (n.length() < 8) continue;
                int k = MensajeWa.coincideNombre(titulo, c.getString(0));
                String clave = n.length() > 10 ? n.substring(n.length() - 10) : n;
                if (k == 2) iguales.put(clave, n);
                else if (k == 1) parecidos.put(clave, n);
            }
        } catch (RuntimeException ex) {
            Bitacora.log("WhatsApp: no pude leer Contactos (" + ex.getClass().getSimpleName() + ").");
            return "";
        }
        java.util.Map<String, String> unicos = iguales.isEmpty() ? parecidos : iguales;
        if (unicos.size() == 1) {
            if (iguales.isEmpty()) Bitacora.log("WhatsApp: «" + titulo + "» no está igual en Contactos; uso el único contacto de nombre parecido.");
            return unicos.values().iterator().next();
        }
        Bitacora.log("WhatsApp: «" + titulo + "» " + (unicos.isEmpty() ? "no está en Contactos (revisé " + revisados + " números)" : "tiene varios números en Contactos")
                + "; no podré escribirle.");
        return "";
    }

    /** Toca el botón «Contestar» de la notificación de la llamada que suena. @return false si no hay botón o no se pudo enviar. */
    static boolean contestar(Context ctx) {
        PendingIntent p = responder;
        if (p == null) return false;
        try {
            Bitacora.log("WhatsApp: el botón de contestar es " + (p.isActivity() ? "una pantalla (activity)" : p.isBroadcast() ? "un aviso interno (broadcast)"
                    : p.isService() || p.isForegroundService() ? "un servicio" : "de otro tipo") + ".");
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
