package com.example.LibraryEnd.repository;



import com.example.LibraryEnd.entity.Book;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;
import org.springframework.data.rest.core.annotation.RestResource;

import java.util.List;
import java.util.Optional;

@RepositoryRestResource(exported = true)
public interface BookRepository extends JpaRepository<Book, Long> {

    @Override
    @RestResource(exported = true)
    @Query("select book from Book book order by book.id")
    Page<Book> findAll(Pageable pageable);

    @Override
    @RestResource(exported = true)
    Optional<Book> findById(Long id);

    @RestResource(exported = false)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select book from Book book where book.id = :id")
    Optional<Book> findByIdForUpdate(@Param("id") Long id);

    @RestResource(path = "findByTitleContaining", rel = "findByTitleContaining")
    Page<Book> findByTitleContainingOrderByIdAsc(@Param("title") String title, Pageable pageable);

    @RestResource(path = "findByCategory", rel = "findByCategory")
    Page<Book> findByCategoryOrderByIdAsc(@Param("category") String category, Pageable pageable);

    @RestResource(path = "findByTitleContainingAndCategory", rel = "findByTitleContainingAndCategory")
    Page<Book> findByTitleContainingAndCategoryOrderByIdAsc(
            @Param("title") String title, @Param("category") String category, Pageable pageable);

    @RestResource(exported = false)
    @Query("select o from Book o where id in :book_ids")
    List<Book> findBooksByBookIds (@Param("book_ids") List<Long> bookId);
}