package com.example.LibraryEnd.controller;

import java.sql.SQLException;

import jakarta.persistence.PersistenceException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.TransactionException;

@RestControllerAdvice(assignableTypes = {BookController.class, AdminController.class})
class LoanErrorAdvice {

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail businessError(ResponseStatusException failure) {
        return ProblemDetail.forStatusAndDetail(failure.getStatusCode(), failure.getReason());
    }

    @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
    ProblemDetail persistenceError(RuntimeException failure) {
        boolean integrityConflict = failure instanceof DataIntegrityViolationException;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof PessimisticLockingFailureException || cause instanceof QueryTimeoutException
                    || cause instanceof jakarta.persistence.LockTimeoutException
                    || cause instanceof jakarta.persistence.PessimisticLockException) {
                return busy();
            }
            if (cause instanceof SQLException sql) {
                if (sql.getErrorCode() == 1205 || sql.getErrorCode() == 1213) {
                    return busy();
                }
                integrityConflict |= "23000".equals(sql.getSQLState()) || sql.getErrorCode() == 3819;
                if (sql.getErrorCode() == 1062 && sql.getMessage() != null
                        && sql.getMessage().contains("uq_checkout_subject_book")) {
                    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Book is already checked out by this user");
                }
            }
        }
        if (integrityConflict) {
            return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Operation conflicts with current data");
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Loan or inventory operation failed");
    }

    private static ProblemDetail busy() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Loan or inventory is busy. Check its current state before retrying.");
    }
}
