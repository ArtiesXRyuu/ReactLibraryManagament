package com.example.LibraryEnd.service;

import com.example.LibraryEnd.entity.Review;
import com.example.LibraryEnd.repository.BookRepository;
import com.example.LibraryEnd.repository.ReviewRepository;
import com.example.LibraryEnd.requestmodels.ReviewRequest;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReviewService {

    private final ReviewRepository reviews;
    private final BookRepository books;
    private final LockedBookInventory inventory;

    public ReviewService(ReviewRepository reviews, BookRepository books, LockedBookInventory inventory) {
        this.reviews = reviews;
        this.books = books;
        this.inventory = inventory;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void postReview(String subject, ReviewRequest request) {
        // Share the book lock with deletion so the FK and duplicate checks see committed state.
        inventory.lock(request.bookId(), "Book not found");
        if (reviews.findByUserEmailAndBookId(subject, request.bookId()) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already rated this book");
        }
        Review review = new Review();
        review.setBookId(request.bookId());
        review.setRating(request.rating().doubleValue());
        review.setUserEmail(subject);
        review.setReviewDescription(request.reviewDescription());
        reviews.save(review);
    }

    @Transactional(readOnly = true)
    public boolean userReviewListed(String subject, Long bookId) {
        requireBook(bookId);
        return reviews.findByUserEmailAndBookId(subject, bookId) != null;
    }

    @Transactional(readOnly = true)
    public ReviewRepository.RatingSummary summary(Long bookId) {
        requireBook(bookId);
        return reviews.summarize(bookId);
    }

    public void requireBook(Long bookId) {
        if (bookId == null || bookId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Book ID must be positive");
        }
        if (!books.existsById(bookId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Book not found");
        }
    }
}
