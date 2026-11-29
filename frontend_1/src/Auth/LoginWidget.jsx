import { useCallback, useState } from 'react';
import { Redirect } from 'react-router-dom';
import { useOktaAuth } from '@okta/okta-react';
import { SpinnerLoading } from '../layouts/Utils/SpinnerLoading';
import OktaSignInWidget from './OktaSignInWidget';

const LoginWidget = ({ config }) => {
    const { oktaAuth, authState } = useOktaAuth();
    const [loginError, setLoginError] = useState(false);
    const onSuccess = useCallback((tokens) => {
        oktaAuth.handleLoginRedirect(tokens).catch(() => setLoginError(true));
    }, [oktaAuth]);

    const onError = useCallback(() => setLoginError(true), []);

    if (!authState) {
        return (
            <SpinnerLoading/>
        );
    }

    return authState.isAuthenticated ?
        <Redirect to={{ pathname: '/' }}/>
        :
        <>
            {loginError && <p role="alert">Sign in could not be completed.</p>}
            <OktaSignInWidget config={config} onSuccess={onSuccess} onError={onError}/>
        </>;
};

export default LoginWidget;