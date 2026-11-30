package com.example.LibraryEnd.repository;



import com.example.LibraryEnd.entity.Checkout;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CheckoutRepository extends JpaRepository<Checkout, Long> {

    @Query(value = "select * from checkout where user_email = :subject and cast(user_email as binary) = cast(:subject as binary) and book_id = :bookId",
            nativeQuery = true)
    Checkout findByUserEmailAndBookId(@Param("subject") String userEmail, @Param("bookId") Long bookId);

    @Query(value = "select * from checkout where user_email = :subject and cast(user_email as binary) = cast(:subject as binary)", nativeQuery = true)
    List<Checkout> findBooksByUserEmail(@Param("subject") String userEmail);

    @Query(value = "select count(*) from checkout where user_email = :subject and cast(user_email as binary) = cast(:subject as binary)",
            nativeQuery = true)
    int countForSubject(@Param("subject") String userEmail);

    // An InnoDB duplicate-key update takes an exclusive lock even when the value is unchanged.
    @Modifying
    @Query(value = "insert into loan_subject_lock (subject) values (:subject) on duplicate key update subject = subject",
            nativeQuery = true)
    void lockSubject(@Param("subject") String subject);

    boolean existsByBookId(Long bookId);

    long countByBookId(Long bookId);

    @Modifying
    @Query("delete from Checkout checkout where checkout.bookId = :book_id")
    void deleteAllByBookId(@Param("book_id") Long bookId);
}