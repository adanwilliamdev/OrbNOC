// Testes do frontend (live.js) com Node + jsdom: node:test, sem bundler.
// Rodar: npm ci && npm test
"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const { JSDOM } = require("jsdom");

const SOURCE = fs.readFileSync(
  path.join(__dirname, "..", "src", "main", "resources", "static", "js", "live.js"),
  "utf8"
);

// Timers do script (avisos, relógio) mantêm o processo vivo: fecha todas as janelas no fim.
const windows = [];
test.after(() => windows.forEach((w) => w.close()));

/** Carrega live.js numa página nova e devolve { window, document, api: funções expostas }. */
function load(html = "<!doctype html><body></body>", { url = "http://localhost/", fetchImpl } = {}) {
  const dom = new JSDOM(html, { url, runScripts: "outside-only", pretendToBeVisual: true });
  const { window } = dom;
  windows.push(window);
  window.__ORBNOC_TEST__ = {};
  window.matchMedia = window.matchMedia || (() => ({ matches: false, addEventListener() {}, removeEventListener() {} }));
  if (fetchImpl) window.fetch = fetchImpl;
  window.eval(SOURCE);
  return { window, document: window.document, lib: window.__ORBNOC_TEST__ };
}

const frag = (document, html) => {
  const tpl = document.createElement("template");
  tpl.innerHTML = html;
  return tpl.content;
};

test("o gancho de teste só expõe as funções quando é definido antes do script", () => {
  const dom = new JSDOM("<body></body>", { runScripts: "outside-only", pretendToBeVisual: true });
  windows.push(dom.window);
  dom.window.matchMedia = () => ({ matches: false });
  dom.window.eval(SOURCE);
  assert.equal(dom.window.__ORBNOC_TEST__, undefined);
});

test("applyFragment atualiza texto sem recriar os nós com chave (foco e estado ficam)", () => {
  const { document, lib } = load(
    '<body><div id="t"><div data-row="1"><span class="lat">10</span></div><div data-row="2"><span class="lat">20</span></div></div></body>'
  );
  const target = document.getElementById("t");
  const row1 = target.querySelector('[data-row="1"]');
  const row2 = target.querySelector('[data-row="2"]');
  lib.applyFragment(
    target,
    '<div data-row="1"><span class="lat">11</span></div><div data-row="2"><span class="lat">20</span></div>'
  );
  assert.equal(target.querySelector('[data-row="1"]'), row1, "linha 1 é o mesmo nó");
  assert.equal(target.querySelector('[data-row="2"]'), row2, "linha 2 é o mesmo nó");
  assert.equal(row1.textContent, "11");
});

test("applyFragment reordena linhas por chave sem recriá-las", () => {
  const { document, lib } = load('<body><div id="t"><p data-row="a">A</p><p data-row="b">B</p><p data-row="c">C</p></div></body>');
  const t = document.getElementById("t");
  const [a, b, c] = ["a", "b", "c"].map((k) => t.querySelector(`[data-row="${k}"]`));
  lib.applyFragment(t, '<p data-row="c">C</p><p data-row="a">A</p><p data-row="b">B</p>');
  assert.deepEqual([...t.children], [c, a, b]);
});

test("applyFragment adiciona linhas novas e remove as que sumiram", () => {
  const { document, lib } = load('<body><div id="t"><p data-row="a">A</p><p data-row="b">B</p></div></body>');
  const t = document.getElementById("t");
  const a = t.querySelector('[data-row="a"]');
  lib.applyFragment(t, '<p data-row="a">A</p><p data-row="z">Z</p>');
  assert.equal(t.children.length, 2);
  assert.equal(t.children[0], a);
  assert.equal(t.children[1].dataset.row, "z");
  assert.equal(t.querySelector('[data-row="b"]'), null);
});

test("morph sincroniza atributos (adiciona, altera e remove)", () => {
  const { document, lib } = load('<body><div id="t"><a id="x" href="/a" title="velho" data-k="1">l</a></div></body>');
  const x = document.getElementById("x");
  lib.applyFragment(document.getElementById("t"), '<a id="x" href="/b" data-novo="2">l</a>');
  assert.equal(x.getAttribute("href"), "/b");
  assert.equal(x.hasAttribute("title"), false);
  assert.equal(x.hasAttribute("data-k"), false);
  assert.equal(x.getAttribute("data-novo"), "2");
});

test("morph não esconde de novo a linha de detalhe que o usuário abriu", () => {
  const { document, lib } = load('<body><div id="t"><div data-detail="7">d</div></div></body>');
  const det = document.querySelector('[data-detail="7"]');
  det.hidden = false;
  lib.applyFragment(document.getElementById("t"), '<div data-detail="7" hidden>d</div>');
  assert.equal(det.hidden, false);
});

test("morph respeita elemento ocupado (data-busy)", () => {
  const { document, lib } = load('<body><div id="t"><button id="b" data-busy="1" disabled>x</button></div></body>');
  const b = document.getElementById("b");
  lib.applyFragment(document.getElementById("t"), '<button id="b">x</button>');
  assert.equal(b.disabled, true, "atributos do botão ocupado ficam como estão");
});

test("keyOf devolve chaves estáveis e null para texto", () => {
  const { document, lib } = load("<body></body>");
  const mk = (html) => frag(document, html).firstChild;
  assert.equal(lib.keyOf(mk('<p data-row="5"></p>')), "row:5");
  assert.equal(lib.keyOf(mk('<p data-detail="5"></p>')), "det:5");
  assert.equal(lib.keyOf(mk('<p data-key="k"></p>')), "key:k");
  assert.equal(lib.keyOf(mk('<p id="i"></p>')), "id:i");
  assert.equal(lib.keyOf(mk("<p></p>")), null);
  assert.equal(lib.keyOf(document.createTextNode("x")), null);
});

test("classKey ignora a classe 'flash' e espaços repetidos", () => {
  const { document, lib } = load("<body></body>");
  const el = document.createElement("div");
  el.setAttribute("class", "  a   flash  b ");
  assert.equal(lib.classKey(el), "a b");
});

test("formatLocal: hora, dia/hora e padrão; ignora datas inválidas e 'rel'", () => {
  const { document, lib } = load("<body></body>");
  const el = (attrs) => {
    const e = document.createElement("time");
    Object.entries(attrs).forEach(([k, v]) => e.setAttribute(k, v));
    e.textContent = "original";
    return e;
  };
  const hm = el({ "data-iso": "2026-12-13T12:34:00Z", "data-localtime": "hm" });
  lib.formatLocal(hm);
  assert.match(hm.textContent, /\d{1,2}:\d{2}/);
  const dmh = el({ "data-iso": "2026-12-13T12:34:00Z", "data-localtime": "dmh" });
  lib.formatLocal(dmh);
  assert.match(dmh.textContent, /h$/);
  const ruim = el({ "data-iso": "não é data", "data-localtime": "hm" });
  lib.formatLocal(ruim);
  assert.equal(ruim.textContent, "original");
  const rel = el({ "data-iso": "2026-12-13T12:34:00Z", "data-localtime": "rel" });
  lib.formatLocal(rel);
  assert.equal(rel.textContent, "original");
  const semIso = el({ "data-localtime": "hm" });
  lib.formatLocal(semIso);
  assert.equal(semIso.textContent, "original");
});

test("filterUrlFromForm omite valores padrão e vazios, e mantém o caminho", () => {
  const { document, lib } = load(
    `<body><form class="filters">
       <input name="q" value="  roteador ">
       <input name="status" value="all"><input name="sort" value="name"><input name="dir" value="asc">
       <input name="min" value=""><input name="max" value="80">
     </form></body>`,
    { url: "http://localhost/painel" }
  );
  assert.equal(lib.filterUrlFromForm(document.querySelector("form")), "/painel?q=roteador&max=80");
});

test("filterUrlFromForm sem filtros devolve só o caminho", () => {
  const { document, lib } = load(
    '<body><form class="filters"><input name="status" value="all"><input name="q" value=""></form></body>',
    { url: "http://localhost/painel?q=antigo" }
  );
  assert.equal(lib.filterUrlFromForm(document.querySelector("form")), "/painel");
});

test("formValues apara espaços; intOrNull trata vazio como null", () => {
  const { document, lib } = load('<body><form><input name="a" value="  x  "><input name="n" value="5"></form></body>');
  assert.deepEqual({ ...lib.formValues(document.querySelector("form")) }, { a: "x", n: "5" });
  assert.equal(lib.intOrNull(""), null);
  assert.equal(lib.intOrNull(undefined), null);
  assert.equal(lib.intOrNull("12"), 12);
});

test("errorText usa a mensagem do erro e cai num texto padrão", () => {
  const { lib } = load("<body></body>");
  assert.equal(lib.errorText(new Error("falhou")), "falhou");
  assert.equal(lib.errorText(null), "Erro inesperado");
});

test("toast cria aviso acessível, limita a 4 e fecha pelo botão", () => {
  const { document, lib } = load('<body><div id="toasts"></div></body>');
  lib.toast("ok", "info", 60000);
  lib.toast("erro", "bad", 60000);
  const [info, bad] = document.querySelectorAll(".toast");
  assert.equal(info.getAttribute("role"), "status");
  assert.equal(bad.getAttribute("role"), "alert");
  for (let i = 0; i < 6; i++) lib.toast("n" + i, "info", 60000);
  assert.ok(document.querySelectorAll(".toast").length <= 4);
  const x = document.querySelector(".toast-x");
  x.click();
  lib.dismissToast(document.querySelector(".toast"), true);
});

test("api: envia JSON, devolve o corpo e propaga a mensagem de erro do servidor", async () => {
  const calls = [];
  const { lib } = load("<body></body>", {
    fetchImpl: async (url, init) => {
      calls.push([url, init]);
      if (url === "/ruim") return { ok: false, status: 409, json: async () => ({ detail: "Conflito" }) };
      if (url === "/vazio") return { ok: false, status: 500, json: async () => { throw new Error("sem corpo"); } };
      return { ok: true, status: 200, json: async () => ({ ok: 1 }) };
    },
  });
  assert.deepEqual(await lib.api("/bom", { method: "POST", body: { a: 1 } }), { ok: 1 });
  assert.equal(calls[0][1].method, "POST");
  assert.equal(calls[0][1].headers["Content-Type"], "application/json");
  assert.equal(calls[0][1].body, '{"a":1}');
  assert.equal(calls[0][1].credentials, "same-origin");
  await assert.rejects(lib.api("/ruim"), /Conflito/);
  await assert.rejects(lib.api("/vazio"), /Erro 500/);
});

test("api: 401 fora do login redireciona e rejeita; no /login só rejeita", async () => {
  const resposta = { ok: false, status: 401, json: async () => ({ detail: "Credenciais inválidas" }) };
  const fora = load("<body></body>", { url: "http://localhost/painel", fetchImpl: async () => resposta });
  await assert.rejects(fora.lib.api("/x"), /Sessão expirada/);
  const noLogin = load("<body></body>", { url: "http://localhost/login", fetchImpl: async () => resposta });
  await assert.rejects(noLogin.lib.api("/x"), /Credenciais inválidas/);
});

test("syncFilterControls alinha os controles à URL", () => {
  const { document, lib } = load(
    `<body><form class="filters">
        <input name="q"><select name="status"><option value="all">t</option><option value="offline">o</option></select>
        <select name="sort"><option value="name">n</option><option value="lat">l</option></select>
        <select name="dir"><option value="asc">a</option><option value="desc">d</option></select>
        <input name="min"><input name="max">
        <div class="segmented"><a href="/?status=all" class="on">Todos</a><a href="/?status=offline">Off</a></div>
        <button data-clear class="is-off"></button>
        <details class="advanced"></details>
      </form></body>`,
    { url: "http://localhost/?q=abc&status=offline&sort=lat&dir=desc&min=5" }
  );
  lib.syncFilterControls();
  const f = document.querySelector("form");
  assert.equal(f.elements.q.value, "abc");
  assert.equal(f.elements.status.value, "offline");
  assert.equal(f.elements.sort.value, "lat");
  assert.equal(f.elements.dir.value, "desc");
  assert.equal(document.querySelector('.segmented a[href*="offline"]').classList.contains("on"), true);
  assert.equal(document.querySelector('.segmented a[href*="all"]').classList.contains("on"), false);
  assert.equal(document.querySelector("[data-clear]").classList.contains("is-off"), false);
  assert.equal(document.querySelector("details.advanced").open, true);
});

test("filtro de grupo: vai para a URL pelo formulário e é alinhado a ela", () => {
  const form = '<form class="filters"><input type="hidden" name="grupo" value="Filial SP"><input name="q" value="sw"></form>';
  const { window, document, lib } = load("<body>" + form + "</body>");
  const url = lib.filterUrlFromForm(document.querySelector("form"));
  assert.equal(new window.URLSearchParams(url.split("?")[1]).get("grupo"), "Filial SP");

  const other = load("<body>" + form + "</body>", { url: "http://localhost/?grupo=P%26D" });
  other.lib.syncFilterControls();
  assert.equal(other.document.querySelector('[name="grupo"]').value, "P&D");
});

test("clicar num grupo mantém a busca e o status da URL", () => {
  const { window, document } = load(
    '<body><div data-fragment="/x"></div><nav class="groups"><a href="/?grupo=Filial+SP">Filial</a><a href="/">Todos</a></nav></body>',
    { url: "http://localhost/?q=sw&status=offline", fetchImpl: () => new Promise(() => {}) }
  );
  const click = (a) => a.dispatchEvent(new window.MouseEvent("click", { bubbles: true, cancelable: true, button: 0 }));
  const [group, all] = document.querySelectorAll("a");
  click(group);
  let params = new window.URLSearchParams(window.location.search);
  assert.equal(params.get("grupo"), "Filial SP");
  assert.equal(params.get("q"), "sw");
  assert.equal(params.get("status"), "offline");
  click(all);
  params = new window.URLSearchParams(window.location.search);
  assert.equal(params.has("grupo"), false);
  assert.equal(params.get("q"), "sw");
});
