import { readFileSync } from 'node:fs';
import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';

export default defineConfig(({ mode }) => {
    const env = loadEnv(mode, process.cwd(), 'LIBRARY_DEV_');
    const cert = env.LIBRARY_DEV_TLS_CERT;
    const key = env.LIBRARY_DEV_TLS_KEY;
    if (Boolean(cert) !== Boolean(key)) {
        throw new Error('Provide both LIBRARY_DEV_TLS_CERT and LIBRARY_DEV_TLS_KEY for HTTPS.');
    }
    return {
        plugins: [react()],
        server: { https: cert && key ? { cert: readFileSync(cert), key: readFileSync(key) } : undefined }
    };
});
