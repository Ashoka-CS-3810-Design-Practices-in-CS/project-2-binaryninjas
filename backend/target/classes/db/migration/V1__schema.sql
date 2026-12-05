-- =====================================================================
-- Ashoka Library Management and Book Discovery System — schema (A5 §5.1)
-- MySQL 8.x / InnoDB / utf8mb4
-- Books, editions and physical copies are separate entities.
-- Historical rows (loans, fines, notifications) use RESTRICT foreign keys.
-- =====================================================================

CREATE TABLE users (
  user_id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  email           VARCHAR(190) NOT NULL,
  password_hash   VARCHAR(100) NOT NULL,
  full_name       VARCHAR(150) NOT NULL,
  role            ENUM('STUDENT','PROFESSOR','RESEARCHER','STAFF','LIBRARIAN') NOT NULL,
  status          ENUM('ACTIVE','SUSPENDED') NOT NULL DEFAULT 'ACTIVE',
  member_code     VARCHAR(30)  NOT NULL,          -- borrower ID printed on the library card
  department      VARCHAR(120) NULL,
  daily_page_goal INT NOT NULL DEFAULT 20,
  created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_users_email (email),
  UNIQUE KEY uq_users_member_code (member_code)
) ENGINE=InnoDB;

CREATE TABLE refresh_tokens (
  token_id    BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id     BIGINT NOT NULL,
  token_hash  CHAR(64) NOT NULL,
  expires_at  DATETIME NOT NULL,
  revoked     TINYINT(1) NOT NULL DEFAULT 0,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_refresh_hash (token_hash),
  KEY ix_refresh_user (user_id),
  CONSTRAINT fk_refresh_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Configurable role-based loan policy table (A4 assumption 3, L4)
CREATE TABLE loan_policies (
  role          ENUM('STUDENT','PROFESSOR','RESEARCHER','STAFF','LIBRARIAN') PRIMARY KEY,
  loan_days     INT NOT NULL,
  max_loans     INT NOT NULL,
  fine_per_day  DECIMAL(8,2) NOT NULL,
  max_fine      DECIMAL(8,2) NOT NULL,
  updated_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE courses (
  course_id     BIGINT AUTO_INCREMENT PRIMARY KEY,
  code          VARCHAR(20) NOT NULL,
  name          VARCHAR(150) NOT NULL,
  professor_id  BIGINT NOT NULL,
  UNIQUE KEY uq_course_code (code),
  CONSTRAINT fk_course_prof FOREIGN KEY (professor_id) REFERENCES users(user_id)
) ENGINE=InnoDB;

CREATE TABLE course_enrolments (
  course_id BIGINT NOT NULL,
  user_id   BIGINT NOT NULL,
  PRIMARY KEY (course_id, user_id),
  KEY ix_enrol_user (user_id),
  CONSTRAINT fk_enrol_course FOREIGN KEY (course_id) REFERENCES courses(course_id) ON DELETE CASCADE,
  CONSTRAINT fk_enrol_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Generic upload assets (A5 §2.2: replaces books.cover_object_key)
CREATE TABLE upload_assets (
  asset_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
  storage_key   VARCHAR(255) NOT NULL,
  content_type  VARCHAR(50)  NOT NULL,
  size_bytes    INT NOT NULL,
  purpose       VARCHAR(30)  NOT NULL DEFAULT 'BOOK_COVER',
  status        ENUM('PENDING','ACTIVE','ORPHANED') NOT NULL DEFAULT 'PENDING',
  created_by    BIGINT NOT NULL,
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_asset_key (storage_key),
  KEY ix_asset_status (status, created_at),
  CONSTRAINT fk_asset_user FOREIGN KEY (created_by) REFERENCES users(user_id)
) ENGINE=InnoDB;

CREATE TABLE authors (
  author_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name      VARCHAR(255) NOT NULL,
  UNIQUE KEY uq_author_name (name),
  FULLTEXT KEY ft_author_name (name)
) ENGINE=InnoDB;

CREATE TABLE subjects (
  subject_id  BIGINT AUTO_INCREMENT PRIMARY KEY,
  name        VARCHAR(150) NOT NULL,
  ddc_code    VARCHAR(20) NULL,            -- Dewey class the subject is derived from
  UNIQUE KEY uq_subject_name (name),
  FULLTEXT KEY ft_subject_name (name)
) ENGINE=InnoDB;

CREATE TABLE books (
  book_id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  title           VARCHAR(500) NOT NULL,
  normalized_key  VARCHAR(600) NOT NULL,   -- A5 duplicate detection: lower-case, punctuation stripped title + first author
  description     TEXT NULL,
  status          ENUM('ACTIVE','WITHDRAWN') NOT NULL DEFAULT 'ACTIVE',
  cover_asset_id  BIGINT NULL,
  created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY ix_books_title (title(191), book_id),
  KEY ix_books_norm (normalized_key(191)),
  FULLTEXT KEY ft_books_title (title),
  CONSTRAINT fk_book_cover FOREIGN KEY (cover_asset_id) REFERENCES upload_assets(asset_id)
) ENGINE=InnoDB;

CREATE TABLE book_authors (
  book_id    BIGINT NOT NULL,
  author_id  BIGINT NOT NULL,
  position   INT NOT NULL DEFAULT 1,
  PRIMARY KEY (book_id, author_id),
  KEY ix_ba_author (author_id, book_id),
  CONSTRAINT fk_ba_book FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE,
  CONSTRAINT fk_ba_author FOREIGN KEY (author_id) REFERENCES authors(author_id)
) ENGINE=InnoDB;

CREATE TABLE book_subjects (
  book_id    BIGINT NOT NULL,
  subject_id BIGINT NOT NULL,
  PRIMARY KEY (book_id, subject_id),
  KEY ix_bs_subject (subject_id, book_id),
  CONSTRAINT fk_bs_book FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE,
  CONSTRAINT fk_bs_subject FOREIGN KEY (subject_id) REFERENCES subjects(subject_id)
) ENGINE=InnoDB;

CREATE TABLE editions (
  edition_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  book_id           BIGINT NOT NULL,
  isbn13            CHAR(13) NULL,         -- normalised, check-digit validated ISBN-13
  isbn_raw          VARCHAR(100) NULL,     -- ISBN exactly as recorded in the source catalogue
  edition_label     VARCHAR(100) NULL,
  publisher         VARCHAR(200) NULL,
  publication_year  SMALLINT NULL,
  next_hold_seq     INT NOT NULL DEFAULT 1, -- A5 §2.2 hold sequence counter (incremented under edition lock)
  created_at        DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_edition_isbn13 (isbn13),
  KEY ix_ed_book_year (book_id, publication_year),
  KEY ix_ed_year_book (publication_year, book_id),
  CONSTRAINT fk_ed_book FOREIGN KEY (book_id) REFERENCES books(book_id)
) ENGINE=InnoDB;

CREATE TABLE book_copies (
  copy_id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  edition_id      BIGINT NOT NULL,
  barcode         VARCHAR(40) NOT NULL,
  call_number     VARCHAR(60) NULL,
  accession_date  DATE NULL,
  shelf_location  VARCHAR(60) NULL,
  status          ENUM('AVAILABLE','ON_LOAN','RESERVED','WITHDRAWN') NOT NULL DEFAULT 'AVAILABLE',
  source          ENUM('IMPORT','MANUAL') NOT NULL DEFAULT 'MANUAL',
  created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_copy_barcode (barcode),
  KEY ix_copy_edition_status (edition_id, status),
  CONSTRAINT fk_copy_edition FOREIGN KEY (edition_id) REFERENCES editions(edition_id)
) ENGINE=InnoDB;

CREATE TABLE loans (
  loan_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id        BIGINT NOT NULL,
  copy_id        BIGINT NOT NULL,
  borrowed_at    DATETIME NOT NULL,
  due_at         DATETIME NOT NULL,
  returned_at    DATETIME NULL,
  status         ENUM('ACTIVE','RETURNED') NOT NULL DEFAULT 'ACTIVE',
  issued_by      BIGINT NULL,
  due_reminder_sent TINYINT(1) NOT NULL DEFAULT 0,
  overdue_notice_sent TINYINT(1) NOT NULL DEFAULT 0,
  -- last line of defence: at most one ACTIVE loan per copy (NFR2)
  active_copy_id BIGINT AS (IF(status = 'ACTIVE', copy_id, NULL)) STORED,
  UNIQUE KEY uq_loan_active_copy (active_copy_id),
  KEY ix_loans_user_status (user_id, status),
  KEY ix_loans_status_due (status, due_at),
  KEY ix_loans_copy (copy_id),
  CONSTRAINT fk_loan_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE RESTRICT,
  CONSTRAINT fk_loan_copy FOREIGN KEY (copy_id) REFERENCES book_copies(copy_id) ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE fines (
  fine_id     BIGINT AUTO_INCREMENT PRIMARY KEY,
  loan_id     BIGINT NOT NULL,
  user_id     BIGINT NOT NULL,
  days_late   INT NOT NULL,
  amount      DECIMAL(8,2) NOT NULL,
  status      ENUM('UNPAID','PAID','WAIVED') NOT NULL DEFAULT 'UNPAID',
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_fine_loan (loan_id),
  KEY ix_fine_user (user_id, status),
  CONSTRAINT fk_fine_loan FOREIGN KEY (loan_id) REFERENCES loans(loan_id) ON DELETE RESTRICT,
  CONSTRAINT fk_fine_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE holds (
  hold_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id        BIGINT NOT NULL,
  edition_id     BIGINT NOT NULL,
  seq_no         INT NOT NULL,
  status         ENUM('WAITING','READY','FULFILLED','EXPIRED','CANCELLED') NOT NULL DEFAULT 'WAITING',
  ready_copy_id  BIGINT NULL,
  placed_at      DATETIME NOT NULL,
  ready_at       DATETIME NULL,
  expires_at     DATETIME NULL,
  closed_at      DATETIME NULL,
  is_active      TINYINT(1) AS (IF(status IN ('WAITING','READY'), 1, 0)) STORED,
  -- unique constraints as the final defence (A5 §5.3, NFR2)
  active_user_edition VARCHAR(50) AS (IF(status IN ('WAITING','READY'), CONCAT(user_id, '-', edition_id), NULL)) STORED,
  ready_copy_key BIGINT AS (IF(status = 'READY', ready_copy_id, NULL)) STORED,
  UNIQUE KEY uq_hold_seq (edition_id, seq_no),
  UNIQUE KEY uq_hold_active_user_edition (active_user_edition),
  UNIQUE KEY uq_hold_ready_copy (ready_copy_key),
  KEY ix_holds_edition_status_seq (edition_id, status, seq_no),
  KEY ix_holds_user_status (user_id, status),
  KEY ix_holds_status_expires (status, expires_at),
  CONSTRAINT fk_hold_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE RESTRICT,
  CONSTRAINT fk_hold_edition FOREIGN KEY (edition_id) REFERENCES editions(edition_id) ON DELETE RESTRICT,
  CONSTRAINT fk_hold_copy FOREIGN KEY (ready_copy_id) REFERENCES book_copies(copy_id)
) ENGINE=InnoDB;

CREATE TABLE notifications (
  notification_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id         BIGINT NOT NULL,
  type            ENUM('BORROWED','RETURNED','HOLD_READY','HOLD_EXPIRED','HOLD_PLACED','DUE_SOON','OVERDUE','LIST_INVITE','GOAL','SYSTEM') NOT NULL,
  title           VARCHAR(200) NOT NULL,
  message         VARCHAR(1000) NOT NULL,
  link            VARCHAR(255) NULL,
  is_read         TINYINT(1) NOT NULL DEFAULT 0,
  created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_notif_user (user_id, is_read, created_at),
  CONSTRAINT fk_notif_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE reading_lists (
  list_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
  owner_id     BIGINT NOT NULL,
  title        VARCHAR(200) NOT NULL,
  description  TEXT NULL,
  visibility   ENUM('PRIVATE','SHARED','PUBLIC') NOT NULL DEFAULT 'PRIVATE',
  course_id    BIGINT NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY ix_lists_visibility (visibility, updated_at),
  KEY ix_lists_owner (owner_id),
  KEY ix_lists_course (course_id),
  CONSTRAINT fk_list_owner FOREIGN KEY (owner_id) REFERENCES users(user_id),
  CONSTRAINT fk_list_course FOREIGN KEY (course_id) REFERENCES courses(course_id)
) ENGINE=InnoDB;

CREATE TABLE list_members (
  list_id   BIGINT NOT NULL,
  user_id   BIGINT NOT NULL,
  role      ENUM('OWNER','EDITOR','VIEWER') NOT NULL,
  added_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (list_id, user_id),
  KEY ix_members_user (user_id),
  CONSTRAINT fk_member_list FOREIGN KEY (list_id) REFERENCES reading_lists(list_id) ON DELETE CASCADE,
  CONSTRAINT fk_member_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE list_entries (
  list_id   BIGINT NOT NULL,
  book_id   BIGINT NOT NULL,
  added_by  BIGINT NOT NULL,
  note      VARCHAR(500) NULL,
  added_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (list_id, book_id),
  KEY ix_entries_book (book_id),
  CONSTRAINT fk_entry_list FOREIGN KEY (list_id) REFERENCES reading_lists(list_id) ON DELETE CASCADE,
  CONSTRAINT fk_entry_book FOREIGN KEY (book_id) REFERENCES books(book_id),
  CONSTRAINT fk_entry_user FOREIGN KEY (added_by) REFERENCES users(user_id)
) ENGINE=InnoDB;

-- Wishlist (A5 §2.2: one implicit wishlist per user)
CREATE TABLE wishlist_entries (
  user_id   BIGINT NOT NULL,
  book_id   BIGINT NOT NULL,
  added_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, book_id),
  KEY ix_wish_book (book_id),
  CONSTRAINT fk_wish_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE,
  CONSTRAINT fk_wish_book FOREIGN KEY (book_id) REFERENCES books(book_id)
) ENGINE=InnoDB;

CREATE TABLE user_interests (
  user_id    BIGINT NOT NULL,
  subject_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, subject_id),
  CONSTRAINT fk_int_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE,
  CONSTRAINT fk_int_subject FOREIGN KEY (subject_id) REFERENCES subjects(subject_id)
) ENGINE=InnoDB;

-- ---------- Summary tables built by the 02:00 batch job (A5 §5.5) ----------
CREATE TABLE cooccurrence (
  book_a BIGINT NOT NULL,
  book_b BIGINT NOT NULL,
  cnt    INT NOT NULL,
  PRIMARY KEY (book_a, book_b),
  KEY ix_co_a_cnt (book_a, cnt)
) ENGINE=InnoDB;

CREATE TABLE book_stats_daily (
  book_id    BIGINT NOT NULL,
  stat_date  DATE NOT NULL,
  loans      INT NOT NULL DEFAULT 0,
  list_adds  INT NOT NULL DEFAULT 0,
  PRIMARY KEY (book_id, stat_date),
  KEY ix_stats_date (stat_date)
) ENGINE=InnoDB;

CREATE TABLE popular_books (
  window_days INT NOT NULL,
  rank_no     INT NOT NULL,
  book_id     BIGINT NOT NULL,
  score       INT NOT NULL,
  PRIMARY KEY (window_days, rank_no)
) ENGINE=InnoDB;

CREATE TABLE job_runs (
  job_name     VARCHAR(50) PRIMARY KEY,
  last_run_at  DATETIME NOT NULL,
  detail       VARCHAR(500) NULL
) ENGINE=InnoDB;

CREATE TABLE audit_log (
  audit_id    BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id     BIGINT NULL,
  action      VARCHAR(60) NOT NULL,
  detail      VARCHAR(1000) NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_audit_time (created_at)
) ENGINE=InnoDB;

-- ---------- Daily reading goal ("streak") feature ----------
CREATE TABLE reading_logs (
  log_id     BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id    BIGINT NOT NULL,
  log_date   DATE NOT NULL,
  pages      INT NOT NULL,
  book_id    BIGINT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_rlog_user_date (user_id, log_date),
  CONSTRAINT fk_rlog_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE,
  CONSTRAINT fk_rlog_book FOREIGN KEY (book_id) REFERENCES books(book_id)
) ENGINE=InnoDB;

-- Default loan policy (team assumptions; editable by librarians in the app)
INSERT INTO loan_policies (role, loan_days, max_loans, fine_per_day, max_fine) VALUES
  ('STUDENT',    14,  5, 5.00, 500.00),
  ('PROFESSOR',  60, 15, 5.00, 500.00),
  ('RESEARCHER', 30, 10, 5.00, 500.00),
  ('STAFF',      21,  5, 5.00, 500.00),
  ('LIBRARIAN',  30, 10, 5.00, 500.00);
