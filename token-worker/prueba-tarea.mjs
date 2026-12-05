// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Prueba unitaria de src/tarea.mjs (sin Worker ni red).
import assert from "node:assert/strict";
import { conTarea, limpiarTarea, TAREA_MAX } from "./src/tarea.mjs";
let fallos = 0;
const ok = (c, d) => { console.log(`${c ? "  ✓" : "  ✗ FALLA"} ${d}`); if (!c) fallos++; };
ok(limpiarTarea(undefined).texto === "" && limpiarTarea(null).ok, "sin tarea: texto vacío y ok");
ok(limpiarTarea(5).error === "tarea_invalida" && limpiarTarea({}).ok === false, "una tarea que no es texto se rechaza");
ok(limpiarTarea("x".repeat(TAREA_MAX + 1)).error === "tarea_larga" && limpiarTarea("x".repeat(TAREA_MAX)).ok, "1500 caracteres sí; 1501 no");
ok(limpiarTarea("  hola\u0000\u0007 mundo\r\n\r\n\r\n\r\nfin  ").texto === "hola   mundo\n\nfin", "quita controles, normaliza saltos y recorta");
const setup = { model: "m", systemInstruction: { parts: [{ text: "REGLAS" }] }, tools: [1] };
const c = conTarea(setup, "llama y pregunta X", "es");
ok(c !== setup && setup.systemInstruction.parts[0].text === "REGLAS", "no modifica el setup original");
ok(c.systemInstruction.parts[0].text.startsWith("REGLAS\n\n## TAREA DE ESTA LLAMADA") && c.systemInstruction.parts[0].text.endsWith("llama y pregunta X"), "la tarea va al final, después de las reglas");
ok(/mandan sobre esta tarea/.test(c.systemInstruction.parts[0].text) && /override this task/.test(conTarea(setup, "t", "en").systemInstruction.parts[0].text), "el encabezado dice que las reglas mandan (es y en)");
ok(c.tools[0] === 1 && c.model === "m", "el resto del setup queda igual");
ok(conTarea(setup, "", "es") === setup, "sin tarea devuelve el mismo setup");
assert.ok(true);
console.log(fallos ? `\n${fallos} fallan` : "\ntodas pasan");
process.exit(fallos ? 1 : 0);
