# Catalogue import

Source: `data/Comp. Sc. Books.xlsx` (columns: Accession Date, ISBN, Author, Title, Call Number, Barcode).
Generator: `scripts/import_catalogue.py` → `backend/src/main/resources/db/migration/V2__import_catalogue.sql`.

| Result | Count |
|---|---|
| Physical copies (one per spreadsheet row, every barcode kept) | 850 |
| Books | 546 |
| Editions | 570 |
| Authors | 477 |
| Subjects (Dewey headings) | 52 |

Rules:
* Rows are grouped into a book when they share a valid ISBN-13 (ISBN-10s are converted) or the same normalised title + author.
* Within a book, each distinct ISBN-13 is an edition; rows without a valid ISBN share one "ISBN not recorded" edition.
* The ISBN as written, accession date, call number and barcode are preserved verbatim.
* Nothing is invented: publication year, publisher and descriptions are NULL because the sheet has none.
* Subjects are derived from the DDC class in the call number and stored with their code.
* Duplicates are impossible: Flyway runs V2 exactly once, and barcodes/ISBN-13s/names are UNIQUE.

Regenerate: `pip install openpyxl && python3 scripts/import_catalogue.py "data/Comp. Sc. Books.xlsx" backend/src/main/resources/db/migration/V2__import_catalogue.sql`
(only on a fresh database — Flyway checksums applied migrations).
