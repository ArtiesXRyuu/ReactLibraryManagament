package com.example.LibraryEnd.repository;



import com.example.LibraryEnd.entity.History;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HistoryRepository extends JpaRepository<History, Long> {
    @Query(value = "select * from history where user_email = :subject and cast(user_email as binary) = cast(:subject as binary) order by id desc",
            countQuery = "select count(*) from history where user_email = :subject and cast(user_email as binary) = cast(:subject as binary)",
            nativeQuery = true)
    Page<History> findBooksByUserEmail(@Param("subject") String userEmail, Pageable pageable);
}