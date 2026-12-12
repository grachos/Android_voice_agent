// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Prompts guardados en el Worker (KV): lista, guarda, borra y marca cuál usa el agente. Misma autenticación que /token
 * (X-Device-Secret) y mismas reglas que token-worker/src/prompts.mjs. Todo es de red: llamar solo desde un hilo aparte.
 */
final class Prompts {
    static final int NOMBRE_MAX = 40;

    static final class Item {
        final String id, nombre, texto;

        Item(String id, String nombre, String texto) {
            this.id = id;
            this.nombre = nombre;
            this.texto = texto;
        }
    }

    static final class Lista {
        final boolean ok;
        final String error;
        final String activo;   // favorito ★ de las llamadas que Aria hace
        final String entrante; // favorito ★ de las llamadas que Aria contesta
        final List<Item> items;

        Lista(boolean ok, String error, String activo, List<Item> items) {
            this(ok, error, activo, "", items);
        }

        Lista(boolean ok, String error, String activo, String entrante, List<Item> items) {
            this.ok = ok;
            this.error = error;
            this.activo = activo;
            this.entrante = entrante;
            this.items = items;
        }
    }

    private Prompts() {}

    /** «https://host[:puerto]» del Worker (sin ruta). Vacío si no es https o no se entiende. */
    static String baseDe(String urlWorker) {
        try {
            URI u = URI.create(urlWorker == null ? "" : urlWorker.trim());
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getRawAuthority() == null) return "";
            return "https://" + u.getRawAuthority();
        } catch (Exception e) {
            return "";
        }
    }

    /** «Cobranza amable» → «cobranza-amable» (igual que el Worker). Vacío si no queda ninguna letra o número. */
    static String idDeNombre(String nombre) {
        String s = Normalizer.normalize(nombre == null ? "" : nombre, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        s = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (s.length() > 40) s = s.substring(0, 40);
        return s.replaceAll("-+$", "");
    }

    static Lista listar(String urlWorker, String secreto) {
        Resp r = llamar("GET", "/prompts", urlWorker, secreto, null);
        if (!r.ok) return new Lista(false, r.error, "", new ArrayList<>());
        List<Item> items = new ArrayList<>();
        try {
            JSONArray a = r.json.optJSONArray("prompts");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject p = a.optJSONObject(i);
                String id = p == null ? "" : p.optString("id", "");
                if (!id.isEmpty()) items.add(new Item(id, p.optString("nombre", id), p.optString("texto", "")));
            }
        } catch (Exception e) {
            return new Lista(false, "respuesta_rara", "", new ArrayList<>());
        }
        return new Lista(true, "", r.json.optString("activo", ""), r.json.optString("entrante", ""), items);
    }

    /** @return «» si salió bien; si no, el código de error. */
    static String guardar(String urlWorker, String secreto, String id, String nombre, String texto) {
        try {
            String cuerpo = new JSONObject().put("nombre", nombre).put("texto", texto).toString();
            return llamar("PUT", "/prompts/" + id, urlWorker, secreto, cuerpo).error;
        } catch (Exception e) {
            return "error";
        }
    }

    static String borrar(String urlWorker, String secreto, String id) {
        return llamar("DELETE", "/prompts/" + id, urlWorker, secreto, null).error;
    }

    /** `id` vacío = ningún prompt activo. */
    static String activar(String urlWorker, String secreto, String id) {
        return activar(urlWorker, secreto, id, false);
    }

    /** `entrante` = el favorito de las llamadas que Aria contesta; si no, el de las que hace. */
    static String activar(String urlWorker, String secreto, String id, boolean entrante) {
        try {
            JSONObject j = new JSONObject().put("id", id);
            if (entrante) j.put("tipo", "entrante");
            return llamar("PUT", "/prompts-activo", urlWorker, secreto, j.toString()).error;
        } catch (Exception e) {
            return "error";
        }
    }

    private static final class Resp {
        boolean ok;
        String error = "";
        JSONObject json = new JSONObject();
    }

    private static Resp llamar(String metodo, String ruta, String urlWorker, String secreto, String cuerpo) {
        Resp r = new Resp();
        String base = baseDe(urlWorker);
        if (base.isEmpty()) { r.error = "worker_no_https"; return r; }
        if (secreto == null || secreto.isEmpty()) { r.error = "sin_secreto"; return r; }
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(base + ruta).openConnection();
            con.setRequestMethod(metodo);
            con.setConnectTimeout(6000);
            con.setReadTimeout(8000);
            con.setUseCaches(false);
            con.setRequestProperty("X-Device-Secret", secreto);
            if (cuerpo != null) {
                byte[] b = cuerpo.getBytes("UTF-8");
                con.setDoOutput(true);
                con.setRequestProperty("Content-Type", "application/json");
                con.setFixedLengthStreamingMode(b.length);
                try (OutputStream os = con.getOutputStream()) {
                    os.write(b);
                }
            }
            int http = con.getResponseCode();
            String texto = leer(http >= 400 ? con.getErrorStream() : con.getInputStream());
            try {
                r.json = new JSONObject(texto);
            } catch (Exception e) {
                r.json = new JSONObject();
            }
            r.ok = http == 200 && r.json.optBoolean("ok", false);
            if (!r.ok) {
                r.error = r.json.optString("error", "");
                if (r.error.isEmpty()) r.error = http == 404 ? "worker_sin_prompts" : "http_" + http; // 404: Worker viejo, sin esta función
            }
        } catch (Exception e) {
            r.ok = false;
            r.error = "sin_conexion";
        } finally {
            if (con != null) con.disconnect();
        }
        return r;
    }

    private static String leer(InputStream in) {
        if (in == null) return "";
        try (InputStream i = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[2048];
            int n;
            while ((n = i.read(b)) > 0 && o.size() < 262_144) o.write(b, 0, n);
            return o.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** Frase para la persona a partir del código de error. */
    static String explicar(String error) {
        switch (error) {
            case "worker_no_https": return "Falta la URL https del Worker (Ajustes › Token).";
            case "sin_secreto": return "No hay secreto del dispositivo: corre configurar_app.";
            case "sin_conexion": return "No pude conectar con el Worker (¿hay internet?).";
            case "no_existe":
            case "worker_sin_prompts": return "Tu Worker es una versión vieja sin prompts: despliégalo de nuevo (npx wrangler deploy).";
            case "kv_no_responde": return "El Worker no pudo leer su almacenamiento; intenta en un momento.";
            case "demasiados_prompts": return "Ya tienes 30 prompts: borra alguno.";
            case "nombre_invalido": return "El nombre debe tener entre 1 y " + NOMBRE_MAX + " caracteres.";
            case "texto_vacio": return "El prompt está vacío.";
            case "tarea_larga": return "El prompt pasa de 1500 caracteres.";
            default: return "Error: " + error;
        }
    }
}
