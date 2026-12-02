interface AdminUiState {
    isAuthenticated?: boolean;
    accessToken?: { claims: { userType?: unknown } };
}

export function hasAdminAccess(authState: AdminUiState | null): boolean {
    return authState?.isAuthenticated === true && authState.accessToken?.claims.userType === 'admin';
}

export function privateRequestError(status: number): Error {
    switch (status) {
        case 400: return new Error('Check the fields and try again.');
        case 401: return new Error('Your session could not be verified. Sign in and try again.');
        case 403: return new Error('You do not have permission to perform this operation.');
        case 404: return new Error('This item could not be found.');
        case 409: return new Error('The item has changed. Check its current status and try again.');
        default: return new Error('The library service could not complete your request.');
    }
}
