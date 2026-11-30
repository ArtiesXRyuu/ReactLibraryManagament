package com.example.LibraryEnd.controller;

import java.util.List;

import com.example.LibraryEnd.entity.Book;
import com.example.LibraryEnd.responsemodels.ShelfCurrentLoansResponse;
import com.example.LibraryEnd.service.BookService;
import com.example.LibraryEnd.service.LoanPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/books/secure")
public class BookController {

    private final BookService bookService;

    private final LoanPolicy policy;

    public BookController(BookService bookService, LoanPolicy policy) {
        this.bookService = bookService;
        this.policy = policy;
    }

    @GetMapping("/currentloans")
    public List<ShelfCurrentLoansResponse> currentLoans(JwtAuthenticationToken principal) {
        return bookService.currentLoans(principal.getName());
    }

    @GetMapping("/currentloans/count")
    public int currentLoansCount(JwtAuthenticationToken principal) {
        return bookService.currentLoansCount(principal.getName());
    }

    @GetMapping("/loan-policy")
    public LoanPolicy.Summary loanPolicy(JwtAuthenticationToken principal) {
        return bookService.loanPolicy(principal.getName(), category(principal));
    }

    @GetMapping("/ischeckedout/byuser")
    public Boolean checkoutBookByUser(JwtAuthenticationToken principal, @RequestParam Long bookId) {
        return bookService.checkoutBookByUser(principal.getName(), bookId);
    }

    @PutMapping("/checkout")
    public Book checkoutBook(JwtAuthenticationToken principal, @RequestParam Long bookId) {
        return bookService.checkoutBook(principal.getName(), bookId, category(principal));
    }

    @PutMapping("/return")
    public void returnBook(JwtAuthenticationToken principal, @RequestParam Long bookId) {
        bookService.returnBook(principal.getName(), bookId);
    }

    @PutMapping("/renew/loan")
    public void renewLoan(JwtAuthenticationToken principal, @RequestParam Long bookId) {
        bookService.renewLoan(principal.getName(), bookId, category(principal));
    }
    private LoanPolicy.Category category(JwtAuthenticationToken principal) {
        return policy.resolve(principal.getToken().getClaims().get(LoanPolicy.CATEGORY_CLAIM));
    }
}
