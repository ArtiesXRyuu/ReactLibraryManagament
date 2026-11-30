package com.example.LibraryEnd.service;

import com.example.LibraryEnd.entity.Book;
import com.example.LibraryEnd.repository.BookRepository;
import com.example.LibraryEnd.repository.CheckoutRepository;
import com.example.LibraryEnd.repository.ReviewRepository;
import com.example.LibraryEnd.requestmodels.AddBookRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class AdminService {

    private static final String BOOK_NOT_FOUND = "Book not found";

    private final BookRepository books;
    private final ReviewRepository reviews;
    private final CheckoutRepository checkouts;
    private final LockedBookInventory inventory;

    public AdminService(BookRepository books, ReviewRepository reviews, CheckoutRepository checkouts,
                        LockedBookInventory inventory) {
        this.books = books;
        this.reviews = reviews;
        this.checkouts = checkouts;
        this.inventory = inventory;
    }

    public void increaseBookQuantity(Long bookId) {
        Book book = inventory.lock(bookId, BOOK_NOT_FOUND);
        inventory.requireConsistentStock(book);
        if (book.getCopies() == Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory is at its capacity");
        }
        book.setCopiesAvailable(book.getCopiesAvailable() + 1);
        book.setCopies(book.getCopies() + 1);
    }

    public void decreaseBookQuantity(Long bookId) {
        Book book = inventory.lock(bookId, BOOK_NOT_FOUND);
        inventory.requireConsistentStock(book);
        if (book.getCopiesAvailable() == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No available copy to remove");
        }
        book.setCopiesAvailable(book.getCopiesAvailable() - 1);
        book.setCopies(book.getCopies() - 1);
    }

    public void postBook(AddBookRequest request) {
        if (request.getTitle() == null || request.getTitle().isBlank() || request.getCopies() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A title and nonnegative inventory are required");
        }
        Book book = new Book();
        book.setTitle(request.getTitle());
        book.setAuthor(request.getAuthor());
        book.setDescription(request.getDescription());
        book.setCopies(request.getCopies());
        book.setCopiesAvailable(request.getCopies());
        book.setCategory(request.getCategory());
        book.setImg(request.getImg());
        books.save(book);
    }

    public void deleteBook(Long bookId) {
        Book book = inventory.lock(bookId, BOOK_NOT_FOUND);
        if (checkouts.existsByBookId(bookId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Book has active loans");
        }
        inventory.requireConsistentStock(book);
        reviews.deleteAllByBookId(bookId);
        books.delete(book);
    }
}
