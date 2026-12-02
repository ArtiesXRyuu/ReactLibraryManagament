import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, expect, it, vi } from 'vitest';
import { App } from './App';
import { SessionContext, safeReturnTo, type Session } from './Auth/Session';

const session = (subject?: string, admin = false): Session => ({
    subject, configured: true, admin, loading: false, checkingAdmin: false, error: false,
    token: async () => 'fixture-token', signIn: async () => {}, signOut: async () => {}
});
function location(path: string, auth = session()) {
    return <MemoryRouter initialEntries={[path]}><SessionContext.Provider value={auth}>
        <App />
    </SessionContext.Provider></MemoryRouter>;
}
function hal<T>(collection: string, items: T[]) {
    return Response.json({
        _embedded: { [collection]: items }, page: { number: 0, size: 12, totalElements: items.length, totalPages: 1 }
    });
}
afterEach(() => vi.unstubAllGlobals());

it('gates private routes, checks admin access, and handles invalid book URLs', () => {
    const { unmount } = render(location('/admin', session('member')));
    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeVisible();
    expect(screen.queryByRole('link', { name: 'Administration' })).not.toBeInTheDocument();
    unmount();
    const anonymous = render(location('/shelf?view=history'));
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    expect(safeReturnTo('/shelf?view=history')).toBe('/shelf?view=history');
    for (const untrusted of ['https://outside.example/', '//outside.example/', '/\\outside.example/', '/login/callback']) {
        expect(safeReturnTo(untrusted)).toBe('/shelf');
    }
    anonymous.unmount();
    render(location('/checkout/not-a-number'));
    expect(screen.getByRole('heading', { name: 'Book unavailable' })).toBeVisible();
});

it('shows a catalog result and never replaces it with a racing stale title response', async () => {
    const user = userEvent.setup();
    let obsolete: { resolve: (response: Response) => void; signal?: AbortSignal | null } | undefined;
    const send = vi.fn<typeof fetch>().mockImplementation((input, options) => {
        const title = new URL(String(input)).searchParams.get('title');
        if (title === 'old query') return new Promise(resolve => { obsolete = { resolve, signal: options?.signal }; });
        return Promise.resolve(hal('books', title === 'Işığın İzi +' ? [{ id: 3, title, copiesAvailable: 2 }] : []));
    });
    vi.stubGlobal('fetch', send);
    render(location('/search'));
    const input = screen.getByRole('searchbox', { name: 'Book title' });
    await user.type(input, 'old query');
    await user.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(obsolete).toBeDefined());
    await user.clear(input);
    await user.type(input, 'Işığın İzi +');
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByRole('link', { name: 'Işığın İzi +' })).toHaveAttribute('href', '/checkout/3');
    expect(obsolete?.signal?.aborted).toBe(true);
    await act(async () => obsolete?.resolve(hal('books', [{ id: 4, title: 'Stale book' }])));
    expect(screen.queryByText('Stale book')).not.toBeInTheDocument();
    expect(screen.getByText('1 book')).toBeVisible();
});

it('shows book details and distinguishes unrated books from zero-average books', async () => {
    const send = vi.fn<typeof fetch>().mockImplementation(input => {
        const url = new URL(String(input));
        return Promise.resolve(Response.json(url.pathname.endsWith('/summary') ? { average: 0, count: 1 }
            : { id: 7, title: 'Işığın İzi', author: 'Çağdaş', copies: 1, copiesAvailable: 0 }));
    });
    vi.stubGlobal('fetch', send);
    render(location('/checkout/7'));
    expect(await screen.findByRole('heading', { name: 'Işığın İzi' })).toBeVisible();
    expect(screen.getByText('0.00 / 5')).toBeVisible();
    expect(screen.getByRole('link', { name: '1 rating' })).toHaveAttribute('href', '/reviewlist/7');
    expect(screen.queryByText('No ratings yet')).not.toBeInTheDocument();
});

it('submits a message once while pending and refreshes the replies', async () => {
    const user = userEvent.setup();
    let completed = false;
    let finish: (() => void) | undefined;
    const send = vi.fn<typeof fetch>().mockImplementation((_, options) => {
        if (options?.method === 'POST') return new Promise(resolve => {
            finish = () => { completed = true; resolve(new Response(null, { status: 200 })); };
        });
        return Promise.resolve(hal('messages', completed
            ? [{ id: 1, title: 'Opening hours', question: 'When do you open?', response: 'At 9.', closed: true }]
            : []));
    });
    vi.stubGlobal('fetch', send);
    render(location('/messages', session('member')));
    await screen.findByText(/haven’t sent/);
    await user.type(screen.getByLabelText('Subject'), 'Opening hours');
    await user.type(screen.getByLabelText('Message'), 'When do you open?');
    const button = screen.getByRole('button', { name: 'Send message' });
    await user.click(button);
    expect(button).toBeDisabled();
    await user.click(button);
    expect(send.mock.calls.filter(([, options]) => options?.method === 'POST')).toHaveLength(1);
    await act(async () => finish?.());
    expect(await screen.findByText('At 9.')).toBeVisible();
    expect(screen.getByText('Your message was sent.')).toBeVisible();
    expect(screen.getByLabelText('Subject')).toHaveValue('');
});

it('drops private data immediately when the signed-in subject changes', async () => {
    let pending: ((response: Response) => void) | undefined;
    const send = vi.fn<typeof fetch>()
        .mockResolvedValueOnce(hal('messages', [{ id: 1, title: 'Private earlier message', question: 'Text', closed: false }]))
        .mockImplementation(() => new Promise(resolve => { pending = resolve; }));
    vi.stubGlobal('fetch', send);
    const { rerender } = render(location('/messages', session('first-user')));
    expect(await screen.findByText('Private earlier message')).toBeVisible();
    rerender(location('/messages', session('second-user')));
    expect(screen.queryByText('Private earlier message')).not.toBeInTheDocument();
    await waitFor(() => expect(pending).toBeDefined());
    await act(async () => pending?.(hal('messages', [])));
    expect(await screen.findByText(/haven’t sent/)).toBeVisible();
});

it('lets an administrator answer a message and refresh the open queue', async () => {
    const user = userEvent.setup();
    let answered = false;
    const send = vi.fn<typeof fetch>().mockImplementation((input, options) => {
        if (options?.method === 'PUT') {
            expect(String(input)).toContain('/api/messages/secure/admin/message');
            expect(options.body).toBe('{"id":4,"response":"Open at nine"}');
            answered = true;
            return Promise.resolve(new Response(null, { status: 200 }));
        }
        return Promise.resolve(hal('messages', answered ? [] : [{ id: 4, title: 'Library hours', question: 'When?', closed: false }]));
    });
    vi.stubGlobal('fetch', send);
    render(location('/admin?view=queue', session('admin', true)));
    await user.type(await screen.findByLabelText('Reply'), 'Open at nine');
    await user.click(screen.getByRole('button', { name: 'Send reply and close' }));
    expect(await screen.findByText('There are no open messages.')).toBeVisible();
    expect(screen.getByText('Reply sent and message closed.')).toBeVisible();
});

it('adds an administrator book using validated form fields and lets the server set availability', async () => {
    const user = userEvent.setup();
    const send = vi.fn<typeof fetch>().mockResolvedValue(new Response(null, { status: 200 }));
    vi.stubGlobal('fetch', send);
    render(location('/admin', session('admin', true)));
    const button = screen.getByRole('button', { name: 'Add book' });
    await user.click(button);
    expect(send).not.toHaveBeenCalled();
    await user.type(screen.getByLabelText('Title'), 'İstanbul');
    await user.type(screen.getByLabelText('Author'), 'Çağdaş');
    await user.selectOptions(screen.getByLabelText('Category'), 'FE');
    await user.type(screen.getByLabelText('Description'), 'A new book');
    const copies = screen.getByLabelText('Total copies');
    await user.clear(copies);
    await user.type(copies, '2');
    await user.click(button);
    expect(await screen.findByText('Book added to the catalog.')).toBeVisible();
    const [url, options] = send.mock.calls[0];
    expect(new URL(String(url)).pathname).toBe('/api/admin/secure/add/book');
    expect(JSON.parse(String(options?.body))).toEqual({
        title: 'İstanbul', author: 'Çağdaş', category: 'FE', description: 'A new book', copies: 2
    });
    expect(screen.getByLabelText('Title')).toHaveValue('');
});

it('allows a zero rating, refreshes the book summary, and prevents a further submission', async () => {
    const user = userEvent.setup();
    let reviewed = false;
    const send = vi.fn<typeof fetch>().mockImplementation((input, options) => {
        const path = new URL(String(input)).pathname;
        if (path === '/api/reviews/secure' && options?.method === 'POST') {
            expect(JSON.parse(String(options.body))).toEqual({ bookId: 9, rating: 0, reviewDescription: 'Private' });
            reviewed = true;
            return Promise.resolve(new Response(null, { status: 200 }));
        }
        if (path.endsWith('/summary')) {
            return Promise.resolve(Response.json(reviewed ? { count: 1, average: 0 } : { count: 0, average: null }));
        }
        if (path.endsWith('/loan-policy')) return Promise.resolve(Response.json({
            category: 'STANDARD', loanDays: 7, maxActiveLoans: 5, activeLoans: 0, remainingCapacity: 5
        }));
        if (path.endsWith('/byuser')) return Promise.resolve(Response.json(false));
        if (path.endsWith('/user/book')) return Promise.resolve(Response.json(reviewed));
        return Promise.resolve(Response.json({ id: 9, title: 'Book to rate', copies: 1, copiesAvailable: 1 }));
    });
    vi.stubGlobal('fetch', send);
    render(location('/checkout/9', session('reader')));
    expect(await screen.findByText('No ratings yet')).toBeVisible();
    await user.selectOptions(await screen.findByLabelText('Rating out of 5'), '0');
    await user.type(screen.getByLabelText('Private notes (optional)'), 'Private');
    await user.click(screen.getByRole('button', { name: 'Submit rating' }));
    expect(await screen.findByText('Thank you for your review.')).toBeVisible();
    expect(await screen.findByText('0.00 / 5')).toBeVisible();
    expect(screen.queryByRole('button', { name: 'Submit rating' })).not.toBeInTheDocument();
});

it('renders catalog text literally and keeps unrecognized cover formats out of the image source', async () => {
    const description = 'The catalog preserved <em>this notation</em> as written.';
    vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockImplementation(input => Promise.resolve(
        new URL(String(input)).pathname.endsWith('/summary')
            ? Response.json({ count: 0, average: null })
            : Response.json({ id: 9, title: 'Literal text', description, img: 'data:text/plain,cover' })
    )));
    const { container } = render(location('/checkout/9'));
    expect(await screen.findByText(description)).toBeVisible();
    expect(container.querySelector('em')).toBeNull();
    expect(screen.queryByRole('img')).not.toBeInTheDocument();
});

it('refreshes the shelf after return and renders history for the current session', async () => {
    let returned = false;
    const user = userEvent.setup();
    vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockImplementation((input, options) => {
        const path = new URL(String(input)).pathname;
        if (options?.method === 'PUT') {
            expect(path).toBe('/api/books/secure/return');
            returned = true;
            return Promise.resolve(new Response(null, { status: 200 }));
        }
        if (path.endsWith('/mine')) {
            return Promise.resolve(hal('histories', [{
                id: 1, title: 'Shelf fixture', checkoutDate: '2026-11-01', returnedDate: '2026-11-03'
            }]));
        }
        return Promise.resolve(Response.json(returned ? [] : [{
            book: { id: 9, title: 'Shelf fixture' }, dueDate: '2026-11-07', daysLeft: 4
        }]));
    }));
    render(location('/shelf', session('shelf-reader')));
    expect(await screen.findByRole('heading', { name: 'Shelf fixture' })).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Return book' }));
    expect(await screen.findByText('You have no active loans.', { exact: false })).toBeVisible();
    await user.click(screen.getByRole('link', { name: 'Borrowing history' }));
    expect(await screen.findByRole('heading', { name: 'Shelf fixture' })).toBeVisible();
    expect(screen.getByText('2026-11-03')).toHaveAttribute('datetime', '2026-11-03');
});
