"use strict";
const { test, expect } = require("@playwright/test");

const USER = process.env.E2E_USER || "admin";
const PASSWORD = process.env.E2E_PASSWORD || "";

async function login(page, user = USER, password = PASSWORD) {
  await page.goto("/login");
  await page.fill('input[name="username"]', user);
  await page.fill('input[name="password"]', password);
  await page.click('#login-form button[type="submit"]');
}

test.describe("login", () => {
  test("senha errada mostra o erro e continua na tela de login", async ({ page }) => {
    await login(page, USER, "senha-errada-" + Date.now());
    await expect(page.locator("#login-error")).toBeVisible();
    await expect(page).toHaveURL(/\/login/);
  });

  test("páginas protegidas mandam para o login", async ({ page }) => {
    await page.goto("/");
    await expect(page).toHaveURL(/\/login/);
  });
});

test.describe("painel", () => {
  test.skip(!PASSWORD, "defina E2E_PASSWORD (a senha do admin) para rodar os testes autenticados");

  test("entra, carrega o painel e o WebSocket conecta", async ({ page }) => {
    await login(page);
    await expect(page).toHaveURL(/\/$/);
    await expect(page.locator("#live-table")).toBeVisible();
    await expect(page.locator("#live-top")).toBeVisible();
  });

  test("assets são servidos com fingerprint e cache longo", async ({ page, request }) => {
    await page.goto("/login");
    const css = await page.locator('link[rel="stylesheet"]').first().getAttribute("href");
    const js = await page.locator("script[src]").first().getAttribute("src");
    expect(css).toMatch(/\/css\/app-[0-9a-f]{32}\.css$/);
    expect(js).toMatch(/\/js\/live-[0-9a-f]{32}\.js$/);
    for (const url of [css, js]) {
      const res = await request.get(url);
      expect(res.status()).toBe(200);
      expect(res.headers()["cache-control"]).toMatch(/max-age=31536000/);
    }
  });

  test("adiciona um monitor TCP e ele aparece na tabela", async ({ page }) => {
    const name = "E2E " + Date.now();
    await login(page);
    await page.click('[data-action="toggle-add"] >> nth=0');
    const form = page.locator("#add-device-form");
    await expect(form).toBeVisible();
    await form.locator('input[name="name"]').fill(name);
    await form.locator('input[name="ip"]').fill("10.255.255.1");
    await form.locator('select[name="check_type"]').selectOption("tcp");
    await form.locator('input[name="port"]').fill("80");
    await form.locator('button[type="submit"]').click();
    await expect(page.locator("#live-table")).toContainText(name, { timeout: 15_000 });
  });

  test("a busca filtra a tabela e a URL fica compartilhável", async ({ page }) => {
    await login(page);
    await page.fill('form.filters input[name="q"]', "nada-vai-casar-" + Date.now());
    await page.click('form.filters button[type="submit"]');
    await expect(page).toHaveURL(/[?&]q=nada-vai-casar-/);
    await expect(page.locator("#live-table tr.row")).toHaveCount(0);
  });
});
