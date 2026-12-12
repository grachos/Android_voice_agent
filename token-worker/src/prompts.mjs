// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
//
// PROMPTS GUARDADOS: el dueño guarda en el Worker (KV) las tareas que ya tiene pensadas y marca cuál usa el agente.
// El prompt activo se usa como TAREA cuando la app no manda una propia; las reglas fijas de Aria siguen mandando (ver tarea.mjs).
// Rutas (todas con X-Device-Secret, igual que /token; la autenticación la hace index.ts):
//   GET    /prompts              → {ok, activo, prompts:[{id,nombre,texto,actualizado}]}
//   PUT    /prompts/<id>         {nombre, texto}  crea o reemplaza
//   DELETE /prompts/<id>
//   PUT    /prompts-activo       {id, tipo?}  («» = ninguno). tipo «entrante» marca el favorito de las llamadas que Aria contesta;
//                                 sin tipo (o «saliente») marca el de las llamadas que Aria hace.
//   GET /prompts devuelve además `entrante` (el id del favorito de entrantes, «» si no hay).
import { limpiarTarea } from "./tarea.mjs";

export const MAX_PROMPTS = 30;
export const NOMBRE_MAX = 40;
export const MAX_CUERPO_PROMPT = 8192;
const PREFIJO = "prompt:";
const CLAVE_ACTIVO = "prompt-activo";
const CLAVE_ENTRANTE = "prompt-entrante";
const claveDe = (tipo) => (tipo === "entrante" ? CLAVE_ENTRANTE : CLAVE_ACTIVO);
const ID_RE = /^[a-z0-9][a-z0-9-]{0,39}$/;

/** «Cobranza amable» → «cobranza-amable». Vacío si el nombre no tiene letras ni números. */
export function idDeNombre(nombre) {
  return String(nombre ?? "")
    .normalize("NFD").replace(/[̀-ͯ]/g, "")
    .toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "").slice(0, 40).replace(/-+$/g, "");
}

export function limpiarPrompt(cuerpo) {
  if (!cuerpo || typeof cuerpo !== "object" || Array.isArray(cuerpo)) return { ok: false, error: "json_invalido" };
  if (typeof cuerpo.nombre !== "string") return { ok: false, error: "nombre_invalido" };
  // eslint-disable-next-line no-control-regex
  const nombre = cuerpo.nombre.replace(/[\u0000-\u001f\u007f\u2028\u2029]/g, " ").replace(/\s+/g, " ").trim();
  if (!nombre || nombre.length > NOMBRE_MAX) return { ok: false, error: "nombre_invalido" };
  const t = limpiarTarea(cuerpo.texto);
  if (!t.ok) return { ok: false, error: t.error };
  if (!t.texto) return { ok: false, error: "texto_vacio" };
  return { ok: true, nombre, texto: t.texto };
}

async function leerTodos(kv) {
  const lista = await kv.list({ prefix: PREFIJO, limit: MAX_PROMPTS + 5 });
  const salida = [];
  for (const k of lista.keys) {
    const v = await kv.get(k.name, "json");
    if (v && typeof v.texto === "string") salida.push({ id: k.name.slice(PREFIJO.length), nombre: String(v.nombre ?? ""), texto: v.texto, actualizado: String(v.actualizado ?? "") });
  }
  return salida;
}

async function textoDe(kv, clave) {
  const id = await kv.get(clave);
  if (!id || !ID_RE.test(id)) return "";
  const v = await kv.get(PREFIJO + id, "json");
  return v && typeof v.texto === "string" ? v.texto : "";
}

/** Texto del prompt activo (favorito de salientes), o «» si no hay (o si algo falla: el token nunca se bloquea por esto). */
export async function textoActivo(kv) {
  try {
    return await textoDe(kv, CLAVE_ACTIVO);
  } catch {
    return "";
  }
}

/**
 * Prompt para una llamada según su dirección. Entrante: el favorito de entrantes y, si no hay, el de salientes.
 * Devuelve {texto, origen}; origen «entrante», «activa» o «» (sin prompt guardado).
 */
export async function textoParaLlamada(kv, direccion) {
  try {
    if (direccion === "entrante") {
      const t = await textoDe(kv, CLAVE_ENTRANTE);
      if (t) return { texto: t, origen: "entrante" };
    }
    const t = await textoDe(kv, CLAVE_ACTIVO);
    return t ? { texto: t, origen: "activa" } : { texto: "", origen: "" };
  } catch {
    return { texto: "", origen: "" };
  }
}

/**
 * Atiende una ruta de prompts. `texto` es el cuerpo ya leído. Devuelve {status, cuerpo}, o null si la ruta/método no es de aquí
 * (index.ts responde 404 igual que para cualquier ruta que no existe).
 */
export async function manejar(metodo, ruta, texto, kv, ahoraIso) {
  const bien = (cuerpo = {}) => ({ status: 200, cuerpo: { ok: true, ...cuerpo } });
  const mal = (status, error) => ({ status, cuerpo: { ok: false, error } });
  const parse = () => {
    if (texto.length > MAX_CUERPO_PROMPT) return { error: "cuerpo_grande" };
    try { return { valor: JSON.parse(texto) }; } catch { return { error: "json_invalido" }; }
  };

  if (ruta === "/prompts" && metodo === "GET") {
    const prompts = (await leerTodos(kv)).sort((a, b) => a.nombre.localeCompare(b.nombre, "es"));
    const activo = (await kv.get(CLAVE_ACTIVO)) ?? "";
    const entrante = (await kv.get(CLAVE_ENTRANTE)) ?? "";
    return bien({
      activo: prompts.some((p) => p.id === activo) ? activo : "",
      entrante: prompts.some((p) => p.id === entrante) ? entrante : "",
      prompts,
    });
  }
  if (ruta === "/prompts-activo" && metodo === "PUT") {
    const p = parse();
    if (p.error) return mal(400, p.error);
    const id = p.valor && typeof p.valor.id === "string" ? p.valor.id : null;
    if (id === null) return mal(400, "id_invalido");
    const tipo = p.valor.tipo === "entrante" ? "entrante" : "saliente";
    const clave = claveDe(tipo);
    if (id === "") { await kv.delete(clave); return bien({ activo: "", tipo }); }
    if (!ID_RE.test(id)) return mal(400, "id_invalido");
    if (!(await kv.get(PREFIJO + id))) return mal(404, "no_hay_prompt");
    await kv.put(clave, id);
    return bien({ activo: id, tipo });
  }
  const m = /^\/prompts\/([^/]+)$/.exec(ruta);
  if (m) {
    const id = m[1];
    if (!ID_RE.test(id)) return mal(400, "id_invalido");
    if (metodo === "PUT") {
      const p = parse();
      if (p.error) return mal(400, p.error);
      const l = limpiarPrompt(p.valor);
      if (!l.ok) return mal(400, l.error);
      const existe = await kv.get(PREFIJO + id);
      if (!existe && (await leerTodos(kv)).length >= MAX_PROMPTS) return mal(409, "demasiados_prompts");
      await kv.put(PREFIJO + id, JSON.stringify({ nombre: l.nombre, texto: l.texto, actualizado: ahoraIso }));
      return bien({ id });
    }
    if (metodo === "DELETE") {
      await kv.delete(PREFIJO + id);
      if ((await kv.get(CLAVE_ACTIVO)) === id) await kv.delete(CLAVE_ACTIVO);
      if ((await kv.get(CLAVE_ENTRANTE)) === id) await kv.delete(CLAVE_ENTRANTE);
      return bien({ id });
    }
  }
  return null;
}
