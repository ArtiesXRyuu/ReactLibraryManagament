import { readFileSync, writeFileSync } from 'node:fs';

function httpsOrigin(name) {
    const configured = process.env[name];
    if (!configured) return '';
    const url = new URL(configured);
    if (url.protocol !== 'https:' || url.username || url.password || url.pathname !== '/'
        || url.search || url.hash || !/^[\w.:[\]-]+$/.test(url.host)) {
        throw new Error(`${name} must contain a single HTTPS origin.`);
    }
    return url.origin;
}

const api = httpsOrigin('VITE_API_BASE_URL');
const issuer = httpsOrigin('VITE_OIDC_ISSUER');
const oidcSettings = [issuer, process.env.VITE_OIDC_CLIENT_ID, process.env.VITE_OIDC_AUDIENCE].filter(Boolean);
if (oidcSettings.length > 0 && oidcSettings.length < 3) {
    throw new Error('Set all three public OIDC settings to enable sign-in.');
}
const connect = [...new Set([api, issuer].filter(Boolean))].join(' ');
const configuration = readFileSync('docker/nginx.conf', 'utf8')
    .replace('@CONNECT_ORIGINS@', connect)
    .replace('@FRAME_ORIGIN@', issuer || "'none'");
writeFileSync('docker/default.conf', configuration);
