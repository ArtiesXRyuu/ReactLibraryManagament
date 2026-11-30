package com.example.LibraryEnd.controller;

import java.sql.SQLException;

import jakarta.persistence.PersistenceException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.TransactionException;

@RestControllerAdvice(assignableTypes = {BookController.class, AdminController.class, HistoryController.class,
        ReviewController.class, MessagesController.class})
class ApiErrorAdvice {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail validationError(MethodArgumentNotValidException failure) {
        String fields = failure.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField()).distinct().sorted().reduce((first, next) -> first + ", " + next)
                .orElse("request");
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Check these fields: " + fields);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail unreadableRequest() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request body");
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail businessError(ResponseStatusException failure) {
        return ProblemDetail.forStatusAndDetail(failure.getStatusCode(), failure.getReason());
    }

    @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
    ProblemDetail persistenceError(RuntimeException failure, HttpServletRequest request) {
        boolean loanOrInventory = request.getServletPath().startsWith("/api/books/secure/")
                || request.getServletPath().startsWith("/api/admin/secure/");
        boolean integrityConflict = failure instanceof DataIntegrityViolationException;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof PessimisticLockingFailureException || cause instanceof QueryTimeoutException
                    || cause instanceof jakarta.persistence.LockTimeoutException
                    || cause instanceof jakarta.persistence.PessimisticLockException) {
                return busy(loanOrInventory);
            }
            if (cause instanceof SQLException sql) {
                if (sql.getErrorCode() == 1205 || sql.getErrorCode() == 1213) {
                    return busy(loanOrInventory);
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
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, loanOrInventory ? "Loan or inventory operation failed" : "The operation failed");
    }

    private static ProblemDetail busy(boolean loanOrInventory) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                loanOrInventory ? "Loan or inventory is busy. Check its current state before retrying."
                        : "The resource is busy. Check its current state before retrying.");
    }
}
