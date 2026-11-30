import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useSession } from '../../Auth/Session';
import { api } from '../../lib/api';
import { useMutation, useResource } from '../../lib/useResource';
import { Cover, Empty, Feedback, LoadError, Loading, PageHeader, Pagination } from '../Utils/Screen';
import { LoanCard } from './components/LoanCard';

function CurrentLoans() {
    const { subject, token } = useSession();
    const loans = useResource(subject ?? '', signal => api.loans(token, signal));
    const mutation = useMutation();
    return <>
        <h2>Current loans</h2>
        <Feedback error={mutation.error} notice={mutation.notice} />
        {loans.result.state === 'loading' && <Loading label="Loading your loans…" />}
        {loans.result.state === 'error' && <LoadError error={loans.result.error} retry={loans.refresh} />}
        {loans.result.state === 'ready' && (loans.result.value.length > 0
            ? <div className="record-list">{loans.result.value.map(loan => <LoanCard key={loan.book.id} loan={loan}
                busy={mutation.busy || loans.refreshing}
                returnBook={bookId => void mutation.run(() => api.changeLoan('return', bookId, token), 'Book returned.', loans.refresh)}
                renewLoan={bookId => void mutation.run(() => api.changeLoan('renew/loan', bookId, token), 'Loan renewed.', loans.refresh)} />)}</div>
            : <Empty>You have no active loans. <Link to="/search">Browse the catalog</Link></Empty>)}
    </>;
}

function History() {
    const [page, setPage] = useState(0);
    const { subject, token } = useSession();
    const history = useResource(JSON.stringify([subject, page]), signal => api.history(page, token, signal));
    return <>
        <h2>Borrowing history</h2>
        {history.result.state === 'loading' && <Loading label="Loading your history…" />}
        {history.result.state === 'error' && <LoadError error={history.result.error} retry={history.refresh} />}
        {history.result.state === 'ready' && <>
            {history.result.value.items.length ? <ul className="record-list">{history.result.value.items.map(item =>
                <li className="surface record loan-card" key={item.id}>
                    <div className="small-cover"><Cover title={item.title} image={item.img} decorative /></div>
                    <div><h3>{item.title}</h3>{item.author && <p>{item.author}</p>}
                        <p className="compact">Borrowed <time dateTime={item.checkoutDate}>{item.checkoutDate}</time></p>
                        <p className="compact">Returned <time dateTime={item.returnedDate}>{item.returnedDate}</time></p>
                    </div>
                </li>)}</ul> : <Empty>You have no borrowing history yet.</Empty>}
            <Pagination page={history.result.value} change={setPage} />
        </>}
    </>;
}

export function ShelfPage() {
    const [search] = useSearchParams();
    const history = search.get('view') === 'history';
    return <section className="shell page">
        <PageHeader title="My shelf" description="Manage active loans or look up books you’ve returned." />
        <nav className="section-nav" aria-label="Shelf views">
            <Link to="/shelf" aria-current={history ? undefined : 'page'}>Current loans</Link>
            <Link to="/shelf?view=history" aria-current={history ? 'page' : undefined}>Borrowing history</Link>
        </nav>
        {history ? <History /> : <CurrentLoans />}
    </section>;
}
