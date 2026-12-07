import { defineConfig } from "@playwright/test";
import type { VisualOptions } from "./tests/visual/fixtures";

if (process.platform !== "linux" || process.arch !== "x64") {
  throw new Error("Visual baselines use Linux x64. Run npm run test:visual:docker -- [Playwright options].");
}

export default defineConfig<VisualOptions>({
  testDir: "./tests/visual",
  testMatch: "**/*.spec.ts",
  fullyParallel: true,
  forbidOnly: Boolean(process.env.CI),
  workers: 2,
  retries: 0,
  timeout: 30_000,
  updateSnapshots: "none",
  snapshotPathTemplate: "{testDir}/screenshots/{projectName}/{arg}{ext}",
  outputDir: "./test-results/visual",
  reporter: [["list"], ["html", { outputFolder: "playwright-report", open: "never" }]],
  expect: {
    timeout: 10_000,
    toHaveScreenshot: { animations: "disabled", caret: "hide", scale: "css", maxDiffPixels: 0 },
  },
  use: {
    browserName: "chromium",
    actionTimeout: 10_000,
    baseURL: "http://127.0.0.1:4179",
    timezoneId: "Europe/Moscow",
    deviceScaleFactor: 1,
    reducedMotion: "reduce",
    serviceWorkers: "block",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
  projects: [
    {
      name: "desktop-light-en",
      use: { viewport: { width: 1280, height: 900 }, colorScheme: "light", locale: "en-US", language: "EN" },
    },
    {
      name: "desktop-dark-ru",
      use: { viewport: { width: 1280, height: 900 }, colorScheme: "dark", locale: "ru-RU", language: "RU" },
    },
    {
      name: "mobile-light-ru",
      use: {
        viewport: { width: 390, height: 844 },
        isMobile: true,
        hasTouch: true,
        colorScheme: "light",
        locale: "ru-RU",
        language: "RU",
      },
    },
    {
      name: "mobile-dark-en",
      use: {
        viewport: { width: 390, height: 844 },
        isMobile: true,
        hasTouch: true,
        colorScheme: "dark",
        locale: "en-US",
        language: "EN",
      },
    },
  ],
  webServer: {
    command: "npm run test:visual:serve",
    url: "http://127.0.0.1:4179",
    reuseExistingServer: false,
    timeout: 60_000,
    env: { VITE_API_BASE_URL: "" },
  },
});
