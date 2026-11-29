package com.example.LibraryEnd.controller;

import java.util.List;

import com.example.LibraryEnd.entity.Book;
import com.example.LibraryEnd.responsemodels.ShelfCurrentLoansResponse;
import com.example.LibraryEnd.service.BookService;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/books/secure")
public class BookController {

    private final BookService bookService;

    public BookController(BookService bookService) {
        this.bookService = bookService;
    }

    @GetMapping("/currentloans")
    public List<ShelfCurrentLoansResponse> currentLoans(JwtAuthenticationToken principal) throws Exception {
        return bookService.currentLoans(principal.getName());
    }

    @GetMapping("/currentloans/count")
    public int currentLoansCount(JwtAuthenticationToken principal) {
        return bookService.currentLoansCount(principal.getName());
    }

    @GetMapping("/ischeckedout/byuser")
    public Boolean checkoutBookByUser(JwtAuthenticationToken principal, @RequestParam Long bookId) {
        return bookService.checkoutBookByUser(principal.getName(), bookId);
    }

    @PutMapping("/checkout")
    public Book checkoutBook(JwtAuthenticationToken principal, @RequestParam Long bookId) throws Exception {
        return bookService.checkoutBook(principal.getName(), bookId);
    }

    @PutMapping("/return")
    public void returnBook(JwtAuthenticationToken principal, @RequestParam Long bookId) {
        bookService.returnBook(principal.getName(), bookId);
    }

    @PutMapping("/renew/loan")
    public void renewLoan(JwtAuthenticationToken principal, @RequestParam Long bookId) throws Exception {
        bookService.renewLoan(principal.getName(), bookId);
    }
}
