import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

export default defineConfig({
    plugins: [react()],
    test: {
        environment: 'jsdom',
        environmentOptions: { jsdom: { url: 'https://library.example.test' } },
        setupFiles: ['./src/testSetup.ts'],
        exclude: ['**/node_modules/**', '**/.git/**', 'e2e/**'],
        coverage: {
            include: ['src/**/*.{ts,tsx}'],
            exclude: ['src/**/*.test.*', 'src/testSetup.ts'],
            reporter: ['text', 'html', 'lcov', 'json-summary'],
            thresholds: {
                statements: 60, lines: 62, branches: 55, functions: 51,
                'src/lib/api.ts': { lines: 82, branches: 80, functions: 70 }
            }
        }
    }
});
