import { Link } from 'react-router-dom';
import type Book from '../../models/BookModel';
import type { LoanPolicySummary } from '../../models/LoanPolicySummary';
import { Feedback } from '../Utils/Screen';
import { LeaveAReview } from '../Utils/LeaveAReview';

interface CheckoutBoxProps {
    book: Book;
    loanPolicy?: LoanPolicySummary;
    loanError?: string;
    isAuthenticated?: boolean;
    isCheckedOut: boolean;
    checkoutBook: () => void;
    isReviewLeft: boolean;
    submitReview: (rating: number, description: string) => void;
    busy?: boolean;
    notice?: string;
}

export function CheckoutAndReviewBox(props: CheckoutBoxProps) {
    const available = props.book.copiesAvailable ?? 0;
    const { loanPolicy, isAuthenticated, isCheckedOut, busy } = props;
    return <aside className="surface checkout-panel" aria-labelledby="checkout-title">
        <h2 id="checkout-title">Borrow this book</h2>
        <p className="availability">{available} available out of {props.book.copies ?? 0} copies</p>
        {isAuthenticated && loanPolicy && <>
            <p className="compact"><strong>{loanPolicy.activeLoans}/{loanPolicy.maxActiveLoans}</strong> books checked out</p>
            <p className="muted">{loanPolicy.remainingCapacity} remaining · {loanPolicy.loanDays}-day loan period</p>
        </>}
        <Feedback error={props.loanError} notice={props.notice} />
        {!isAuthenticated
            ? <Link to={`/login?${new URLSearchParams({ next: `/checkout/${props.book.id}` })}`} className="btn btn-primary">
                Sign in to borrow or rate
            </Link>
            : isCheckedOut ? <Link to="/shelf" className="btn btn-outline-secondary">View your loan</Link>
            : loanPolicy && loanPolicy.remainingCapacity === 0 ? <p>Too many books checked out.</p>
            : available === 0 ? <p>No copies are currently available.</p>
            : loanPolicy && <button type="button" className="btn btn-primary" disabled={busy} onClick={props.checkoutBook}>Checkout</button>}
        {isAuthenticated && <div className="checkout-review">
            <h3>Rate this book</h3>
            {props.isReviewLeft ? <p>Thank you for your review.</p>
                : <LeaveAReview submitReview={props.submitReview} busy={busy} />}
        </div>}
    </aside>;
}
