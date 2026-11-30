package com.example.LibraryEnd.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class LoanPolicyTests {

    private static final LocalDate TODAY = LocalDate.of(2024, 2, 21);
    private static final Instant NOW = Instant.parse("2024-02-21T23:30:00Z");
    private final LoanPolicy policy = new LoanPolicy(Clock.fixed(NOW, ZoneId.of("UTC")), "student-test", "academic-test");

    @ParameterizedTest
    @CsvSource({"STANDARD,7,2024-02-28", "STUDENT,27,2024-03-19", "ACADEMIC,37,2024-03-29"})
    void categoryTermsAndStoredDate(LoanPolicy.Category category, int days, LocalDate expected) {
        var summary = policy.summary(category, 1);
        assertThat(summary.loanDays()).isEqualTo(days);
        assertThat(summary.maxActiveLoans()).isEqualTo(5);
        assertThat(summary.remainingCapacity()).isEqualTo(4);
        assertThat(policy.dueDate(category, policy.today())).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "2024-03-02,2024-03-11", "2024-03-03,2024-03-11", "2024-03-04,2024-03-11",
            "2024-02-22,2024-02-29", "2024-01-31,2024-02-07", "2024-12-27,2025-01-03"
    })
    void calendarBoundaries(LocalDate today, LocalDate due) {
        assertThat(policy.dueDate(LoanPolicy.Category.STANDARD, today)).isEqualTo(due);
    }

    @Test
    void defaultsForMissingUnknownAndMalformedClaims() {
        assertThat(policy.resolve(null)).isEqualTo(LoanPolicy.Category.STANDARD);
        for (Object claim : List.of("admin", "Student-test", "unknown", " ", 12, List.of("student-test"))) {
            assertThat(policy.resolve(claim)).isEqualTo(LoanPolicy.Category.STANDARD);
        }
        assertThat(policy.resolve("student-test")).isEqualTo(LoanPolicy.Category.STUDENT);
        assertThat(policy.resolve("academic-test")).isEqualTo(LoanPolicy.Category.ACADEMIC);
        assertThat(new LoanPolicy(Clock.systemUTC(), "", "").resolve("student-test")).isEqualTo(LoanPolicy.Category.STANDARD);
    }

    @Test
    void rejectsAmbiguousOrAdminMappings() {
        assertThatThrownBy(() -> new LoanPolicy(Clock.systemUTC(), "same", "same")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoanPolicy(Clock.systemUTC(), "", "admin")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void capacityStopsAtTheLimitAndClampsLegacyExcess() {
        policy.requireCapacity(4);
        assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> policy.requireCapacity(5))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(policy.summary(LoanPolicy.Category.STANDARD, 7).remainingCapacity()).isZero();
    }

    @Test
    void renewsOnDueDateUsingCurrentTermsWithoutShortening() {
        assertThat(policy.renewedDueDate(LoanPolicy.Category.ACADEMIC, TODAY)).isEqualTo(LocalDate.of(2024, 3, 29));
        assertThat(policy.renewedDueDate(LoanPolicy.Category.STANDARD, TODAY.plusMonths(2))).isEqualTo(TODAY.plusMonths(2));
        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> policy.renewedDueDate(LoanPolicy.Category.STUDENT, TODAY.minusDays(1)))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void businessTimezoneDeterminesDateAtTheDayBoundary() {
        var istanbul = new LoanPolicy(Clock.fixed(NOW, ZoneId.of("Europe/Istanbul")), "", "");
        assertThat(policy.today()).isEqualTo(TODAY);
        assertThat(istanbul.today()).isEqualTo(TODAY.plusDays(1));
        assertThat(istanbul.dueDate(LoanPolicy.Category.STANDARD, istanbul.today())).isEqualTo(LocalDate.of(2024, 2, 29));
    }
}
