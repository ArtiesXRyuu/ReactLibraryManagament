import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../Auth/Session';
import { ApiError, api } from '../../lib/api';
import { useMutation, useResource } from '../../lib/useResource';
import type Book from '../../models/BookModel';
import { Cover, LoadError, Loading, NotFound, bookIdFromPath, categoryName } from '../Utils/Screen';
import { CheckoutAndReviewBox } from './CheckoutAndReviewBox';

function SignedInCheckout({ book, refresh }: { book: Book; refresh: () => void }) {
    const { subject, token } = useSession();
    const state = useResource(JSON.stringify([subject, book.id]), async signal => {
        const [loanPolicy, isCheckedOut, isReviewLeft] = await Promise.all([
            api.policy(token, signal), api.checkedOut(book.id, token, signal), api.reviewed(book.id, token, signal)
        ]);
        return { loanPolicy, isCheckedOut, isReviewLeft };
    });
    const mutation = useMutation();
    function updated() {
        state.refresh();
        refresh();
    }
    if (state.result.state === 'loading') return <Loading label="Loading borrowing options…" />;
    if (state.result.state === 'error') return <LoadError error={state.result.error} retry={state.refresh} />;
    return <CheckoutAndReviewBox book={book} isAuthenticated {...state.result.value}
        busy={mutation.busy || state.refreshing} loanError={mutation.error} notice={mutation.notice}
        checkoutBook={() => void mutation.run(() => api.checkout(book.id, token), 'Book checked out.', updated)}
        submitReview={(rating, text) => void mutation.run(
            () => api.review({ bookId: book.id, rating, reviewDescription: text || undefined }, token),
            'Your rating was saved.', updated)} />;
}

function BookDetails({ id }: { id: number }) {
    const session = useSession();
    const data = useResource(String(id), async signal => {
        const book = await api.book(id, signal);
        const ratings = await api.ratings(id, signal);
        return { book, ratings };
    });
    if (data.result.state === 'loading') return <section className="shell page"><Loading label="Loading book details…" /></section>;
    if (data.result.state === 'error') {
        if (data.result.error instanceof ApiError && data.result.error.status === 404) return <NotFound book />;
        return <section className="shell page"><LoadError error={data.result.error} retry={data.refresh} /></section>;
    }
    const { book, ratings } = data.result.value;
    return <section className="shell page">
        <Link to="/search" className="back-link">← Back to catalog</Link>
        <div className="detail-grid">
            <div className="detail-cover"><Cover image={book.img} title={book.title} /></div>
            <div className="detail-copy">
                {book.category && <span className="category">{categoryName(book.category)}</span>}
                <h1>{book.title}</h1>
                {book.author && <p className="byline">By {book.author}</p>}
                <p className="rating-line">{ratings.average === null ? 'No ratings yet'
                    : <><strong>{ratings.average.toFixed(2)} / 5</strong> · <Link to={`/reviewlist/${id}`}>
                        {ratings.count} {ratings.count === 1 ? 'rating' : 'ratings'}</Link></>}</p>
                <h2>About the book</h2>
                <p className="preserve-text">{book.description || 'A description is unavailable.'}</p>
            </div>
            {session.loading ? <Loading label="Checking your session…" />
                : session.subject ? <SignedInCheckout key={session.subject} book={book} refresh={data.refresh} />
                : <CheckoutAndReviewBox book={book} isCheckedOut={false} isReviewLeft={false}
                    checkoutBook={() => undefined} submitReview={() => undefined} />}
        </div>
    </section>;
}

export function BookCheckoutPage() {
    const id = bookIdFromPath(useParams().bookId);
    return id === undefined ? <NotFound book /> : <BookDetails key={id} id={id} />;
}
