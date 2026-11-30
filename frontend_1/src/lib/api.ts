import type Book from '../models/BookModel';
import type History from '../models/HistoryModel';
import type Message from '../models/MessageModel';
import type Review from '../models/ReviewModel';
import type Loan from '../models/ShelfCurrentLoans';
import type { LoanPolicySummary } from '../models/LoanPolicySummary';
import type BookInput from '../models/AddBookRequest';
import type ReviewInput from '../models/ReviewRequestModel';
import { privateRequestError } from './apiSecurity';
import { loanErrorMessage } from './loanErrors';

export interface Page<T> {
    items: T[];
    number: number;
    size: number;
    totalPages: number;
    totalElements: number;
}
type HalPage<T> = {
    _embedded?: Record<string, T[]>;
    page: Omit<Page<T>, 'items'>;
};
export interface RatingSummary { count: number; average: number | null }
export type AccessToken = () => Promise<string>;

export class ApiError extends Error {
    constructor(readonly status: number, message: string) {
        super(message);
    }
}

interface Options {
    query?: Record<string, number | string | undefined>;
    token?: AccessToken;
    signal?: AbortSignal;
    method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
    body?: object;
    loan?: boolean;
    empty?: boolean;
}

export function apiBase(configured: string | undefined, origin: string): URL {
    const url = new URL(configured || origin);
    const localPreview = !configured && url.origin === origin && url.protocol === 'http:'
        && ['localhost', '127.0.0.1', '[::1]'].includes(url.hostname);
    if (url.username || url.password || url.pathname !== '/' || url.search || url.hash
        || (url.protocol !== 'https:' && !localPreview)) {
        throw new Error('The library API must use a trusted HTTPS origin.');
    }
    return url;
}

export async function request<T>(path: `/api/${string}`, options: Options = {}): Promise<T> {
    const base = apiBase(import.meta.env.VITE_API_BASE_URL, window.location.origin);
    const url = new URL(path, base);
    if (url.origin !== base.origin || !url.pathname.startsWith('/api/') || url.search || url.hash) {
        throw new Error('Invalid library API address.');
    }
    for (const [name, value] of Object.entries(options.query ?? {})) {
        if (value !== undefined) url.searchParams.set(name, String(value));
    }
    const controller = new AbortController();
    const cancel = () => controller.abort(options.signal?.reason);
    options.signal?.addEventListener('abort', cancel, { once: true });
    if (options.signal?.aborted) cancel();
    const timer = window.setTimeout(() => controller.abort(), 12000);
    const headers = new Headers({ Accept: 'application/json' });
    let onAbort: (() => void) | undefined;
    try {
        if (options.token) {
            if (window.location.protocol !== 'https:' || url.protocol !== 'https:') {
                throw new ApiError(0, 'Sign-in requests require an HTTPS connection.');
            }
            controller.signal.throwIfAborted();
            const interrupted = new Promise<never>((_, reject) => {
                onAbort = () => reject(controller.signal.reason);
                controller.signal.addEventListener('abort', onAbort, { once: true });
            });
            const token = await Promise.race([options.token(), interrupted]);
            if (!token) throw new ApiError(401, privateRequestError(401).message);
            headers.set('Authorization', `Bearer ${token}`);
        }
        controller.signal.throwIfAborted();
        if (options.body) headers.set('Content-Type', 'application/json');
        const response = await fetch(url, {
            method: options.method ?? 'GET', headers, body: options.body && JSON.stringify(options.body),
            signal: controller.signal, credentials: 'omit', cache: 'no-store', redirect: 'error'
        });
        if (!response.ok) {
            const message = options.loan ? await loanErrorMessage(response) : privateRequestError(response.status).message;
            throw new ApiError(response.status, message);
        }
        if (options.empty) return undefined as T;
        return await response.json() as T;
    } catch (error) {
        if (options.signal?.aborted || error instanceof ApiError) throw error;
        if (controller.signal.aborted) throw new ApiError(0, 'The request timed out. Check the current state before trying again.');
        throw new ApiError(0, 'The library service is unavailable. Please try again.');
    } finally {
        window.clearTimeout(timer);
        if (onAbort) controller.signal.removeEventListener('abort', onAbort);
        options.signal?.removeEventListener('abort', cancel);
    }
}

async function page<T>(path: `/api/${string}`, collection: string, options: Options): Promise<Page<T>> {
    const result = await request<HalPage<T>>(path, options);
    return { ...result.page, items: result._embedded?.[collection] ?? [] };
}

export const api = {
    books(title: string, category: string, number: number, size: number, signal: AbortSignal) {
        const path = title && category ? '/api/books/search/findByTitleContainingAndCategory'
            : title ? '/api/books/search/findByTitleContaining'
            : category ? '/api/books/search/findByCategory' : '/api/books';
        return page<Book>(path, 'books', {
            query: { title: title || undefined, category: category || undefined, page: number, size }, signal
        });
    },
    book: (id: number, signal: AbortSignal) => request<Book>(`/api/books/${id}`, { signal }),
    ratings: (bookId: number, signal: AbortSignal) =>
        request<RatingSummary>('/api/reviews/summary', { query: { bookId }, signal }),
    reviews: (bookId: number, number: number, signal: AbortSignal) =>
        page<Review>('/api/reviews/search/findByBookId', 'reviews', { query: { bookId, page: number, size: 10 }, signal }),
    reviewed: (bookId: number, token: AccessToken, signal: AbortSignal) =>
        request<boolean>('/api/reviews/secure/user/book', { query: { bookId }, token, signal }),
    review: (body: ReviewInput, token: AccessToken) =>
        request<void>('/api/reviews/secure', { method: 'POST', body, token, empty: true }),
    checkedOut: (bookId: number, token: AccessToken, signal: AbortSignal) =>
        request<boolean>('/api/books/secure/ischeckedout/byuser', { query: { bookId }, token, signal }),
    policy: (token: AccessToken, signal: AbortSignal) =>
        request<LoanPolicySummary>('/api/books/secure/loan-policy', { token, signal }),
    loans: (token: AccessToken, signal: AbortSignal) =>
        request<Loan[]>('/api/books/secure/currentloans', { token, signal }),
    checkout: (bookId: number, token: AccessToken) =>
        request<Book>('/api/books/secure/checkout', { query: { bookId }, method: 'PUT', token, loan: true }),
    changeLoan: (action: 'return' | 'renew/loan', bookId: number, token: AccessToken) =>
        request<void>(`/api/books/secure/${action}`, { query: { bookId }, method: 'PUT', token, loan: true, empty: true }),
    history: (number: number, token: AccessToken, signal: AbortSignal) =>
        page<History>('/api/histories/secure/mine', 'histories', { query: { page: number, size: 5 }, token, signal }),
    messages: (admin: boolean, number: number, token: AccessToken, signal: AbortSignal) =>
        page<Message>(admin ? '/api/messages/secure/admin/queue' : '/api/messages/secure/mine',
            'messages', { query: { page: number, size: 5 }, token, signal }),
    send: (body: { title: string; question: string }, token: AccessToken) =>
        request<void>('/api/messages/secure/add/message', { method: 'POST', body, token, empty: true }),
    answer: (body: { id: number; response: string }, token: AccessToken) =>
        request<void>('/api/messages/secure/admin/message', { method: 'PUT', body, token, empty: true }),
    addBook: (body: BookInput, token: AccessToken) =>
        request<void>('/api/admin/secure/add/book', { method: 'POST', body, token, empty: true }),
    stock: (action: 'increase' | 'decrease' | 'delete', bookId: number, token: AccessToken) => {
        const path: `/api/${string}` = action === 'delete' ? '/api/admin/secure/delete/book' : `/api/admin/secure/${action}/book/quantity`;
        return request<void>(path, { query: { bookId }, method: action === 'delete' ? 'DELETE' : 'PUT', token, empty: true });
    }
};
