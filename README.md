# Ashoka Library — Management & Book Discovery System
CS-3810 · Team Binary Ninjas · implements the Assignment 4 design as revised by Assignment 5.

**Stack:** Spring Boot 3.3 (Java 21) · Spring Security + JWT · MySQL 8 + Flyway · Caffeine · React 18 + TypeScript + Vite + TanStack Query.

## 1. Prerequisites
| Tool | Version |
|---|---|
| JDK | 21 |
| Maven | 3.9+ (or VS Code's Maven extension) |
| MySQL Server | 8.0+ |
| Node.js | 18+ (20 LTS recommended) |
| VS Code | with *Extension Pack for Java* and *Spring Boot Extension Pack* (suggested automatically) |

## 2. Run it in VS Code
1. **Open** the folder `Ashoka_Library_Management_System` in VS Code (File → Open Folder).
2. **Create the database and user** (once). In a terminal:
   ```bash
   mysql -u root -p < database/01_create_database.sql
   ```
   This creates database `ashoka_library` and user `library` / `library123`. To use other credentials, set the variables in `.env.example` instead.
3. **Start the backend** (Terminal → New Terminal):
   ```bash
   cd backend
   mvn spring-boot:run
   ```
   On the first start Flyway creates every table and imports the **entire Excel catalogue** (850 copies). Demo users and activity are then seeded. Wait for `Started LibraryApplication`. The API is at http://localhost:8080/api/health.
   *(Alternatively, open `backend/src/main/java/edu/ashoka/library/LibraryApplication.java` and click **Run**.)*
4. **Start the frontend** (a second terminal):
   ```bash
   cd frontend
   npm install
   npm run dev
   ```
5. **Open http://localhost:5173** and sign in with a demo account. The login page has one-click buttons for each account.

To start over from scratch, run `mysql -u root -p < database/99_reset_database.sql`, delete `backend/uploads`, and restart the backend.
To run the tests, run `cd backend && mvn test`; these are the core-logic unit tests.

## 3. Demo accounts (password `Ashoka@123` for all)
| Role | Email | Notes |
|---|---|---|
| Librarian | librarian@ashoka.edu.in | Circulation desk, catalogue management, analytics, members/policy |
| Student | student@ashoka.edu.in | Loans (one overdue), holds, lists, reading goal |
| Professor | professor@ashoka.edu.in | Owns course reading lists (CS-3810, CS-2201, CS-4420) |
| Researcher | researcher@ashoka.edu.in | |
| Staff | staff@ashoka.edu.in | |
| Student | diya.kapoor@ / kabir.mehta@ashoka.edu.in | Additional queue members |
| Student (suspended) | ishaan.gupta@ashoka.edu.in | Shows suspended-user handling in hold promotion |

## 4. Features
- **Catalogue:** search by title, author, subject, ISBN or barcode, using FULLTEXT search with fallbacks. Filter by subject, year and availability; sort by relevance or title; 20 results per page with keyset paging. Each book has a details page with edition-wise availability, copies, barcodes and call numbers. Authors have their own pages.
- **Circulation desk:** issue and return books by barcode and member ID. Loan policies are configured per role. Fines accrue daily up to a cap and are settled at the desk. Returning a damaged copy withdraws it. When a copy is returned, the next hold is promoted automatically.
- **FIFO holds:**
  - Statuses: Waiting, Ready, Fulfilled, Expired.
  - A user may hold at most 5 books; a ready hold must be collected within 3 days.
  - Rows are locked in the order edition → copy → hold/loan, with unique constraints as the last line of defence.
  - Deadlocks are retried up to 3 times.
  - An idempotent expiry job runs every 15 minutes. Suspended users are skipped but keep their place in the queue.
- **Reading lists:** visibility can be Private, Shared or Public. Members are Owner, Editor or Viewer. Professors can create course lists, which enrolled students can view. A Discover page lists public lists. All permissions are enforced on the server.
- **Profile:** interests, reading history, loans, holds, wishlist, lists, notifications and overdue/fine summary.
- **Recommendations:** rule-based scoring from co-occurrence, subject, author and popularity. A min-heap selects the top k. New users get a cold-start fallback. Results are refreshed nightly at 02:00 and cached in Caffeine for 10 minutes. No external AI is used.
- **Librarian tools:**
  - Book CRUD, editions, copies and withdrawals.
  - ISBN-10/13 check-digit validation, with duplicate and near-duplicate warnings.
  - Cover upload: JPEG, PNG or WebP up to 2 MB, sniffed by magic bytes. Uploads go from PENDING to ACTIVE and are served by signed URL. Storage is local, behind an S3-ready interface.
  - Analytics dashboard: popular books over 7, 30 and 90 days, most-curated books, weekly trends, and breakdowns by subject, role and accession year.
- **Notifications:** in-app; polled every 60 seconds; can be marked as read.
- **Daily reading goal (extra feature):** each user sets a pages-per-day target and logs pages read. Includes a streak counter, a weekly heat-strip, a reminder banner on every page until today's target is met, and a friendly leaderboard.

## 5. Project layout
```
backend/   Spring Boot API  (core/ = pure domain logic; one package per feature)
frontend/  React SPA        (src/pages, src/components, src/api)
database/  create / reset SQL
data/      original Excel catalogue
scripts/   import_catalogue.py (generates the V2 Flyway migration)
docs/      DATA_IMPORT.md
```

## 6. Known limitations and deviations
- The spreadsheet has no publication year, publisher or description. These are left empty rather than invented, so the **year filter only matches editions a librarian has entered**.
- Subjects are derived from Dewey call numbers.
- Persistence uses Spring JDBC (`JdbcClient`) instead of JPA. This keeps the locking SQL (`SELECT … FOR UPDATE`, lock order) explicit and reviewable.
- `S3ObjectStorage` is an interface-compliant stub. Local disk storage is the active implementation.
- Notifications are in-app only; no email is sent.
- Password reset is done at the library desk; there is no self-service reset.
- Loans, holds, lists and reading logs are **seeded demo activity**, generated so the dashboards have data. The catalogue itself is real. Set `SEED_DEMO=false` to start empty.
- Automated tests cover core logic only. Concurrency was verified manually: parallel issue races and concurrent expiry runs. There are no integration or end-to-end suites.
