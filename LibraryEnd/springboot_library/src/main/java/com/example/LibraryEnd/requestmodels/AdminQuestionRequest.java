package com.example.LibraryEnd.requestmodels;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record AdminQuestionRequest(
        @NotNull @Positive Long id,
        @NotBlank @Size(max = 5000) String response) {}
