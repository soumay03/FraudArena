import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './tests',
  workers: 1,
  timeout: 60000,
  expect: { timeout: 10000 },
  use: {
    baseURL: process.env.ARENA_E2E_URL ?? 'http://127.0.0.1:8080',
    channel: process.env.ARENA_BROWSER_CHANNEL,
    acceptDownloads: true,
  },
})
