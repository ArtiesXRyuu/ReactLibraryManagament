package com.example.LibraryEnd.entity;

import java.time.LocalDate;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class IsoDateTextConverter implements AttributeConverter<String, LocalDate> {

    @Override
    public LocalDate convertToDatabaseColumn(String value) {
        return value == null ? null : LocalDate.parse(value);
    }

    @Override
    public String convertToEntityAttribute(LocalDate value) {
        return value == null ? null : value.toString();
    }
}
