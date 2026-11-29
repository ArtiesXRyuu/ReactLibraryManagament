export const oktaConfig = {
    clientId: process.env.REACT_APP_OIDC_CLIENT_ID || 'jK9gAnooth6NDmuBqVG0sLptJKlG9PEB',
    issuer: process.env.REACT_APP_OIDC_ISSUER || 'https://dev-jv6g3680idczmgyy.us.auth0.com',
    redirectUri: process.env.REACT_APP_OIDC_REDIRECT_URI || 'https://localhost:3000/login/callback',
    scopes: ['openid', 'profile', 'email'],
    pkce: true,
}