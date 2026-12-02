import { test, vi, expect } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { CheckoutAndReviewBox } from './CheckoutAndReviewBox';
import { LoanCard } from '../ShelfPage/components/LoanCard';
import { loanErrorMessage } from '../../lib/loanErrors';

test('checkout availability and display follow the server policy values', () => {
    const checkoutBook = vi.fn();
    const props = {book: {id: 1, title: 'Example', copies: 2, copiesAvailable: 1}, isAuthenticated: true, isCheckedOut: false, checkoutBook,
        isReviewLeft: true, submitReview: vi.fn()};
    const policy = {category: 'STUDENT' as const, loanDays: 27, activeLoans: 5, maxActiveLoans: 8, remainingCapacity: 3};
    const {rerender} = render(<MemoryRouter><CheckoutAndReviewBox {...props} loanPolicy={policy}/></MemoryRouter>);
    expect(screen.getByText('5/8')).toBeTruthy();
    expect(screen.getByText(/3 remaining · 27-day loan period/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {name: 'Checkout'}));
    expect(checkoutBook).toHaveBeenCalledTimes(1);

    rerender(<MemoryRouter><CheckoutAndReviewBox {...props}
        loanPolicy={{...policy, activeLoans: 8, remainingCapacity: 0}}/></MemoryRouter>);
    expect(screen.queryByRole('button', {name: 'Checkout'})).toBeNull();
    expect(screen.getByText(/too many books checked out/i)).toBeTruthy();
});

test('shelf renders the persisted due date without a client-side weekend adjustment', () => {
    const {container} = render(<MemoryRouter><LoanCard renewLoan={vi.fn()} returnBook={vi.fn()}
        loan={{book: {id: 1, title: 'Example', img: 'data:image/png;base64,AA=='},
            dueDate: '2024-03-02', daysLeft: -1}}/></MemoryRouter>);
    expect(container.querySelector('time')?.getAttribute('datetime')).toBe('2024-03-02');
    expect(screen.getByText('Past due by 1 day.')).toBeTruthy();
});

test('limit and overdue conflicts have separate safe messages', async () => {
    const response = (detail: string) => ({status: 409, json: async () => ({detail})} as Response);
    expect(await loanErrorMessage(response('Active loan limit reached'))).toMatch(/return a book/i);
    expect(await loanErrorMessage(response('Overdue loans cannot be renewed'))).toMatch(/overdue.*still return/i);
    expect(await loanErrorMessage(response('unexpected diagnostic'))).not.toContain('unexpected diagnostic');
});
