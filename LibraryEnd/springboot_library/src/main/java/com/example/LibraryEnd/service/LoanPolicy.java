package com.example.LibraryEnd.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class LoanPolicy {

    public static final String CATEGORY_CLAIM = "borrowerCategory";
    private static final int MAX_ACTIVE_LOANS = 5;

    private final Clock clock;
    private final String studentValue;
    private final String academicValue;

    public LoanPolicy(Clock clock,
                      @Value("${library.loans.student-claim-value:}") String studentValue,
                      @Value("${library.loans.academic-claim-value:}") String academicValue) {
        this.clock = clock;
        this.studentValue = studentValue.strip();
        this.academicValue = academicValue.strip();
        if ((!this.studentValue.isEmpty() && this.studentValue.equals(this.academicValue))
                || "admin".equalsIgnoreCase(this.studentValue) || "admin".equalsIgnoreCase(this.academicValue)) {
            throw new IllegalArgumentException("Borrower category mappings must be distinct and must not use admin");
        }
    }

    public Category resolve(Object signedClaim) {
        if (!(signedClaim instanceof String value) || value.isBlank()) {
            return Category.STANDARD;
        }
        if (value.equals(studentValue)) {
            return Category.STUDENT;
        }
        return value.equals(academicValue) ? Category.ACADEMIC : Category.STANDARD;
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    public LocalDate dueDate(Category category, LocalDate today) {
        LocalDate due = today.plusDays(category.loanDays);
        return switch (due.getDayOfWeek()) {
            case SATURDAY -> due.plusDays(2);
            case SUNDAY -> due.plusDays(1);
            default -> due;
        };
    }

    public LocalDate renewedDueDate(Category category, LocalDate currentDue) {
        LocalDate today = today();
        if (currentDue.isBefore(today)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Overdue loans cannot be renewed");
        }
        LocalDate candidate = dueDate(category, today);
        return candidate.isAfter(currentDue) ? candidate : currentDue;
    }

    public int daysLeft(LocalDate due, LocalDate today) {
        return Math.toIntExact(ChronoUnit.DAYS.between(today, due));
    }

    public Summary summary(Category category, int activeLoans) {
        return new Summary(category, category.loanDays, MAX_ACTIVE_LOANS, activeLoans,
                Math.max(0, MAX_ACTIVE_LOANS - activeLoans));
    }

    public void requireCapacity(int activeLoans) {
        if (activeLoans >= MAX_ACTIVE_LOANS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Active loan limit reached");
        }
    }

    public enum Category {
        STANDARD(7), STUDENT(27), ACADEMIC(37);

        private final int loanDays;

        Category(int loanDays) {
            this.loanDays = loanDays;
        }
    }

    public record Summary(Category category, int loanDays, int maxActiveLoans, int activeLoans, int remainingCapacity) {
    }
}
