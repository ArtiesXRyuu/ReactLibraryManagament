package com.example.LibraryEnd.repository;



import com.example.LibraryEnd.entity.Message;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, Long> {

    @Query(value = "select * from messages where user_email = :subject and cast(user_email as binary) = cast(:subject as binary) order by id desc",
            countQuery = "select count(*) from messages where user_email = :subject and cast(user_email as binary) = cast(:subject as binary)",
            nativeQuery = true)
    Page<Message> findByUserEmail(@Param("subject") String userEmail, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select message from Message message where message.id = :id")
    Optional<Message> findByIdForUpdate(@Param("id") Long id);

    Page<Message> findByClosed(boolean closed, Pageable pageable);

}