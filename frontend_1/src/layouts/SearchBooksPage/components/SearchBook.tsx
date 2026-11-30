import { Link } from 'react-router-dom';
import type Book from '../../../models/BookModel';
import { Cover, categoryName } from '../../Utils/Screen';

export function SearchBook({ book }: { book: Book }) {
    return <article className="catalog-card">
        <Link className="book-art" to={`/checkout/${book.id}`} tabIndex={-1} aria-hidden="true">
            <Cover title={book.title} image={book.img} decorative />
        </Link>
        <div className="catalog-card-body">
            {book.category && <span className="category">{categoryName(book.category)}</span>}
            <h3><Link to={`/checkout/${book.id}`}>{book.title}</Link></h3>
            {book.author && <p className="muted">{book.author}</p>}
            <p className="availability">{(book.copiesAvailable ?? 0) > 0
                ? `${book.copiesAvailable} available` : 'Currently unavailable'}</p>
        </div>
    </article>;
}
