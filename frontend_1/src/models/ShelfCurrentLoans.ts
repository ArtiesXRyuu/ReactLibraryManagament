import BookModel from "./BookModel";

export default interface ShelfCurrentLoans {
    book: BookModel;
    daysLeft: number;
    dueDate: string;
}
