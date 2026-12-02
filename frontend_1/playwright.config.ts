import { defineConfig } from '@playwright/test';

const baseURL = process.env.TEST_APP_ORIGIN;
const home = process.env.TEST_BROWSER_HOME;
if (!baseURL?.startsWith('https://127.0.0.1:') || !home) {
    throw new Error('Run the isolated browser suite with scripts/verify-compose.sh.');
}

export default defineConfig({
    testDir: './e2e',
    workers: 1,
    timeout: 60000,
    forbidOnly: true,
    reporter: [['list'], ['junit', { outputFile: 'test-results/e2e.xml' }]],
    use: {
        baseURL,
        browserName: 'chromium',
        launchOptions: {
            executablePath: process.env.TEST_CHROMIUM_EXECUTABLE,
            env: { ...process.env, HOME: home },
            args: ['--no-proxy-server', '--host-resolver-rules=MAP auth.library.test 127.0.0.1']
        },
    },
});
