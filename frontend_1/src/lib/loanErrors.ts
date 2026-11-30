import { privateRequestError } from './apiSecurity';

export async function loanErrorMessage(response: Response): Promise<string> {
    if (response.status !== 409) return privateRequestError(response.status).message;
    const problem: { detail?: string } | null = await response.json().catch(() => null);
    switch (problem?.detail) {
        case 'Active loan limit reached':
            return 'Your active loan limit has been reached. Return a book before borrowing another.';
        case 'Overdue loans cannot be renewed':
            return 'This loan is overdue and cannot be renewed. You can still return the book.';
        default:
            return 'This loan could not be changed. Check the current loan or inventory before trying again.';
    }
}
