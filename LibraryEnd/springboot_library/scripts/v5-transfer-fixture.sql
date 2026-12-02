-- Synthetic rows for the disposable MySQL 8.0 to 8.4 migration rehearsal.
INSERT INTO book (id,title,author,description,copies,copies_available,category,img)
VALUES (1,'İstanbul Transfer Atlası','Demo Author','Unicode fixture 📚',3,1,'Demo',X'00FF41');
INSERT INTO checkout (user_email,checkout_date,return_date,book_id)
VALUES ('transfer|Reader','2024-03-01','2024-03-08',1),
       ('transfer|reader','2024-03-01','2024-03-08',1);
INSERT INTO history (user_email,checkout_date,returned_date,title,img)
VALUES ('transfer|Reader','2024-02-20','2024-02-29','Independent snapshot',X'FF0042');
INSERT INTO messages (user_email,title,question,admin_email,response,closed)
VALUES ('transfer|Reader','Transfer question','Synthetic question?','transfer|admin','Synthetic reply.',1);
INSERT INTO review (user_email,date,rating,book_id,review_description)
VALUES ('transfer|Reader','2024-02-29 12:30:00.123456',4.25,1,'Private synthetic notes.');
INSERT INTO loan_subject_lock (subject) VALUES ('transfer|Reader'),('transfer|reader');
