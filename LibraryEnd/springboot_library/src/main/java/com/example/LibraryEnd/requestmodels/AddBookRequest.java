package com.example.LibraryEnd.requestmodels;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record AddBookRequest(
        @NotBlank @Size(max = 45) String title,
        @Size(max = 45) String author,
        @Size(max = 10000) String description,
        @NotNull @PositiveOrZero Integer copies,
        @Size(max = 11) String category,
        @Size(max = 1398130) String img) {}
