package com.example.LibraryEnd.repository;

import com.example.LibraryEnd.entity.Review;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;


public interface ReviewRepository extends JpaRepository<Review, Long> {

    Page<Review> findByBookId(Long bookId,
                              Pageable pageable);

    @Query(value = "select * from review where user_email = :subject and cast(user_email as binary) = cast(:subject as binary) and book_id = :bookId",
            nativeQuery = true)
    Review findByUserEmailAndBookId(@Param("subject") String userEmail, @Param("bookId") Long bookId);

    @Query("""
            select count(review) as count, avg(review.rating) as average
            from Review review where review.bookId = :bookId
            """)
    RatingSummary summarize(@Param("bookId") Long bookId);

    interface RatingSummary {
        long getCount();
        Double getAverage();
    }

    @Modifying
    @Query("delete from Review review where review.bookId = :book_id")
    void deleteAllByBookId(@Param("book_id") Long bookId);
}