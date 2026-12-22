"use strict";
// Captura as telas reais da aplicação em execução e atualiza a seção "Telas" do README.
// Uso: E2E_PASSWORD='sua-senha' node e2e/capturar-telas.js
const fs = require("node:fs");
const { chromium } = require("@playwright/test");

const BASE = process.env.E2E_BASE_URL || "http://localhost:8080";
const USER = process.env.E2E_USER || "admin";
const PASSWORD = process.env.E2E_PASSWORD;
const TELAS = [
  ["login", "/login", "Login"],
  ["painel", "/", "Painel"],
  ["mapa", "/network-map", "Mapa de rede"],
  ["alertas", "/alerts", "Alertas"],
  ["relatorios", "/reports", "Relatórios"],
  ["diagnostico", "/diagnostic", "Diagnóstico"],
  ["usuarios", "/users", "Usuários"],
  ["wallboard", "/wallboard", "Wallboard"],
];

async function main() {
  if (!PASSWORD) throw new Error("Defina E2E_PASSWORD");
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1280, height: 720 }, baseURL: BASE });
  fs.mkdirSync("docs/img/telas", { recursive: true });
  for (const [nome, rota] of TELAS) {
    await page.goto(rota);
    await page.waitForTimeout(1500);
    await page.screenshot({ path: `docs/img/telas/${nome}.png` });
    if (nome === "login") {
      await page.fill('input[name="username"]', USER);
      await page.fill('input[name="password"]', PASSWORD);
      await page.click('#login-form button[type="submit"]');
      await page.waitForURL((url) => url.pathname === "/");
    }
  }
  await browser.close();

  const secao = TELAS.map(([nome, , titulo]) => `### ${titulo}\n\n![${titulo}](docs/img/telas/${nome}.png)`).join("\n\n");
  const readme = fs.readFileSync("README.md", "utf8");
  fs.writeFileSync(
    "README.md",
    readme.replace(/(<!-- telas:inicio -->)[\s\S]*(<!-- telas:fim -->)/, (_, inicio, fim) => `${inicio}\n${secao}\n${fim}`),
  );
}

main().catch((error) => {
  process.stderr.write(`${error.message}\n`);
  process.exitCode = 1;
});
