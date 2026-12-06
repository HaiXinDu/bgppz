import { defineConfig, devices } from '@playwright/test'

export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  expect: { timeout: 15_000 },
  fullyParallel: false,
  retries: 0,
  reporter: [['list']],
  use: {
    baseURL: 'http://127.0.0.1:5174',
    trace: 'off'
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] }
    }
  ],
  webServer: [
    {
      command: 'npm -w @wz/portal run dev',
      url: 'http://127.0.0.1:5173',
      reuseExistingServer: true,
      timeout: 60_000
    },
    {
      command: 'npm -w @wz/table run dev',
      url: 'http://127.0.0.1:5174',
      reuseExistingServer: true,
      timeout: 60_000
    },
    {
      command: 'npm -w @wz/admin run dev',
      url: 'http://127.0.0.1:5175',
      reuseExistingServer: true,
      timeout: 60_000
    }
  ]
})
