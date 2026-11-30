import { Link } from 'react-router-dom';
import shelfPhoto from '../../Images/PublicImages/image-2.jpg';
import { api } from '../../lib/api';
import { useResource } from '../../lib/useResource';
import { SearchBook } from '../SearchBooksPage/components/SearchBook';
import { Empty, LoadError, Loading, categories } from '../Utils/Screen';

export function HomePage() {
    const books = useResource('home-books', signal => api.books('', '', 0, 4, signal));
    return <>
        <section className="shell home-hero">
            <div className="hero-content">
                <h1>Find your next read.</h1>
                <p>Explore the library catalog, check what’s available, and keep track of the books you borrow.</p>
                <Link className="btn btn-primary" to="/search">Explore the catalog <span aria-hidden="true">→</span></Link>
            </div>
            <img src={shelfPhoto} alt="Books lined up on a library shelf" fetchPriority="high" />
        </section>
        <section className="shell home-section" aria-labelledby="browse-heading">
            <div className="section-heading">
                <h2 id="browse-heading">From the catalog</h2>
                <Link to="/search">View all books <span aria-hidden="true">→</span></Link>
            </div>
            {books.result.state === 'loading' && <Loading label="Loading books…" />}
            {books.result.state === 'error' && <LoadError error={books.result.error} retry={books.refresh} />}
            {books.result.state === 'ready' && (books.result.value.items.length
                ? <div className="book-grid">{books.result.value.items.map(book => <SearchBook key={book.id} book={book} />)}</div>
                : <Empty>The library catalog is empty.</Empty>)}
            <div className="category-row" aria-label="Browse by category">
                {categories.map(([code, label]) => <Link className="filter-link" key={code}
                    to={`/search?${new URLSearchParams({ category: code })}`}>{label}</Link>)}
            </div>
        </section>
    </>;
}
