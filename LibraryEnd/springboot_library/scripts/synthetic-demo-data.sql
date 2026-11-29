-- Optional manual seed for a disposable, migrated development database.
-- These examples are fictional and contain no external images or contact information.
START TRANSACTION;
INSERT INTO book (title, author, description, copies, copies_available, category)
SELECT 'Çevrimdışı Kütüphane', 'Fictional demo author', 'Synthetic catalog entry 📚', 3, 3, 'Demo'
WHERE NOT EXISTS (SELECT 1 FROM book WHERE title = 'Çevrimdışı Kütüphane' AND category = 'Demo');

INSERT INTO book (title, author, description, copies, copies_available, category)
SELECT 'Test Atlası', 'Fictional demo author', 'Unicode search example: İğdır', 2, 2, 'Demo'
WHERE NOT EXISTS (SELECT 1 FROM book WHERE title = 'Test Atlası' AND category = 'Demo');
COMMIT;
