interface AdminUiState {
    isAuthenticated?: boolean;
    accessToken?: { claims: Record<string, unknown> };
}

export function hasAdminAccess(authState: AdminUiState | null): boolean {
    return authState?.isAuthenticated === true && authState.accessToken?.claims.userType === 'admin';
}

export function privateRequestError(status: number): Error {
    if (status === 401) {
        return new Error('Your session could not be verified. Sign in and try again.');
    }
    if (status === 403) {
        return new Error('You do not have permission to perform this operation.');
    }
    return new Error('Something went wrong.');
}
