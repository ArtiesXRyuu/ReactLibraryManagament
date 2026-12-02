import { it, expect } from 'vitest';
import { hasAdminAccess, privateRequestError } from './apiSecurity';

it('requires an authenticated access token with the exact admin claim for the admin UI', () => {
    const authState = (userType: unknown, isAuthenticated = true) => ({
        isAuthenticated,
        accessToken: { claims: { userType } }
    });

    expect(hasAdminAccess(authState('admin'))).toBe(true);
    expect(hasAdminAccess(authState('admin', false))).toBe(false);
    for (const role of [undefined, 'Admin', ['admin'], true, 1]) {
        expect(hasAdminAccess(authState(role))).toBe(false);
    }
    expect(hasAdminAccess(null)).toBe(false);
});

it('gives different feedback for authentication and authorization failures', () => {
    expect(privateRequestError(401).message).toContain('Sign in');
    expect(privateRequestError(403).message).toContain('permission');
});
