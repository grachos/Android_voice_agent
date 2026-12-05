// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent.audio;

import android.media.AudioDeviceInfo;

/** Bajada de la llamada (lo que dice la otra persona, 16 kHz mono) tomada del ayudante sin root. */
public final class FuenteAyudante implements FuenteAudio {
    private final ConexionAyudante con;
    private boolean suelta;

    public FuenteAyudante(ConexionAyudante con) { this.con = con; }

    @Override public int getState() { return con != null && con.viva() ? ESTADO_LISTO : 0; }
    @Override public void startRecording() { /* el ayudante ya graba desde que se conectó */ }
    @Override public int read(byte[] b, int off, int len) { return con.leer(b, off, len); }
    @Override public int getAudioSessionId() { return 0; }
    @Override public boolean isClientSilenced() { return false; }
    @Override public AudioDeviceInfo getDispositivoRuta() { return null; }
    @Override public void stop() { liberar(); }
    @Override public void release() { liberar(); }

    private synchronized void liberar() {
        if (suelta) return;
        suelta = true;
        ConexionAyudante.soltar(con);
    }
}
