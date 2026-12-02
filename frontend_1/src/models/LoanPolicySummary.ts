export interface LoanPolicySummary {
    category: 'STANDARD' | 'STUDENT' | 'ACADEMIC';
    loanDays: number;
    maxActiveLoans: number;
    activeLoans: number;
    remainingCapacity: number;
}
