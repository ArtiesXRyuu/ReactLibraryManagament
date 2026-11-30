package com.example.LibraryEnd.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.example.LibraryEnd.entity.Book;
import com.example.LibraryEnd.entity.Checkout;
import com.example.LibraryEnd.entity.History;
import com.example.LibraryEnd.repository.BookRepository;
import com.example.LibraryEnd.repository.CheckoutRepository;
import com.example.LibraryEnd.repository.HistoryRepository;
import com.example.LibraryEnd.responsemodels.ShelfCurrentLoansResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class BookService {

    private static final String ACTIVE_LOAN_NOT_FOUND = "Active loan not found";

    private final BookRepository books;
    private final CheckoutRepository checkouts;
    private final HistoryRepository histories;
    private final LockedBookInventory inventory;

    public BookService(BookRepository books, CheckoutRepository checkouts, HistoryRepository histories,
                       LockedBookInventory inventory) {
        this.books = books;
        this.checkouts = checkouts;
        this.histories = histories;
        this.inventory = inventory;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Book checkoutBook(String userEmail, Long bookId) {
        Book book = inventory.lock(bookId, "Book not found");
        if (checkouts.findByUserEmailAndBookId(userEmail, bookId) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Book is already checked out by this user");
        }
        inventory.requireConsistentStock(book);
        if (book.getCopiesAvailable() == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No available copy");
        }

        LocalDate today = LocalDate.now();
        book.setCopiesAvailable(book.getCopiesAvailable() - 1);
        checkouts.save(new Checkout(userEmail, today.toString(), today.plusDays(7).toString(), bookId));
        return book;
    }

    public boolean checkoutBookByUser(String userEmail, Long bookId) {
        return checkouts.findByUserEmailAndBookId(userEmail, bookId) != null;
    }

    public int currentLoansCount(String userEmail) {
        return checkouts.countForSubject(userEmail);
    }

    public List<ShelfCurrentLoansResponse> currentLoans(String userEmail) {
        Map<Long, Checkout> loans = new HashMap<>();
        for (Checkout checkout : checkouts.findBooksByUserEmail(userEmail)) {
            loans.put(checkout.getBookId(), checkout);
        }
        if (loans.isEmpty()) {
            return List.of();
        }
        LocalDate today = LocalDate.now();
        return books.findBooksByBookIds(List.copyOf(loans.keySet())).stream()
                .map(book -> new ShelfCurrentLoansResponse(book, daysLeft(loans.get(book.getId()), userEmail, today)))
                .toList();
    }

    private static int daysLeft(Checkout checkout, String userEmail, LocalDate today) {
        LocalDate due = LocalDate.parse(checkout.getReturnDate());
        if (due.getDayOfWeek() == DayOfWeek.SATURDAY) {
            due = due.plusDays(2);
        } else if (due.getDayOfWeek() == DayOfWeek.SUNDAY) {
            due = due.plusDays(1);
        }
        long remaining = ChronoUnit.DAYS.between(today, due);
        // Preserve the legacy policy expression until subject/role rules are defined.
        if (userEmail == "S") {
            remaining += 20;
        } else if (userEmail == "A") {
            remaining += 30;
        }
        return (int) remaining;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void returnBook(String userEmail, Long bookId) {
        Book book = inventory.lock(bookId, ACTIVE_LOAN_NOT_FOUND);
        Checkout checkout = requireOwnedLoan(userEmail, bookId);
        inventory.requireConsistentStock(book);

        book.setCopiesAvailable(book.getCopiesAvailable() + 1);
        histories.save(new History(userEmail, checkout.getCheckoutDate(), LocalDate.now().toString(),
                book.getTitle(), book.getAuthor(), book.getDescription(), book.getImg()));
        checkouts.delete(checkout);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void renewLoan(String userEmail, Long bookId) {
        inventory.lock(bookId, ACTIVE_LOAN_NOT_FOUND);
        Checkout checkout = requireOwnedLoan(userEmail, bookId);
        LocalDate today = LocalDate.now();
        if (!LocalDate.parse(checkout.getReturnDate()).isBefore(today)) {
            checkout.setReturnDate(today.plusDays(7).toString());
        }
    }

    private Checkout requireOwnedLoan(String userEmail, Long bookId) {
        Checkout checkout = checkouts.findByUserEmailAndBookId(userEmail, bookId);
        if (checkout == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ACTIVE_LOAN_NOT_FOUND);
        }
        return checkout;
    }
}
