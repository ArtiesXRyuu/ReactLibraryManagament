import { Auth0Provider, useAuth0 } from '@auth0/auth0-react';
import { jwtDecode } from 'jwt-decode';
import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError, type AccessToken } from '../lib/api';
import { hasAdminAccess, privateRequestError } from '../lib/apiSecurity';

export interface Session {
    configured: boolean;
    loading: boolean;
    subject?: string;
    admin: boolean;
    checkingAdmin: boolean;
    error: boolean;
    token: AccessToken;
    signIn: (next: string) => Promise<void>;
    signOut: () => Promise<void>;
}

const unavailable: Session = {
    configured: false, loading: false, admin: false, checkingAdmin: false, error: false,
    token: async () => { throw new ApiError(401, privateRequestError(401).message); },
    signIn: async () => { throw new Error('Sign-in is unavailable.'); },
    signOut: async () => {}
};
export const SessionContext = createContext<Session>(unavailable);
export const useSession = () => useContext(SessionContext);

export function safeReturnTo(value: unknown): string {
    if (typeof value !== 'string' || !value.startsWith('/') || value.startsWith('//') || value.includes('\\')) return '/shelf';
    const url = new URL(value, window.location.origin);
    if (url.origin !== window.location.origin || url.pathname === '/login' || url.pathname.startsWith('/login/')) return '/shelf';
    return url.pathname + url.search + url.hash;
}

function Auth0Session({ children }: { children: ReactNode }) {
    const { isAuthenticated, isLoading, user, error, getAccessTokenSilently, loginWithRedirect, logout } = useAuth0();
    const [signingOut, setSigningOut] = useState(false);
    const subject = isAuthenticated && !signingOut ? user?.sub : undefined;
    const [role, setRole] = useState<{ subject: string; admin: boolean }>();
    const token = useCallback(async () => {
        try {
            const access = await getAccessTokenSilently();
            if (!access) throw new Error('No access token');
            return access;
        } catch {
            throw new ApiError(401, privateRequestError(401).message);
        }
    }, [getAccessTokenSilently]);
    useEffect(() => {
        if (!subject) {
            setRole(undefined);
            return;
        }
        let active = true;
        token().then(access => jwtDecode<{ userType?: unknown }>(access))
            .then(claims => hasAdminAccess({ isAuthenticated: true, accessToken: { claims } }))
            .catch(() => false)
            .then(admin => { if (active) setRole({ subject, admin }); });
        return () => { active = false; };
    }, [subject, token]);

    const session: Session = {
        configured: true, loading: isLoading, subject, error: Boolean(error),
        admin: Boolean(subject && role?.subject === subject && role.admin),
        checkingAdmin: Boolean(subject && role?.subject !== subject),
        token,
        signIn: next => loginWithRedirect({ appState: { returnTo: safeReturnTo(next) } }),
        signOut: async () => {
            setSigningOut(true);
            try {
                await logout({ logoutParams: { returnTo: window.location.origin } });
            } catch (failure) {
                setSigningOut(false);
                throw failure;
            }
        }
    };
    return <SessionContext.Provider value={session}>{children}</SessionContext.Provider>;
}

export function LibrarySession({ children }: { children: ReactNode }) {
    const navigate = useNavigate();
    const { VITE_OIDC_ISSUER: issuer, VITE_OIDC_CLIENT_ID: clientId, VITE_OIDC_AUDIENCE: audience } = import.meta.env;
    const url = URL.canParse(issuer ?? '') ? new URL(issuer) : undefined;
    if (!clientId || !audience || window.location.protocol !== 'https:' || url?.protocol !== 'https:'
        || url.username || url.password || url.pathname !== '/' || url.search || url.hash) {
        return <SessionContext.Provider value={unavailable}>{children}</SessionContext.Provider>;
    }
    return (
        <Auth0Provider domain={url.host} clientId={clientId} cacheLocation="memory"
            authorizationParams={{ audience, redirect_uri: window.location.origin + '/login/callback', scope: 'openid profile' }}
            onRedirectCallback={state => navigate(safeReturnTo(state?.returnTo), { replace: true })}>
            <Auth0Session>{children}</Auth0Session>
        </Auth0Provider>
    );
}
