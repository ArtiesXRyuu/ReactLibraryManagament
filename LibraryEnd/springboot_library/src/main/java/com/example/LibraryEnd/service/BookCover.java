package com.example.LibraryEnd.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class BookCover {

    private static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_DIMENSION = 2048;
    private static final Map<String, String> FORMATS = Map.of(
            "data:image/png;base64", "png",
            "data:image/jpeg;base64", "jpeg",
            "data:image/gif;base64", "gif");

    private BookCover() {}

    static void validate(String image) {
        if (image == null) {
            return;
        }
        int comma = image.indexOf(',');
        String format = comma < 0 ? null : FORMATS.get(image.substring(0, comma));
        if (format == null || image.length() - comma - 1 > ((MAX_BYTES + 2) / 3) * 4) {
            throw invalidCover();
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(image.substring(comma + 1));
            if (bytes.length > MAX_BYTES) {
                throw invalidCover();
            }
            try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) {
                    throw invalidCover();
                }
                var reader = readers.next();
                try {
                    reader.setInput(stream, true, true);
                    if (!format.equals(reader.getFormatName().toLowerCase(Locale.ROOT))
                            || reader.getWidth(0) < 1 || reader.getHeight(0) < 1
                            || reader.getWidth(0) > MAX_DIMENSION || reader.getHeight(0) > MAX_DIMENSION) {
                        throw invalidCover();
                    }
                    reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
        } catch (IllegalArgumentException | IOException failure) {
            throw invalidCover();
        }
    }

    private static ResponseStatusException invalidCover() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Cover must be a PNG, JPEG, or GIF of up to 1 MiB and 2048 pixels per side");
    }
}
