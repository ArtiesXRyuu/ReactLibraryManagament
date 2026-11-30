import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, NavLink, Navigate, Route, Routes, useLocation, useSearchParams } from 'react-router-dom';
import { safeReturnTo, useSession } from './Auth/Session';
import { BookCheckoutPage } from './layouts/BookCheckoutPage/BookCheckoutPage';
import { ReviewListPage } from './layouts/BookCheckoutPage/ReviewListPage/ReviewListPage';
import { HomePage } from './layouts/HomePage/HomePage';
import { ManageLibraryPage } from './layouts/ManageLibraryPage/ManageLibraryPage';
import { MessagesPage } from './layouts/MessagesPage/MessagesPage';
import { SearchBooksPage } from './layouts/SearchBooksPage/SearchBooksPage';
import { ShelfPage } from './layouts/ShelfPage/ShelfPage';
import { Feedback, LibraryIcon, Loading, NotFound, PageHeader } from './layouts/Utils/Screen';
import { useMutation } from './lib/useResource';

function Navbar() {
    const session = useSession();
    const signout = useMutation();
    const [open, setOpen] = useState(false);
    const { pathname } = useLocation();
    useEffect(() => { setOpen(false); }, [pathname]);
    return <header className="site-header">
        <a className="skip-link" href="#main">Skip to content</a>
        <nav className="shell site-nav" aria-label="Main navigation">
            <Link to="/home" className="brand"><span className="brand-symbol"><LibraryIcon /></span> Demo Library</Link>
            <button type="button" className="btn menu-toggle" aria-controls="nav-links" aria-expanded={open}
                onClick={() => setOpen(value => !value)}>Menu</button>
            <div className={`nav-links ${open ? 'nav-open' : ''}`} id="nav-links">
                <NavLink to="/home">Home</NavLink>
                <NavLink to="/search">Catalog</NavLink>
                {session.subject && <>
                    <NavLink to="/shelf">My shelf</NavLink>
                    <NavLink to="/messages">Messages</NavLink>
                </>}
                {session.admin && <NavLink to="/admin">Administration</NavLink>}
                <span className="nav-spacer" />
                {session.subject
                    ? <button className="btn btn-outline-secondary" disabled={signout.busy} onClick={() => {
                        void signout.run(async () => {
                            try { await session.signOut(); }
                            catch { throw new Error('Sign-out could not be completed.'); }
                        }, '');
                    }}>Sign out</button>
                    : <Link className="btn btn-outline-secondary" to="/login">Sign in</Link>}
            </div>
        </nav>
        {signout.error && <div className="shell"><Feedback error={signout.error} /></div>}
    </header>;
}

function Protected({ children, admin = false }: { children: ReactNode; admin?: boolean }) {
    const { subject, loading, checkingAdmin, admin: allowed } = useSession();
    const { pathname, search } = useLocation();
    if (loading || (admin && checkingAdmin)) return <div className="shell page"><Loading label="Checking your session…" /></div>;
    if (!subject) return <Navigate replace to={`/login?${new URLSearchParams({ next: pathname + search })}`} />;
    if (admin && !allowed) return <div className="shell page">
        <PageHeader title="Access denied" description="An administrator account is required." />
        <Link to="/search" className="btn btn-primary">Browse the catalog</Link>
    </div>;
    return <div key={subject}>{children}</div>;
}

function LoginPage({ callback = false }: { callback?: boolean }) {
    const session = useSession();
    const [query] = useSearchParams();
    const next = safeReturnTo(query.get('next'));
    const login = useMutation();
    if (session.subject && !callback) return <Navigate to={next} replace />;
    return <section className="shell page">
        <div className="surface login-panel">
            <PageHeader title="Sign in" description="Sign in to borrow books, view your shelf, and contact the library." />
            {(session.loading || login.busy) && <Loading label="Connecting to the identity provider…" />}
            {(session.error || (callback && !session.loading)) && <Feedback error="Sign-in could not be completed. Please start again." />}
            {!session.configured && <p>Sign-in is unavailable in this environment.</p>}
            <Feedback error={login.error} />
            <div className="action-row">
                {session.configured && <button className="btn btn-primary" disabled={session.loading || login.busy}
                    onClick={() => void login.run(async () => {
                        try { await session.signIn(next); }
                        catch { throw new Error('Sign-in could not be started.'); }
                    }, '')}>Continue to sign in</button>}
                <Link to="/search" className="btn btn-outline-secondary">Browse books</Link>
            </div>
        </div>
    </section>;
}

export function App() {
    const { pathname } = useLocation();
    const previousPath = useRef(pathname);
    useEffect(() => {
        if (previousPath.current !== pathname) document.getElementById('main')?.focus();
        previousPath.current = pathname;
    }, [pathname]);

    return <div className="site-frame">
        <Navbar />
        <main id="main" tabIndex={-1}>
            <Routes>
                <Route path="/" element={<Navigate replace to="/home" />} />
                <Route path="/home" element={<HomePage />} />
                <Route path="/search" element={<SearchBooksPage />} />
                <Route path="/checkout/:bookId" element={<BookCheckoutPage />} />
                <Route path="/reviewlist/:bookId" element={<ReviewListPage />} />
                <Route path="/login" element={<LoginPage />} />
                <Route path="/login/callback" element={<LoginPage callback />} />
                <Route path="/shelf" element={<Protected><ShelfPage /></Protected>} />
                <Route path="/messages" element={<Protected><MessagesPage /></Protected>} />
                <Route path="/admin" element={<Protected admin><ManageLibraryPage /></Protected>} />
                <Route path="*" element={<NotFound />} />
            </Routes>
        </main>
        <footer className="site-footer">
            <div className="shell footer-inner"><Link className="brand" to="/home"><LibraryIcon /> Demo Library</Link>
                <Link to="/search">Browse the catalog</Link>
            </div>
        </footer>
    </div>;
}
