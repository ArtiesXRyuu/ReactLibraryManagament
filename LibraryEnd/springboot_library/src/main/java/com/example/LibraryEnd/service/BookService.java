package com.example.LibraryEnd.service;

import java.time.LocalDate;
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
    private final LoanPolicy policy;

    public BookService(BookRepository books, CheckoutRepository checkouts, HistoryRepository histories,
                       LockedBookInventory inventory, LoanPolicy policy) {
        this.books = books;
        this.checkouts = checkouts;
        this.histories = histories;
        this.inventory = inventory;
        this.policy = policy;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Book checkoutBook(String userEmail, Long bookId, LoanPolicy.Category category) {
        checkouts.lockSubject(userEmail);
        Book book = inventory.lock(bookId, "Book not found");
        if (checkouts.findByUserEmailAndBookId(userEmail, bookId) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Book is already checked out by this user");
        }
        policy.requireCapacity(checkouts.countForSubject(userEmail));
        inventory.requireConsistentStock(book);
        if (book.getCopiesAvailable() == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No available copy");
        }

        LocalDate today = policy.today();
        book.setCopiesAvailable(book.getCopiesAvailable() - 1);
        checkouts.save(new Checkout(userEmail, today.toString(), policy.dueDate(category, today).toString(), bookId));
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
        LocalDate today = policy.today();
        return books.findBooksByBookIds(List.copyOf(loans.keySet())).stream()
                .map(book -> {
                    String due = loans.get(book.getId()).getReturnDate();
                    return new ShelfCurrentLoansResponse(book, policy.daysLeft(LocalDate.parse(due), today), due);
                })
                .toList();
    }

    public LoanPolicy.Summary loanPolicy(String userEmail, LoanPolicy.Category category) {
        return policy.summary(category, checkouts.countForSubject(userEmail));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void returnBook(String userEmail, Long bookId) {
        checkouts.lockSubject(userEmail);
        Book book = inventory.lock(bookId, ACTIVE_LOAN_NOT_FOUND);
        Checkout checkout = requireOwnedLoan(userEmail, bookId);
        inventory.requireConsistentStock(book);

        book.setCopiesAvailable(book.getCopiesAvailable() + 1);
        histories.save(new History(userEmail, checkout.getCheckoutDate(), policy.today().toString(),
                book.getTitle(), book.getAuthor(), book.getDescription(), book.getImg()));
        checkouts.delete(checkout);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void renewLoan(String userEmail, Long bookId, LoanPolicy.Category category) {
        inventory.lock(bookId, ACTIVE_LOAN_NOT_FOUND);
        Checkout checkout = requireOwnedLoan(userEmail, bookId);
        checkout.setReturnDate(policy.renewedDueDate(category, LocalDate.parse(checkout.getReturnDate())).toString());
    }

    private Checkout requireOwnedLoan(String userEmail, Long bookId) {
        Checkout checkout = checkouts.findByUserEmailAndBookId(userEmail, bookId);
        if (checkout == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ACTIVE_LOAN_NOT_FOUND);
        }
        return checkout;
    }
}
