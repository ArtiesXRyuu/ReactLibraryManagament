import { useEffect, useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import { api } from '../../lib/api';
import { useResource } from '../../lib/useResource';
import { Empty, LoadError, Loading, PageHeader, Pagination, categories } from '../Utils/Screen';
import { SearchBook } from './components/SearchBook';

export function SearchBooksPage() {
    const [query, setQuery] = useSearchParams();
    const title = query.get('title')?.slice(0, 45).trim() ?? '';
    const category = query.get('category')?.slice(0, 11).trim() ?? '';
    const rawPage = Number(query.get('page') ?? 0);
    const page = Number.isInteger(rawPage) && rawPage >= 0 && rawPage <= 1000000 ? rawPage : 0;
    const [draft, setDraft] = useState(title);
    const books = useResource(JSON.stringify([title, category, page]),
        signal => api.books(title, category, page, 12, signal));
    useEffect(() => { setDraft(title); }, [title]);

    function change(search: string, filter: string, number = 0) {
        const next = new URLSearchParams();
        if (search.trim()) next.set('title', search.trim());
        if (filter) next.set('category', filter);
        if (number > 0) next.set('page', String(number));
        setQuery(next);
    }

    function submit(event: FormEvent) {
        event.preventDefault();
        change(draft, category);
    }

    return <section className="shell page">
        <PageHeader title="Library catalog" description="Search by title or browse a category." />
        <form className="surface search-form" onSubmit={submit} role="search" aria-label="Book catalog">
            <div><label htmlFor="title-search" className="form-label">Book title</label>
                <input id="title-search" className="form-control" type="search" placeholder="Search titles"
                    value={draft} maxLength={45} onChange={event => setDraft(event.target.value)} /></div>
            <div><label htmlFor="category-filter" className="form-label">Category</label>
                <select id="category-filter" className="form-select" value={category}
                    onChange={event => change(draft, event.target.value)}>
                    <option value="">All categories</option>
                    {category && !categories.some(([value]) => value === category) && <option value={category}>{category}</option>}
                    {categories.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                </select></div>
            <button className="btn btn-primary" type="submit">Search</button>
        </form>
        <h2 className="visually-hidden">Catalog results</h2>
        {books.result.state === 'loading' && <Loading label="Loading books…" />}
        {books.result.state === 'error' && <LoadError error={books.result.error} retry={books.refresh} />}
        {books.result.state === 'ready' && <>
            <p className="result-total" role="status">{books.result.value.totalElements} {books.result.value.totalElements === 1 ? 'book' : 'books'}</p>
            {books.result.value.items.length
                ? <div className="book-grid">{books.result.value.items.map(book => <SearchBook key={book.id} book={book} />)}</div>
                : <Empty>No books match this search. {title || category
                    ? <button className="btn btn-link" type="button" onClick={() => change('', '')}>Clear filters</button>
                    : null}</Empty>}
            <Pagination page={books.result.value} change={number => change(title, category, number)} />
        </>}
    </section>;
}
