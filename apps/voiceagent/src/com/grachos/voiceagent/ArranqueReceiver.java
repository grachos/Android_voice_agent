// SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Al terminar de arrancar el celular: vuelve a encender la Depuración inalámbrica (ver Depuracion). */
public class ArranqueReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Depuracion.encender(ctx);
            PantallaActiva.aplicar(ctx); // los wake locks no sobreviven al reinicio: si aún queda tiempo, se vuelve a tomar
        }
    }
}
