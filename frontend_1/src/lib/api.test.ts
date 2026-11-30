import { afterEach, describe, expect, it, vi } from 'vitest';
import { api, apiBase, request } from './api';

afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    vi.useRealTimers();
});

describe('library API transport', () => {
    it('encodes Turkish titles and query delimiters and normalizes empty HAL pages', async () => {
        const send = vi.fn<typeof fetch>().mockResolvedValue(Response.json({
            page: { number: 1, size: 12, totalPages: 0, totalElements: 0 }
        }));
        vi.stubGlobal('fetch', send);
        const result = await api.books('Işığın İzleri & + %', 'Bilgi', 1, 12, new AbortController().signal);
        const [url, options] = send.mock.calls[0];
        expect(url).toBeInstanceOf(URL);
        expect(String(url)).toContain('findByTitleContainingAndCategory?title=I%C5%9F%C4%B1%C4%9F%C4%B1n');
        expect((url as URL).searchParams.get('title')).toBe('Işığın İzleri & + %');
        expect((url as URL).searchParams.get('category')).toBe('Bilgi');
        expect(new Headers(options?.headers).get('Authorization')).toBeNull();
        expect(result).toEqual({ items: [], number: 1, size: 12, totalPages: 0, totalElements: 0 });
    });

    it('uses only the configured HTTPS API origin and refuses to follow redirects with bearer credentials', async () => {
        vi.stubEnv('VITE_API_BASE_URL', 'https://api.example.test');
        const send = vi.fn<typeof fetch>().mockResolvedValue(new Response(null, { status: 200 }));
        vi.stubGlobal('fetch', send);
        await api.send({ title: 'Subject', question: 'Text' }, async () => 'fixture-token');
        const [url, options] = send.mock.calls[0];
        expect((url as URL).origin).toBe('https://api.example.test');
        expect(options).toMatchObject({ credentials: 'omit', redirect: 'error', cache: 'no-store', method: 'POST' });
        expect(new Headers(options?.headers).get('Authorization')).toBe('Bearer fixture-token');
        expect(options?.body).toBe('{"title":"Subject","question":"Text"}');
        expect(() => apiBase('http://api.example.test', 'https://library.example.test')).toThrow();
        expect(() => apiBase('https://api.example.test/other', 'https://library.example.test')).toThrow();
        await expect(request('/api/../other', { token: async () => 'fixture-token' })).rejects.toThrow();
        expect(send).toHaveBeenCalledTimes(1);
    });

    it.each([400, 401, 403, 404, 409, 500])('handles HTTP %i without exposing untrusted diagnostics', async status => {
        const send = vi.fn<typeof fetch>().mockResolvedValue(Response.json({ detail: 'Internal SQL detail' }, { status }));
        vi.stubGlobal('fetch', send);
        const error = await request('/api/books').catch((failure: Error) => failure);
        expect(error).toMatchObject({ status });
        expect(String(error)).not.toContain('Internal SQL detail');
        expect(send).toHaveBeenCalledTimes(1);
    });

    it('aborts obsolete reads and stops waiting when token acquisition times out', async () => {
        vi.useFakeTimers();
        const send = vi.fn<typeof fetch>();
        vi.stubGlobal('fetch', send);
        const controller = new AbortController();
        controller.abort();
        await expect(api.book(1, controller.signal)).rejects.toMatchObject({ name: 'AbortError' });
        const pending = api.send({ title: 'Subject', question: 'Text' }, () => new Promise(() => {}));
        const rejected = expect(pending).rejects.toThrow(/timed out/);
        await vi.advanceTimersByTimeAsync(12000);
        await rejected;
        expect(send).not.toHaveBeenCalled();
    });
});
