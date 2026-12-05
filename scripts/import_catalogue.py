#!/usr/bin/env python3
"""
Ashoka Library — catalogue importer.

Reads the official Computer Science catalogue spreadsheet ("Comp. Sc. Books.xlsx")
and generates the Flyway migration V2__import_catalogue.sql that loads it into MySQL.

Rules (see docs/DATA_IMPORT.md):
  * One spreadsheet row  = one physical copy (book_copies). Every distinct barcode is kept.
  * Rows are grouped into BOOKS when they share a valid ISBN-13, or the same normalised
    title + first author (union-find, so both rules can link rows transitively).
  * Within a book, rows are grouped into EDITIONS by their first valid ISBN-13.
    Rows without a valid ISBN share one "ISBN not recorded" edition per book.
  * Raw values are preserved: ISBN exactly as written (editions.isbn_raw),
    accession date, call number and barcode (book_copies).
  * Nothing is invented: missing authors stay missing; publication year/publisher stay NULL
    because the spreadsheet does not contain them.
  * Subjects are derived from the Dewey Decimal class in the call number (standard DDC
    headings), recorded with their DDC code so the derivation is transparent.
  * Idempotent: Flyway applies the migration exactly once, and every INSERT uses
    INSERT IGNORE against unique keys (barcode, ISBN-13, names), so re-running the SQL
    by hand cannot create duplicates.

Usage:
  python3 scripts/import_catalogue.py "data/Comp. Sc. Books.xlsx" \
      backend/src/main/resources/db/migration/V2__import_catalogue.sql
Requires: openpyxl  (pip install openpyxl)
"""
import re
import sys
import datetime
from collections import Counter, defaultdict

import openpyxl

# Standard Dewey Decimal Classification headings used for subject derivation.
DDC = {
    "003": "Systems theory",
    "003.3": "Computer modelling and simulation",
    "003.5": "Cybernetics and control theory",
    "003.54": "Information theory",
    "003.85": "Complex systems",
    "003.857": "Chaos and complex systems",
    "004": "Computer science",
    "004.015": "Mathematics for computing",
    "004.019": "Human-computer interaction",
    "004.068": "IT management",
    "004.09": "History of computing",
    "004.1": "Computer systems",
    "004.16": "Personal computers",
    "004.2": "Computer architecture",
    "004.3": "Processing modes",
    "004.35": "Parallel and distributed computing",
    "004.36": "Parallel and distributed computing",
    "004.5": "Storage",
    "004.6": "Computer networks",
    "004.67": "Internet and wide area networks",
    "004.678": "Internet and wide area networks",
    "004.6782": "Cloud computing",
    "004.68": "Local area networks",
    "005": "Computer programming",
    "005.1": "Programming and algorithms",
    "005.11": "Programming techniques",
    "005.117": "Object-oriented programming",
    "005.12": "Software engineering",
    "005.13": "Programming languages",
    "005.133": "Specific programming languages",
    "005.14": "Software testing and verification",
    "005.2": "Programming for specific platforms",
    "005.276": "Web programming",
    "005.3": "Software and programs",
    "005.4": "Systems programming and operating systems",
    "005.43": "Operating systems",
    "005.44": "Operating systems",
    "005.45": "Compilers and translators",
    "005.5": "Application software",
    "005.54": "Spreadsheets and office software",
    "005.7": "Data and databases",
    "005.73": "Data structures",
    "005.74": "Databases and data management",
    "005.75": "Database management systems",
    "005.8": "Computer security",
    "005.82": "Cryptography",
    "006": "Special computer methods",
    "006.2": "Special computer methods",
    "006.3": "Artificial intelligence",
    "006.31": "Machine learning",
    "006.312": "Data mining",
    "006.32": "Neural networks",
    "006.35": "Natural language processing",
    "006.37": "Computer vision",
    "006.38": "Computer vision",
    "006.4": "Pattern recognition",
    "006.6": "Computer graphics",
    "006.7": "Multimedia systems",
    "006.76": "Multimedia systems",
}
BROAD = {"003": "Systems theory", "004": "Computer science", "005": "Computer programming", "006": "Special computer methods"}


def sql(v):
    if v is None:
        return "NULL"
    if isinstance(v, (int, float)):
        return str(v)
    s = str(v).replace("\\", "\\\\").replace("'", "''")
    return f"'{s}'"


def norm(s):
    s = (s or "").lower()
    s = re.sub(r"[^a-z0-9 ]+", " ", s)
    return re.sub(r"\s+", " ", s).strip()


def isbn10_ok(d):
    if not re.fullmatch(r"\d{9}[\dX]", d):
        return False
    total = sum((10 - i) * (10 if c == "X" else int(c)) for i, c in enumerate(d))
    return total % 11 == 0


def isbn13_ok(d):
    if not re.fullmatch(r"\d{13}", d):
        return False
    total = sum(int(c) * (1 if i % 2 == 0 else 3) for i, c in enumerate(d[:12]))
    return (10 - total % 10) % 10 == int(d[12])


def to13(d10):
    core = "978" + d10[:9]
    total = sum(int(c) * (1 if i % 2 == 0 else 3) for i, c in enumerate(core))
    return core + str((10 - total % 10) % 10)


def parse_isbn(raw):
    """Return (first valid ISBN-13 or None, raw string as recorded)."""
    if raw is None or str(raw).strip() == "":
        return None, None
    raw_s = str(raw).strip()
    for part in re.split(r"[|,;]", raw_s):
        tok = re.sub(r"\(.*", "", part)              # drop "(pbk.)" qualifiers
        d = re.sub(r"[^0-9Xx]", "", tok).upper()
        if isinstance(raw, int) and len(d) == 9:  # Excel stripped a leading zero from an ISBN-10
            d = "0" + d
        if len(d) == 13 and isbn13_ok(d):
            return d, raw_s
        if len(d) == 10 and isbn10_ok(d):
            return to13(d), raw_s
    return None, raw_s


def clean_title(t):
    return re.sub(r"[\s:;/,.]+$", "", str(t).strip())


def clean_author(a):
    if a is None or str(a).strip() == "":
        return None
    return re.sub(r"[\s.,]+$", "", str(a).strip()) + ("." if re.search(r"\b[A-Z]$", str(a).strip().rstrip(".")) else "")


def ddc_subjects(call):
    m = re.match(r"\s*(\d{3}(?:\.\d+)?)", str(call or ""))
    if not m:
        return []
    code = m.group(1)
    out = []
    broad = code[:3]
    if broad in BROAD:
        out.append((BROAD[broad], broad))
    # longest matching prefix
    for n in range(len(code), 3, -1):
        pref = code[:n].rstrip(".")
        if pref in DDC and pref != broad:
            name = DDC[pref]
            if name not in [o[0] for o in out]:
                out.append((name, pref))
            break
    return out


class UF:
    def __init__(self, n):
        self.p = list(range(n))

    def f(self, x):
        while self.p[x] != x:
            self.p[x] = self.p[self.p[x]]
            x = self.p[x]
        return x

    def u(self, a, b):
        a, b = self.f(a), self.f(b)
        if a != b:
            self.p[max(a, b)] = min(a, b)


def main(src, dst):
    ws = openpyxl.load_workbook(src, read_only=True).active
    header_seen = False
    rows = []
    for r in ws.iter_rows(values_only=True):
        if not header_seen:
            if r and r[0] == "Accession Date":
                header_seen = True
            continue
        if not any(v not in (None, "") for v in r):
            continue
        acc, isbn, author, title, call, barcode = (list(r) + [None] * 6)[:6]
        if barcode is None or title is None:
            print("skipping row without barcode/title:", r, file=sys.stderr)
            continue
        if isinstance(acc, datetime.datetime):
            acc = acc.date().isoformat()
        elif acc is not None:
            acc = str(acc).strip()[:10]
        i13, raw = parse_isbn(isbn)
        rows.append(dict(acc=acc, isbn13=i13, isbn_raw=raw, author=clean_author(author),
                         title=clean_title(title), call=str(call).strip() if call else None,
                         barcode=str(barcode).strip()))

    # ---- group rows into books (union-find on ISBN-13 and on title+author key) ----
    uf = UF(len(rows))
    first_by = {}
    for i, r in enumerate(rows):
        keys = ["T:" + norm(r["title"]) + "|" + norm(r["author"])]
        if r["isbn13"]:
            keys.append("I:" + r["isbn13"])
        for k in keys:
            if k in first_by:
                uf.u(first_by[k], i)
            else:
                first_by[k] = i
    groups = defaultdict(list)
    for i in range(len(rows)):
        groups[uf.f(i)].append(i)

    authors, subjects = {}, {}
    out = ["-- GENERATED by scripts/import_catalogue.py from 'Comp. Sc. Books.xlsx' — do not edit by hand.",
           f"-- {len(rows)} physical copies, {len(groups)} books.", "SET NAMES utf8mb4;", ""]
    book_sql, ba_sql, bs_sql, ed_sql, cp_sql = [], [], [], [], []
    book_id = ed_id = 0
    for root in sorted(groups):
        idx = groups[root]
        book_id += 1
        titles = Counter(rows[i]["title"] for i in idx)
        title = max(titles.items(), key=lambda kv: (kv[1], len(kv[0])))[0]
        auths = Counter(rows[i]["author"] for i in idx if rows[i]["author"])
        author = auths.most_common(1)[0][0] if auths else None
        key = norm(title) + "|" + norm(author)
        book_sql.append(f"({book_id},{sql(title)},{sql(key)})")
        if author:
            # MySQL's utf8mb4 collation is case-insensitive, so dedupe author names the same way
            aid = authors.setdefault(author.lower(), (len(authors) + 1, author))[0]
            ba_sql.append(f"({book_id},{aid},1)")
        subj_ids = set()
        for i in idx:
            for name, code in ddc_subjects(rows[i]["call"]):
                sid = subjects.setdefault(name, (len(subjects) + 1, code))[0]
                subj_ids.add(sid)
        for sid in sorted(subj_ids):
            bs_sql.append(f"({book_id},{sid})")
        editions = {}
        for i in sorted(idx, key=lambda i: (rows[i]["acc"] or "", rows[i]["barcode"])):
            r = rows[i]
            ekey = r["isbn13"] or "NOISBN"
            if ekey not in editions:
                ed_id += 1
                editions[ekey] = ed_id
                ed_sql.append(f"({ed_id},{book_id},{sql(r['isbn13'])},{sql(r['isbn_raw'])})")
            cp_sql.append(f"({editions[ekey]},{sql(r['barcode'])},{sql(r['call'])},{sql(r['acc'])},'AVAILABLE','IMPORT')")

    def emit(head, vals, chunk=200):
        for k in range(0, len(vals), chunk):
            out.append(head + "\n" + ",\n".join(vals[k:k + chunk]) + ";")

    emit("INSERT IGNORE INTO authors (author_id, name) VALUES", [f"({v[0]},{sql(v[1])})" for v in authors.values()])
    emit("INSERT IGNORE INTO subjects (subject_id, name, ddc_code) VALUES",
         [f"({v[0]},{sql(k)},{sql(v[1])})" for k, v in subjects.items()])
    emit("INSERT IGNORE INTO books (book_id, title, normalized_key) VALUES", book_sql)
    emit("INSERT IGNORE INTO book_authors (book_id, author_id, position) VALUES", ba_sql)
    emit("INSERT IGNORE INTO book_subjects (book_id, subject_id) VALUES", bs_sql)
    emit("INSERT IGNORE INTO editions (edition_id, book_id, isbn13, isbn_raw) VALUES", ed_sql)
    emit("INSERT IGNORE INTO book_copies (edition_id, barcode, call_number, accession_date, status, source) VALUES", cp_sql)
    with open(dst, "w", encoding="utf-8") as fh:
        fh.write("\n".join(out) + "\n")
    print(f"rows={len(rows)} books={book_id} editions={ed_id} copies={len(cp_sql)} "
          f"authors={len(authors)} subjects={len(subjects)} -> {dst}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print(__doc__)
        sys.exit(1)
    main(sys.argv[1], sys.argv[2])
