import { Link } from 'react-router-dom';
import type Loan from '../../../models/ShelfCurrentLoans';
import { Cover } from '../../Utils/Screen';

export function LoanCard({ loan, busy, returnBook, renewLoan }: {
    loan: Loan;
    busy?: boolean;
    returnBook: (id: number) => void;
    renewLoan: (id: number) => void;
}) {
    const { book, daysLeft } = loan;
    const duration = `${Math.abs(daysLeft)} ${Math.abs(daysLeft) === 1 ? 'day' : 'days'}`;
    return <article className="surface record loan-card">
        <div className="small-cover"><Cover title={book.title} image={book.img} decorative /></div>
        <div>
            <h3><Link to={`/checkout/${book.id}`}>{book.title}</Link></h3>
            {book.author && <p className="compact muted">{book.author}</p>}
            <p className="compact">Due <time dateTime={loan.dueDate}>{loan.dueDate}</time></p>
            <p className={daysLeft < 0 ? 'overdue' : 'muted'}>{daysLeft < 0 ? `Past due by ${duration}.`
                : daysLeft === 0 ? 'Due today.' : `Due in ${duration}.`}</p>
            <div className="action-row">
                <button type="button" className="btn btn-primary" disabled={busy} onClick={() => returnBook(book.id)}>Return book</button>
                <button type="button" className="btn btn-outline-secondary" disabled={busy || daysLeft < 0}
                    onClick={() => renewLoan(book.id)}>{daysLeft < 0 ? 'Overdue loans cannot be renewed' : 'Renew loan'}</button>
            </div>
        </div>
    </article>;
}
