import { useEffect, useRef, useState } from 'react';

type Result<T> =
    | { state: 'loading' }
    | { state: 'error'; error: Error }
    | { state: 'ready'; value: T };

export function useResource<T>(key: string, load: (signal: AbortSignal) => Promise<T>) {
    const [version, setVersion] = useState(0);
    const [result, setResult] = useState<{ key: string; version: number; data: Result<T> }>();
    const latestLoad = useRef(load);
    latestLoad.current = load;
    useEffect(() => {
        const controller = new AbortController();
        latestLoad.current(controller.signal).then(value => {
            if (!controller.signal.aborted) setResult({ key, version, data: { state: 'ready', value } });
        }).catch((error: Error) => {
            if (!controller.signal.aborted) setResult({ key, version, data: { state: 'error', error } });
        });
        return () => controller.abort();
    }, [key, version]);
    return {
        result: result?.key === key ? result.data : { state: 'loading' } as const,
        refreshing: result?.version !== version,
        refresh: () => setVersion(value => value + 1)
    };
}

export function useMutation() {
    const inFlight = useRef(false);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    const [notice, setNotice] = useState('');
    async function run(action: () => Promise<unknown>, succeeded: string, refresh?: () => void) {
        if (inFlight.current) return;
        inFlight.current = true;
        setBusy(true);
        setError('');
        setNotice('');
        try {
            await action();
            setNotice(succeeded);
            refresh?.();
        } catch (error) {
            setError(error instanceof Error ? error.message : 'The operation could not be completed.');
        } finally {
            inFlight.current = false;
            setBusy(false);
        }
    }
    return { busy, error, notice, run, setError };
}
