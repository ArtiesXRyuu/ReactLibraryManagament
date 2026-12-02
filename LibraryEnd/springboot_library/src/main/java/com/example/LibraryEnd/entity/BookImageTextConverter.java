package com.example.LibraryEnd.entity;

import java.nio.charset.StandardCharsets;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class BookImageTextConverter implements AttributeConverter<String, byte[]> {

    @Override
    public byte[] convertToDatabaseColumn(String image) {
        return image == null ? null : image.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String convertToEntityAttribute(byte[] image) {
        return image == null ? null : new String(image, StandardCharsets.UTF_8);
    }
}
