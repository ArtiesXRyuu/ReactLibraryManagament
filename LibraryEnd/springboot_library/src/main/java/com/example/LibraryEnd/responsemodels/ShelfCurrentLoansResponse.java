package com.example.LibraryEnd.responsemodels;

import com.example.LibraryEnd.entity.Book;

public record ShelfCurrentLoansResponse(Book book, int daysLeft, String dueDate) {
}
