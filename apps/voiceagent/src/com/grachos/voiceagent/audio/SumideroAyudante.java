// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent.audio;

import android.media.AudioDeviceInfo;

/** Subida a la llamada (la voz de Aria, 24 kHz mono) enviada al ayudante sin root. */
public final class SumideroAyudante implements SumideroAudio {
    private final ConexionAyudante con;
    private boolean suelta;

    public SumideroAyudante(ConexionAyudante con) { this.con = con; }

    @Override public int getState() { return con != null && con.viva() ? ESTADO_LISTO : 0; }
    @Override public void play() { /* la pista ya suena desde que el ayudante se conectó */ }
    @Override public int write(byte[] b, int off, int len) { return con.escribir(b, off, len); }
    @Override public AudioDeviceInfo getDispositivoRuta() { return null; }
    @Override public void pause() { }
    @Override public void flush() { con.vaciar(); }
    @Override public void stop() { liberar(); }
    @Override public void release() { liberar(); }

    private synchronized void liberar() {
        if (suelta) return;
        suelta = true;
        ConexionAyudante.soltar(con);
    }
}
