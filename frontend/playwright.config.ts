import { defineConfig } from '@playwright/test'

const deployed = process.env.TEST_BASE_URL
if (deployed && !/^http:\/\/127\.0\.0\.1:\d+$/.test(deployed)) {
  throw new Error('Browser tests require a local, disposable demo')
}

export default defineConfig({
  testDir: './tests',
  use: {
    baseURL: deployed ?? 'http://127.0.0.1:5173',
    channel: process.env.CI ? undefined : 'chrome',
  },
  webServer: deployed ? undefined : {
    command: 'npm run dev',
    url: 'http://127.0.0.1:5173',
    reuseExistingServer: !process.env.CI,
  },
})
