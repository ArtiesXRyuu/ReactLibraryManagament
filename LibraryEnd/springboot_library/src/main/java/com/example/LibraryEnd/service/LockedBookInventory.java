package com.example.LibraryEnd.service;

import com.example.LibraryEnd.entity.Book;
import com.example.LibraryEnd.repository.BookRepository;
import com.example.LibraryEnd.repository.CheckoutRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
@Transactional(propagation = Propagation.MANDATORY)
public class LockedBookInventory {

    private final BookRepository books;
    private final CheckoutRepository checkouts;

    public LockedBookInventory(BookRepository books, CheckoutRepository checkouts) {
        this.books = books;
        this.checkouts = checkouts;
    }

    public Book lock(Long bookId, String missingMessage) {
        if (bookId == null || bookId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Book ID must be positive");
        }
        return books.findByIdForUpdate(bookId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, missingMessage));
    }

    public void requireConsistentStock(Book book) {
        long active = checkouts.countByBookId(book.getId());
        if (book.getCopies() - (long) book.getCopiesAvailable() != active) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory does not match active loans");
        }
    }
}
