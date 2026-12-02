import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import type { Page } from '../../lib/api';

export function PageHeader({ title, description }: { title: string; description?: string }) {
    return <header className="page-header"><h1>{title}</h1>{description && <p>{description}</p>}</header>;
}

export function Feedback({ error, notice }: { error?: string; notice?: string }) {
    return <>
        {error && <p className="feedback feedback-error" role="alert">{error}</p>}
        {notice && <p className="feedback feedback-success" role="status">{notice}</p>}
    </>;
}

export function Loading({ label = 'Loading…' }: { label?: string }) {
    return <div className="state-panel" role="status">{label}</div>;
}

export function Empty({ children }: { children: ReactNode }) {
    return <div className="state-panel">{children}</div>;
}

export function LoadError({ error, retry }: { error: Error; retry: () => void }) {
    return <div className="state-panel"><Feedback error={error.message} />
        <button className="btn btn-outline-secondary" type="button" onClick={retry}>Try again</button>
    </div>;
}

export function Pagination({ page, change }: { page: Page<unknown>; change: (page: number) => void }) {
    if (page.totalPages <= 1 && page.number === 0) return null;
    return <nav className="pagination-bar" aria-label="Pagination">
        <button className="btn btn-outline-secondary" disabled={page.number === 0}
            onClick={() => change(page.number - 1)}>Previous</button>
        <span aria-live="polite">Page {page.number + 1}{page.totalPages > 0 && ` of ${page.totalPages}`}</span>
        <button className="btn btn-outline-secondary" disabled={page.number + 1 >= page.totalPages}
            onClick={() => change(page.number + 1)}>Next</button>
    </nav>;
}

export function Cover({ image, title, decorative = false }: { image?: string | null; title: string; decorative?: boolean }) {
    const safeImage = image && /^data:image\/(?:png|jpeg|gif|webp);base64,[A-Za-z0-9+/]+={0,2}$/.test(image);
    return safeImage
        ? <img className="book-cover" src={image} alt={decorative ? '' : `Cover of ${title}`} />
        : <div className="book-cover cover-placeholder" aria-hidden="true"><LibraryIcon /><span>{title}</span></div>;
}

export function LibraryIcon() {
    return <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor"
        strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
        <path d="M3 5.5c3.5-.8 6.5-.2 9 2 2.5-2.2 5.5-2.8 9-2v13c-3.5-.8-6.5-.2-9 2-2.5-2.2-5.5-2.8-9-2zM12 7.5v13" />
    </svg>;
}

export function NotFound({ book = false }: { book?: boolean }) {
    return <section className="shell page">
        <PageHeader title={book ? 'Book unavailable' : 'Page not found'} description={
            book ? 'This book is no longer in the catalog.' : 'Check the address or choose another page.'
        } />
        <Link className="btn btn-primary" to="/search">Browse the catalog</Link>
    </section>;
}

export const categories = Object.entries({
    FE: 'Front End', BE: 'Back End', Data: 'Data', DevOps: 'DevOps'
});
export const categoryName = (code?: string | null) => categories.find(([key]) => key === code)?.[1] || code;
export function bookIdFromPath(value?: string): number | undefined {
    const id = Number(value);
    return value && /^\d+$/.test(value) && Number.isSafeInteger(id) && id > 0 ? id : undefined;
}
