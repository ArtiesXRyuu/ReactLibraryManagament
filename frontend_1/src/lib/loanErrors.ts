import { privateRequestError } from './apiSecurity';

export async function loanErrorMessage(response: Response): Promise<string> {
    if (response.status === 409) {
        const problem = await response.json().catch(() => null);
        if (problem?.detail === 'Active loan limit reached') {
            return 'Your active loan limit has been reached. Return a book before borrowing another.';
        }
        if (problem?.detail === 'Overdue loans cannot be renewed') {
            return 'This loan is overdue and cannot be renewed. You can still return the book.';
        }
        return 'This loan could not be changed. Check the current loan or inventory before trying again.';
    }
    return privateRequestError(response.status).message;
}
