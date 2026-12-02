package com.example.LibraryEnd.controller;

import java.util.Date;

import jakarta.validation.Valid;

import com.example.LibraryEnd.entity.Review;
import com.example.LibraryEnd.repository.ReviewRepository;
import com.example.LibraryEnd.requestmodels.ReviewRequest;
import com.example.LibraryEnd.responsemodels.EmbeddedPage;
import com.example.LibraryEnd.service.ReviewService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reviews")
public class ReviewController {

    private final ReviewService reviewService;
    private final ReviewRepository reviews;

    public ReviewController(ReviewService reviewService, ReviewRepository reviews) {
        this.reviewService = reviewService;
        this.reviews = reviews;
    }

    @GetMapping("/search/findByBookId")
    public EmbeddedPage<PublicReview> publicReviews(@RequestParam Long bookId, Pageable page) {
        reviewService.requireBook(bookId);
        Pageable publishedPage = PageRequest.of(page.getPageNumber(), page.getPageSize(), Sort.by("id").descending());
        return EmbeddedPage.of("reviews", reviews.findByBookId(bookId, publishedPage).map(PublicReview::from));
    }

    @GetMapping("/summary")
    public RatingSummary ratingSummary(@RequestParam Long bookId) {
        var summary = reviewService.summary(bookId);
        return new RatingSummary(summary.getCount(), summary.getAverage());
    }

    public record RatingSummary(long count, Double average) {}

    @GetMapping("/secure/user/book")
    public Boolean reviewBookByUser(JwtAuthenticationToken principal, @RequestParam Long bookId) {
        return reviewService.userReviewListed(principal.getName(), bookId);
    }

    @PostMapping("/secure")
    public void postReview(JwtAuthenticationToken principal, @Valid @RequestBody ReviewRequest request) {
        reviewService.postReview(principal.getName(), request);
    }

    public record PublicReview(Long id, Long bookId, Date date, double rating) {
        static PublicReview from(Review review) {
            return new PublicReview(review.getId(), review.getBookId(), review.getDate(), review.getRating());
        }
    }
}
