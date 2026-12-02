ALTER TABLE book
    MODIFY title VARCHAR(45) NOT NULL,
    MODIFY copies INT NOT NULL,
    MODIFY copies_available INT NOT NULL,
    ADD CONSTRAINT ck_book_inventory CHECK (copies >= 0 AND copies_available BETWEEN 0 AND copies),
    ADD INDEX ix_book_category (category);

ALTER TABLE checkout
    MODIFY user_email VARCHAR(45) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY book_id BIGINT NOT NULL,
    ADD CONSTRAINT ck_checkout_subject CHECK (REGEXP_LIKE(user_email, '[^[:space:]]')),
    ADD CONSTRAINT ck_checkout_dates CHECK (YEAR(checkout_date) >= 1000 AND MONTH(checkout_date) > 0
        AND DAY(checkout_date) BETWEEN 1 AND COALESCE(DAY(LAST_DAY(checkout_date)), 0)
        AND YEAR(return_date) >= 1000 AND MONTH(return_date) > 0
        AND DAY(return_date) BETWEEN 1 AND COALESCE(DAY(LAST_DAY(return_date)), 0)),
    ADD CONSTRAINT uq_checkout_subject_book UNIQUE (user_email, book_id),
    ADD INDEX ix_checkout_book (book_id),
    ADD CONSTRAINT fk_checkout_book FOREIGN KEY (book_id) REFERENCES book (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE history
    MODIFY user_email VARCHAR(45) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY title VARCHAR(45) NOT NULL,
    ADD CONSTRAINT ck_history_subject CHECK (REGEXP_LIKE(user_email, '[^[:space:]]')),
    ADD CONSTRAINT ck_history_dates CHECK (YEAR(checkout_date) >= 1000 AND MONTH(checkout_date) > 0
        AND DAY(checkout_date) BETWEEN 1 AND COALESCE(DAY(LAST_DAY(checkout_date)), 0)
        AND YEAR(returned_date) >= 1000 AND MONTH(returned_date) > 0
        AND DAY(returned_date) BETWEEN 1 AND COALESCE(DAY(LAST_DAY(returned_date)), 0)),
    ADD INDEX ix_history_subject (user_email);

ALTER TABLE messages
    MODIFY user_email VARCHAR(45) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY admin_email VARCHAR(45) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,
    MODIFY title VARCHAR(45) NOT NULL,
    MODIFY question MEDIUMTEXT NOT NULL,
    MODIFY closed TINYINT(1) NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_messages_subject CHECK (REGEXP_LIKE(user_email, '[^[:space:]]')),
    ADD CONSTRAINT ck_messages_admin_subject CHECK (admin_email IS NULL OR REGEXP_LIKE(admin_email, '[^[:space:]]')),
    ADD CONSTRAINT ck_messages_closed CHECK (closed IN (0, 1)),
    ADD INDEX ix_messages_subject (user_email),
    ADD INDEX ix_messages_closed (closed);

ALTER TABLE review
    MODIFY user_email VARCHAR(45) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY book_id BIGINT NOT NULL,
    MODIFY date DATETIME(6) NOT NULL,
    MODIFY rating DECIMAL(3,2) NOT NULL,
    ADD CONSTRAINT ck_review_subject CHECK (REGEXP_LIKE(user_email, '[^[:space:]]')),
    ADD CONSTRAINT ck_review_rating CHECK (rating BETWEEN 0 AND 5),
    ADD CONSTRAINT ck_review_date CHECK (YEAR(date) >= 1000 AND MONTH(date) > 0
        AND DAY(date) BETWEEN 1 AND COALESCE(DAY(LAST_DAY(date)), 0)),
    ADD CONSTRAINT uq_review_subject_book UNIQUE (user_email, book_id),
    ADD INDEX ix_review_book (book_id),
    ADD CONSTRAINT fk_review_book FOREIGN KEY (book_id) REFERENCES book (id) ON DELETE RESTRICT ON UPDATE RESTRICT;
