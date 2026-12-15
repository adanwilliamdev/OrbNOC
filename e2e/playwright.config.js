// E2E contra uma instância real do OrbNOC (jar + PostgreSQL). Variáveis:
//   E2E_BASE_URL  (padrão http://localhost:8080)
//   E2E_USER / E2E_PASSWORD  credenciais do admin criado por ADMIN_USERNAME / ADMIN_PASSWORD
// Rodar local: ver "Testes do frontend" no README.
"use strict";
const { defineConfig } = require("@playwright/test");

module.exports = defineConfig({
  testDir: __dirname,
  testMatch: /.*\.spec\.js/,
  timeout: 30_000,
  retries: process.env.CI ? 1 : 0,
  workers: 1, // um banco só: os testes compartilham o admin
  reporter: process.env.CI ? [["list"], ["html", { open: "never", outputFolder: "../playwright-report" }]] : "list",
  use: {
    baseURL: process.env.E2E_BASE_URL || "http://localhost:8080",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
});
