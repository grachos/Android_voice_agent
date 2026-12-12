// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Prueba de src/prompts.mjs con un KV de mentira (sin Worker ni red).
import { idDeNombre, limpiarPrompt, manejar, textoActivo, textoParaLlamada, MAX_PROMPTS } from "./src/prompts.mjs";
let fallos = 0;
const ok = (c, d) => { console.log(`${c ? "  ✓" : "  ✗ FALLA"} ${d}`); if (!c) fallos++; };
class KV {
  m = new Map();
  async get(k, t) { const v = this.m.get(k); return v === undefined ? null : t === "json" ? JSON.parse(v) : v; }
  async put(k, v) { this.m.set(k, v); }
  async delete(k) { this.m.delete(k); }
  async list({ prefix }) { return { keys: [...this.m.keys()].filter((k) => k.startsWith(prefix)).sort().map((name) => ({ name })) }; }
}
const kv = new KV();
const J = (o) => JSON.stringify(o);
ok(idDeNombre("Cobranza amable") === "cobranza-amable" && idDeNombre("  ¡Atención, Ñandú! ") === "atencion-nandu" && idDeNombre("***") === "", "idDeNombre: minúsculas, sin acentos, guiones");
ok(idDeNombre("a".repeat(60)).length === 40, "idDeNombre: máximo 40");
ok(limpiarPrompt({ nombre: " Hola  mundo ", texto: " dile X " }).nombre === "Hola mundo", "limpiarPrompt compacta el nombre");
ok(limpiarPrompt({ nombre: "", texto: "x" }).error === "nombre_invalido" && limpiarPrompt({ nombre: "a", texto: "" }).error === "texto_vacio" && limpiarPrompt({ nombre: "a", texto: "x".repeat(1501) }).error === "tarea_larga" && limpiarPrompt([]).error === "json_invalido", "limpiarPrompt rechaza lo malo");
let r = await manejar("GET", "/prompts", "", kv, "t");
ok(r.status === 200 && r.cuerpo.prompts.length === 0 && r.cuerpo.activo === "", "lista vacía al inicio");
r = await manejar("PUT", "/prompts/cobranza", J({ nombre: "Cobranza", texto: "Recuerda el pago" }), kv, "t1");
ok(r.status === 200 && r.cuerpo.id === "cobranza", "guarda un prompt");
await manejar("PUT", "/prompts/encuesta", J({ nombre: "Encuesta", texto: "Pregunta si está satisfecho" }), kv, "t2");
r = await manejar("GET", "/prompts", "", kv, "t");
ok(r.cuerpo.prompts.map((p) => p.id).join() === "cobranza,encuesta", "lista ordenada por nombre");
ok((await textoActivo(kv)) === "", "sin activo, no hay texto");
r = await manejar("PUT", "/prompts-activo", J({ id: "encuesta" }), kv, "t");
ok(r.status === 200 && (await textoActivo(kv)) === "Pregunta si está satisfecho", "marca el activo y su texto sale");
r = await manejar("PUT", "/prompts-activo", J({ id: "no-hay" }), kv, "t");
ok(r.status === 404 && r.cuerpo.error === "no_hay_prompt", "no deja activar uno que no existe");
r = await manejar("GET", "/prompts", "", kv, "t");
ok(r.cuerpo.activo === "encuesta", "la lista dice cuál es el activo");
await manejar("PUT", "/prompts/encuesta", J({ nombre: "Encuesta", texto: "Nuevo texto" }), kv, "t3");
ok((await textoActivo(kv)) === "Nuevo texto", "editar el activo cambia lo que usa el agente");
await manejar("DELETE", "/prompts/encuesta", "", kv, "t");
ok((await textoActivo(kv)) === "" && (await manejar("GET", "/prompts", "", kv, "t")).cuerpo.activo === "", "borrar el activo lo desmarca");
await manejar("PUT", "/prompts-activo", J({ id: "cobranza" }), kv, "t");
r = await manejar("PUT", "/prompts-activo", J({ id: "" }), kv, "t");
ok(r.status === 200 && (await textoActivo(kv)) === "", "id vacío = ninguno");
ok((await manejar("PUT", "/prompts/Mala_Id", J({ nombre: "a", texto: "b" }), kv, "t")).status === 400, "id inválido es 400");
ok((await manejar("PUT", "/prompts/x", "{no json", kv, "t")).status === 400, "JSON malo es 400");
ok((await manejar("PUT", "/prompts/x", "x".repeat(9000), kv, "t")).cuerpo.error === "cuerpo_grande", "cuerpo enorme se rechaza");
ok((await manejar("POST", "/prompts", "", kv, "t")) === null && (await manejar("GET", "/prompts/x", "", kv, "t")) === null, "métodos no soportados → null (404)");
const kv2 = new KV();
for (let i = 0; i < MAX_PROMPTS; i++) await manejar("PUT", `p${i}`.replace(/^/, "/prompts/"), J({ nombre: `P${i}`, texto: "t" }), kv2, "t");
r = await manejar("PUT", "/prompts/otro", J({ nombre: "Otro", texto: "t" }), kv2, "t");
ok(r.status === 409 && r.cuerpo.error === "demasiados_prompts", `el prompt ${MAX_PROMPTS + 1} se rechaza`);
ok((await manejar("PUT", "/prompts/p0", J({ nombre: "P0", texto: "otro" }), kv2, "t")).status === 200, "pero editar uno existente sí se puede");
// Dos favoritos: salientes (★) y entrantes.
const kv3 = new KV();
await manejar("PUT", "/prompts/saliente-a", J({ nombre: "Saliente A", texto: "texto saliente" }), kv3, "t");
await manejar("PUT", "/prompts/entrante-b", J({ nombre: "Entrante B", texto: "texto entrante" }), kv3, "t");
ok((await textoParaLlamada(kv3, "entrante")).texto === "" && (await textoParaLlamada(kv3, "saliente")).origen === "", "sin favoritos no hay prompt");
await manejar("PUT", "/prompts-activo", J({ id: "saliente-a" }), kv3, "t");
let q = await textoParaLlamada(kv3, "entrante");
ok(q.texto === "texto saliente" && q.origen === "activa", "entrante sin favorito propio cae en el de salientes");
r = await manejar("PUT", "/prompts-activo", J({ id: "entrante-b", tipo: "entrante" }), kv3, "t");
ok(r.status === 200 && r.cuerpo.tipo === "entrante", "marca el favorito de entrantes");
q = await textoParaLlamada(kv3, "entrante");
ok(q.texto === "texto entrante" && q.origen === "entrante", "una llamada entrante usa el favorito de entrantes");
q = await textoParaLlamada(kv3, "saliente");
ok(q.texto === "texto saliente" && q.origen === "activa", "una saliente sigue usando el ★ de salientes");
r = await manejar("GET", "/prompts", "", kv3, "t");
ok(r.cuerpo.activo === "saliente-a" && r.cuerpo.entrante === "entrante-b", "la lista dice los dos favoritos");
ok((await manejar("PUT", "/prompts-activo", J({ id: "no-hay", tipo: "entrante" }), kv3, "t")).status === 404, "no se marca un prompt que no existe");
await manejar("DELETE", "/prompts/entrante-b", "", kv3, "t");
r = await manejar("GET", "/prompts", "", kv3, "t");
ok(r.cuerpo.entrante === "" && (await textoParaLlamada(kv3, "entrante")).origen === "activa", "borrar el favorito de entrantes lo desmarca y vuelve al de salientes");
await manejar("PUT", "/prompts-activo", J({ id: "", tipo: "entrante" }), kv3, "t");
ok((await manejar("GET", "/prompts", "", kv3, "t")).cuerpo.activo === "saliente-a", "desmarcar el de entrantes no toca el de salientes");
const roto = { get: async () => { throw new Error("kv"); } };
ok((await textoActivo(roto)) === "", "si KV falla, textoActivo da «» (el token no se bloquea)");
console.log(fallos ? `\n${fallos} fallan` : "\ntodas pasan");
process.exit(fallos ? 1 : 0);
