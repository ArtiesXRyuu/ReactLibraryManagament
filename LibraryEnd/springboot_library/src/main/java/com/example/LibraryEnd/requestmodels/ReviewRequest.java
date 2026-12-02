package com.example.LibraryEnd.requestmodels;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record ReviewRequest(
        @NotNull @DecimalMin("0") @DecimalMax("5") @Digits(integer = 1, fraction = 2) BigDecimal rating,
        @NotNull @Positive Long bookId,
        @Size(max = 4000) String reviewDescription) {}
