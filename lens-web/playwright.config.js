import { defineConfig } from '@playwright/test';

const external = process.env.LENS_URL;
export default defineConfig({
    testDir: './test',
    use: {
        baseURL: external || 'http://127.0.0.1:4173',
        browserName: 'chromium',
        channel: process.env.LENS_BROWSER_CHANNEL
    },
    webServer: external ? undefined : {
        command: 'npm run build && npm run dev',
        url: 'http://127.0.0.1:4173',
        reuseExistingServer: false
    }
});
