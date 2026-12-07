import { FormEvent, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, api, qs } from '../api/client';
import type { BookCard, BookDetail, Edition, Subject } from '../api/types';
import { Cover, Empty, ErrorBanner, Field, Modal, Skeleton, Status, errMsg, fmtDate, useToast } from '../components/ui';

export default function CatalogueManagement() {
  const [q, setQ] = useState('');
  const [deb, setDeb] = useState('');
  const [cursors, setCursors] = useState<string[]>([]);
  useEffect(() => { const t = setTimeout(() => { setDeb(q); setCursors([]); }, 300); return () => clearTimeout(t); }, [q]);
  const cur = cursors[cursors.length - 1];
  const books = useQuery({ queryKey: ['manage-books', deb, cur], queryFn: () => api<{ items: BookCard[]; total: number; nextCursor?: string }>('/books' + qs({ q: deb, sort: 'title', cursor: cur })), placeholderData: keepPreviousData });
  const sum = useQuery({ queryKey: ['an-summary'], queryFn: () => api<any>('/analytics/summary') });
  return (
    <div className="stack" style={{ gap: 20 }}>
      <div className="page-head">
        <div><div className="eyebrow">Librarian</div><h1>Catalogue management</h1><p className="muted">Add and edit books, editions and physical copies. Imported records keep their original barcode, call number and accession date.</p></div>
        <Link to="/manage/new" className="btn lg">+ Add a new book</Link>
      </div>
      {sum.data && <div className="row" style={{ gap: 8 }}><span className="pill green">{sum.data.books} books</span><span className="pill green">{sum.data.editions} editions</span><span className="pill gold">{sum.data.copies} copies</span><span className="pill grey">{sum.data.subjects} subjects</span><span className="pill grey">{sum.data.authors} authors</span></div>}
      <div className="search-input" style={{ maxWidth: 520 }}><input className="input" value={q} onChange={e => setQ(e.target.value)} placeholder="Find a record by title, author, ISBN or barcode…" aria-label="Find a record" /></div>
      {books.error ? <ErrorBanner error={books.error} retry={books.refetch} /> : !books.data ? <Skeleton n={8} h={44} /> :
        books.data.items.length === 0 ? <div className="card"><Empty title="No records found" /></div> :
          <div className="table-wrap"><table className="table"><thead><tr><th></th><th>Title</th><th>Author(s)</th><th>Call no.</th><th>Editions</th><th>Copies</th><th></th></tr></thead><tbody>
            {books.data.items.map(b => <tr key={b.id}><td style={{ width: 48 }}><div style={{ width: 34 }}><Cover title={b.title} url={b.coverUrl} /></div></td><td><Link to={`/books/${b.id}`} style={{ fontWeight: 600 }}>{b.title}</Link></td><td className="muted">{b.authors.join('; ') || '—'}</td><td className="mono">{b.callNumber}</td><td>{b.editions}</td><td>{b.availableCopies}/{b.totalCopies} avail.</td><td><Link className="btn sm ghost" to={`/manage/books/${b.id}`}>Edit</Link></td></tr>)}
          </tbody></table></div>}
      {books.data && <div className="row" style={{ justifyContent: 'center' }}><button className="btn ghost sm" disabled={!cursors.length} onClick={() => setCursors(c => c.slice(0, -1))}>← Previous</button><span className="faint">Page {cursors.length + 1} · {books.data.total} records</span><button className="btn ghost sm" disabled={!books.data.nextCursor} onClick={() => setCursors(c => [...c, books.data!.nextCursor!])}>Next →</button></div>}
    </div>
  );
}

function SubjectPicker({ value, onChange }: { value: number[]; onChange(v: number[]): void }) {
  const subjects = useQuery({ queryKey: ['subjects'], queryFn: () => api<Subject[]>('/subjects'), staleTime: 600_000 });
  const [filter, setFilter] = useState('');
  const shown = subjects.data?.filter(s => s.name.toLowerCase().includes(filter.toLowerCase())) ?? [];
  return (
    <div>
      <input className="input" placeholder="Filter subjects…" value={filter} onChange={e => setFilter(e.target.value)} style={{ marginBottom: 8 }} />
      <div style={{ maxHeight: 150, overflowY: 'auto' }}>{shown.map(s => { const on = value.includes(s.id); return <button type="button" key={s.id} onClick={() => onChange(on ? value.filter(x => x !== s.id) : [...value, s.id])} className={`pill ${on ? 'green' : 'grey'}`} style={{ border: 0, cursor: 'pointer', margin: '0 6px 6px 0', padding: '5px 10px' }} aria-pressed={on}>{on ? '✓ ' : ''}{s.ddcCode ? `${s.ddcCode} ` : ''}{s.name}</button>; })}</div>
    </div>
  );
}

/** Live ISBN check (checksum + duplicates) as the librarian types (A4 A5, ER2). */
function useIsbnCheck(isbn: string, title?: string, author?: string) {
  const [deb, setDeb] = useState({ isbn, title, author });
  useEffect(() => { const t = setTimeout(() => setDeb({ isbn, title, author }), 400); return () => clearTimeout(t); }, [isbn, title, author]);
  return useQuery({ queryKey: ['dup', deb], queryFn: () => api<any>('/books/check-duplicate' + qs(deb)), enabled: !!(deb.isbn || deb.title) });
}

export function BookEditor() {
  const { id } = useParams();
  return id ? <EditBook id={Number(id)} /> : <NewBook />;
}

function NewBook() {
  const nav = useNavigate();
  const toast = useToast();
  const qc = useQueryClient();
  const [f, setF] = useState({ title: '', authors: '', description: '', isbn: '', editionLabel: '', publisher: '', publicationYear: '', subjectIds: [] as number[] });
  const [copies, setCopies] = useState([{ barcode: '', callNumber: '', shelfLocation: '' }]);
  const [err, setErr] = useState<ApiError | null>(null);
  const authors = f.authors.split(/;|\n/).map(s => s.trim()).filter(Boolean);
  const check = useIsbnCheck(f.isbn, f.title, authors[0]);
  const save = useMutation({
    mutationFn: (force: boolean) => api<{ bookId: number }>('/books', { method: 'POST', body: {
      title: f.title, description: f.description || null, authors, subjectIds: f.subjectIds, force,
      edition: { isbn: f.isbn, editionLabel: f.editionLabel || null, publisher: f.publisher || null, publicationYear: f.publicationYear ? Number(f.publicationYear) : null },
      copies: copies.filter(c => c.barcode.trim()),
    } }),
    onSuccess: r => { toast('Book added to the catalogue'); qc.invalidateQueries({ queryKey: ['manage-books'] }); nav(`/manage/books/${r.bookId}`); },
    onError: e => { setErr(e as ApiError); window.scrollTo(0, 0); },
  });
  const dupId = err?.code.includes(':') ? err.code.split(':')[1] : null;
  const fe = (k: string) => err?.field === k ? err.message : null;
  return (
    <form className="stack" style={{ gap: 20, maxWidth: 980 }} onSubmit={(e: FormEvent) => { e.preventDefault(); setErr(null); save.mutate(false); }}>
      <nav className="faint"><Link to="/manage">Catalogue management</Link> / New book</nav>
      <h1>Add a new book</h1>
      {err?.code.startsWith('POSSIBLE_DUPLICATE') && <div className="banner warn" role="alert">⚠ {err.message} <Link to={`/manage/books/${dupId}`} className="btn sm ghost">Open existing record</Link><button type="button" className="btn sm" onClick={() => save.mutate(true)}>Save anyway</button></div>}
      {err?.code.startsWith('DUPLICATE_ISBN') && <div className="banner error" role="alert">⚠ {err.message} <Link to={`/manage/books/${dupId}`} className="btn sm ghost">Open existing record</Link></div>}
      {err && !err.field && !err.code.includes(':') && <ErrorBanner error={err} />}
      <div className="card stack">
        <h2>Book</h2>
        <Field label="Title *" error={fe('title')}><input className={`input ${fe('title') ? 'invalid' : ''}`} value={f.title} onChange={e => setF({ ...f, title: e.target.value })} /></Field>
        {check.data?.similar?.length > 0 && <div className="banner warn">Similar records already exist: {check.data.similar.map((s: any) => <Link key={s.bookId} to={`/books/${s.bookId}`} style={{ marginRight: 8 }}>{s.title} ({s.authors ?? 'no author'})</Link>)} — consider adding a new edition instead.</div>}
        <Field label="Author(s) *" hint="Surname, Forename — separate multiple authors with ';'" error={fe('authors')}><input className={`input ${fe('authors') ? 'invalid' : ''}`} value={f.authors} onChange={e => setF({ ...f, authors: e.target.value })} placeholder="Cormen, Thomas H.; Leiserson, Charles E." /></Field>
        <Field label="Description"><textarea className="input" rows={3} value={f.description} onChange={e => setF({ ...f, description: e.target.value })} /></Field>
        <Field label="Subjects"><SubjectPicker value={f.subjectIds} onChange={v => setF({ ...f, subjectIds: v })} /></Field>
      </div>
      <div className="card stack">
        <h2>First edition</h2>
        <div className="grid g2">
          <Field label="ISBN (10 or 13 digits) *" error={fe('isbn') ?? (f.isbn.length >= 10 && check.data && check.data.isbnValid === false ? 'Check digit is wrong — please re-check the number.' : null)} hint={check.data?.isbn13 ? `✓ Valid · normalised ${check.data.isbn13}` : undefined}>
            <input className={`input mono ${fe('isbn') || (check.data?.isbnValid === false && f.isbn.length >= 10) ? 'invalid' : ''}`} value={f.isbn} onChange={e => setF({ ...f, isbn: e.target.value })} placeholder="978-0-262-04630-5" />
          </Field>
          <Field label="Publication year *" error={fe('publicationYear')}><input className={`input ${fe('publicationYear') ? 'invalid' : ''}`} type="number" value={f.publicationYear} onChange={e => setF({ ...f, publicationYear: e.target.value })} /></Field>
          <Field label="Edition"><input className="input" value={f.editionLabel} onChange={e => setF({ ...f, editionLabel: e.target.value })} placeholder="4th ed." /></Field>
          <Field label="Publisher"><input className="input" value={f.publisher} onChange={e => setF({ ...f, publisher: e.target.value })} /></Field>
        </div>
        {check.data?.isbnMatch && <div className="banner error">This ISBN is already catalogued as <Link to={`/manage/books/${check.data.isbnMatch.bookId}`}>{check.data.isbnMatch.title}</Link>. Add copies to that edition instead.</div>}
      </div>
      <div className="card stack">
        <div className="card-head" style={{ marginBottom: 0 }}><h2>Physical copies</h2><button type="button" className="btn sm ghost" onClick={() => setCopies([...copies, { barcode: '', callNumber: copies[copies.length - 1]?.callNumber ?? '', shelfLocation: '' }])}>+ Another copy</button></div>
        {fe('barcode') && <span className="field-error">{fe('barcode')}</span>}
        {copies.map((c, i) => <div key={i} className="row" style={{ flexWrap: 'nowrap' }}>
          <input className="input mono" placeholder="Barcode" value={c.barcode} onChange={e => setCopies(copies.map((x, j) => j === i ? { ...x, barcode: e.target.value } : x))} aria-label="Barcode" />
          <input className="input mono" placeholder="Call number (e.g. 005.1 COR-I)" value={c.callNumber} onChange={e => setCopies(copies.map((x, j) => j === i ? { ...x, callNumber: e.target.value } : x))} aria-label="Call number" />
          <input className="input" placeholder="Shelf" value={c.shelfLocation} onChange={e => setCopies(copies.map((x, j) => j === i ? { ...x, shelfLocation: e.target.value } : x))} aria-label="Shelf" />
          {copies.length > 1 && <button type="button" className="icon-btn" onClick={() => setCopies(copies.filter((_, j) => j !== i))} aria-label="Remove copy row">✕</button>}
        </div>)}
      </div>
      <div className="row" style={{ justifyContent: 'flex-end' }}><Link to="/manage" className="btn ghost">Cancel</Link><button className="btn lg" disabled={save.isPending}>{save.isPending ? 'Saving…' : 'Save book'}</button></div>
    </form>
  );
}

function EditBook({ id }: { id: number }) {
  const qc = useQueryClient();
  const toast = useToast();
  const book = useQuery({ queryKey: ['book', String(id)], queryFn: () => api<BookDetail>(`/books/${id}`) });
  const [f, setF] = useState<{ title: string; authors: string; description: string; subjectIds: number[] } | null>(null);
  const [addEd, setAddEd] = useState(false);
  useEffect(() => { if (book.data) setF({ title: book.data.title, authors: book.data.authors.map(a => a.name).join('; '), description: book.data.description ?? '', subjectIds: book.data.subjects.map(s => s.id) }); }, [book.data]);
  const inv = () => { qc.invalidateQueries({ queryKey: ['book', String(id)] }); qc.invalidateQueries({ queryKey: ['manage-books'] }); qc.invalidateQueries({ queryKey: ['an-summary'] }); };
  const save = useMutation({ mutationFn: () => api(`/books/${id}`, { method: 'PUT', body: { title: f!.title, description: f!.description || null, authors: f!.authors.split(';').map(s => s.trim()).filter(Boolean), subjectIds: f!.subjectIds } }), onSuccess: () => { toast('Book details saved'); inv(); }, onError: e => toast(errMsg(e), 'error') });
  const withdraw = useMutation({ mutationFn: (restore: boolean) => api(`/books/${id}/${restore ? 'restore' : 'withdraw'}`, { method: 'POST' }), onSuccess: (_, r) => { toast(r ? 'Book restored' : 'Book withdrawn (history kept)'); inv(); }, onError: e => toast(errMsg(e), 'error') });
  if (book.isLoading || !f) return <Skeleton h={40} n={6} />;
  if (book.error) return <ErrorBanner error={book.error} retry={book.refetch} />;
  const b = book.data!;
  return (
    <div className="stack" style={{ gap: 20 }}>
      <nav className="faint"><Link to="/manage">Catalogue management</Link> / {b.title}</nav>
      <div className="row"><h1 style={{ flex: 1 }}>Edit record</h1><Link to={`/books/${id}`} className="btn ghost">View public page</Link>
        {b.status === 'ACTIVE' ? <button className="btn danger" onClick={() => { if (confirm('Withdraw this book and all its available copies? Loan history is kept.')) withdraw.mutate(false); }}>Withdraw book</button> : <button className="btn" onClick={() => withdraw.mutate(true)}>Restore book</button>}</div>
      {b.status === 'WITHDRAWN' && <div className="banner warn">This book is withdrawn and hidden from search.</div>}
      <div className="split">
        <form className="card stack" onSubmit={e => { e.preventDefault(); save.mutate(); }}>
          <h2>Book details</h2>
          <Field label="Title"><input className="input" value={f.title} onChange={e => setF({ ...f, title: e.target.value })} /></Field>
          <Field label="Author(s)" hint="Separate with ';'"><input className="input" value={f.authors} onChange={e => setF({ ...f, authors: e.target.value })} /></Field>
          <Field label="Description"><textarea className="input" rows={4} value={f.description} onChange={e => setF({ ...f, description: e.target.value })} /></Field>
          <Field label="Subjects"><SubjectPicker value={f.subjectIds} onChange={v => setF({ ...f, subjectIds: v })} /></Field>
          <div className="row" style={{ justifyContent: 'flex-end' }}><button className="btn" disabled={save.isPending}>Save details</button></div>
        </form>
        <CoverUploader bookId={id} title={b.title} author={b.authors[0]?.name} url={b.coverUrl} onDone={inv} />
      </div>
      <div className="row"><h2 style={{ flex: 1 }}>Editions &amp; copies</h2><button className="btn" onClick={() => setAddEd(true)}>+ New edition</button></div>
      {b.editions.map(e => <EditionEditor key={e.id} e={e} onDone={inv} />)}
      <EditionModal open={addEd} onClose={() => setAddEd(false)} bookId={id} onDone={inv} />
    </div>
  );
}

function CoverUploader({ bookId, title, author, url, onDone }: { bookId: number; title: string; author?: string; url?: string | null; onDone(): void }) {
  const toast = useToast();
  const input = useRef<HTMLInputElement>(null);
  const [err, setErr] = useState<string | null>(null);
  const [preview, setPreview] = useState<string | null>(null);
  const upload = useMutation({
    mutationFn: (file: File) => { const fd = new FormData(); fd.append('file', file); return api(`/books/${bookId}/cover`, { method: 'POST', form: fd }); },
    onSuccess: () => { toast('Cover uploaded (status ACTIVE)'); setPreview(null); onDone(); },
    onError: e => { setErr(errMsg(e)); setPreview(null); },
  });
  const remove = useMutation({ mutationFn: () => api(`/books/${bookId}/cover`, { method: 'DELETE' }), onSuccess: () => { toast('Cover removed — placeholder shown'); onDone(); } });
  const pick = (file?: File) => {
    setErr(null);
    if (!file) return;
    if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) return setErr('Only JPEG, PNG and WebP images are accepted.');
    if (file.size > 2 * 1024 * 1024) return setErr(`That file is ${(file.size / 1048576).toFixed(1)} MB. Covers must be 2 MB or smaller.`);
    setPreview(URL.createObjectURL(file));
    upload.mutate(file);
  };
  return (
    <div className="card stack" style={{ alignItems: 'center' }}>
      <h2 style={{ alignSelf: 'flex-start' }}>Cover image</h2>
      <div style={{ width: 170 }}><Cover title={title} author={author} url={preview ?? url} /></div>
      {upload.isPending && <div className="faint">Uploading… (pending → active)</div>}
      {err && <span className="field-error">{err}</span>}
      <input ref={input} type="file" accept="image/jpeg,image/png,image/webp" hidden onChange={e => { pick(e.target.files?.[0]); e.target.value = ''; }} />
      <div className="row"><button className="btn" onClick={() => input.current?.click()} disabled={upload.isPending}>{url ? 'Replace cover' : 'Upload cover'}</button>{url && <button className="btn ghost" onClick={() => remove.mutate()}>Remove</button>}</div>
      <span className="faint">JPEG, PNG or WebP · max 2 MB</span>
    </div>
  );
}

function EditionEditor({ e, onDone }: { e: Edition; onDone(): void }) {
  const toast = useToast();
  const [edit, setEdit] = useState(false);
  const [c, setC] = useState({ barcode: '', callNumber: e.copies[0]?.callNumber ?? '', shelfLocation: '' });
  const [cErr, setCErr] = useState<string | null>(null);
  const addCopy = useMutation({ mutationFn: () => api(`/editions/${e.id}/copies`, { method: 'POST', body: c }), onSuccess: () => { toast('Copy added'); setC({ ...c, barcode: '' }); setCErr(null); onDone(); }, onError: err => setCErr(errMsg(err)) });
  const withdraw = useMutation({ mutationFn: (copyId: number) => api(`/copies/${copyId}/withdraw`, { method: 'PATCH', body: { reason: 'Withdrawn by librarian' } }), onSuccess: () => { toast('Copy withdrawn'); onDone(); }, onError: err => toast(errMsg(err), 'error') });
  return (
    <div className="edition">
      <div className="edition-head">
        <div style={{ flex: 1 }}><b>{e.editionLabel ?? 'Edition'}{e.publicationYear ? ` · ${e.publicationYear}` : ''}{e.publisher ? ` · ${e.publisher}` : ''}</b><div className="faint mono">ISBN {e.isbn13 ?? 'not recorded'}{e.isbnRaw && e.isbnRaw !== e.isbn13 ? ` · recorded as “${e.isbnRaw}”` : ''}</div></div>
        <button className="btn sm ghost" onClick={() => setEdit(true)}>Edit edition</button>
      </div>
      <div style={{ overflowX: 'auto' }}><table className="table"><thead><tr><th>Barcode</th><th>Call number</th><th>Accessioned</th><th>Shelf</th><th>Source</th><th>Status</th><th></th></tr></thead><tbody>
        {e.copies.map(cp => <tr key={cp.id}><td className="mono">{cp.barcode}</td><td className="mono">{cp.callNumber ?? '—'}</td><td>{fmtDate(cp.accessionDate)}</td><td>{cp.shelfLocation ?? '—'}</td><td><span className="pill grey">{cp.source === 'IMPORT' ? 'Excel import' : 'Manual'}</span></td><td><Status s={cp.status} /></td>
          <td>{cp.status === 'AVAILABLE' && <button className="btn sm danger" onClick={() => { if (confirm(`Withdraw copy ${cp.barcode}?`)) withdraw.mutate(cp.id); }}>Withdraw</button>}</td></tr>)}
      </tbody></table></div>
      <form className="row" style={{ padding: '12px 20px', borderTop: '1px solid var(--line)', flexWrap: 'nowrap' }} onSubmit={ev => { ev.preventDefault(); addCopy.mutate(); }}>
        <input className="input mono" placeholder="New barcode" value={c.barcode} onChange={ev => setC({ ...c, barcode: ev.target.value })} aria-label="New copy barcode" />
        <input className="input mono" placeholder="Call number" value={c.callNumber} onChange={ev => setC({ ...c, callNumber: ev.target.value })} aria-label="Call number" />
        <input className="input" placeholder="Shelf" value={c.shelfLocation} onChange={ev => setC({ ...c, shelfLocation: ev.target.value })} aria-label="Shelf location" />
        <button className="btn sm" disabled={!c.barcode.trim() || addCopy.isPending}>+ Add copy</button>
      </form>
      {cErr && <div style={{ padding: '0 20px 12px' }}><span className="field-error">{cErr}</span></div>}
      <EditionModal open={edit} onClose={() => setEdit(false)} edition={e} onDone={onDone} />
    </div>
  );
}

function EditionModal({ open, onClose, bookId, edition, onDone }: { open: boolean; onClose(): void; bookId?: number; edition?: Edition; onDone(): void }) {
  const toast = useToast();
  const [f, setF] = useState({ isbn: '', editionLabel: '', publisher: '', publicationYear: '' });
  const [err, setErr] = useState<ApiError | null>(null);
  useEffect(() => { if (open) { setF({ isbn: edition?.isbn13 ?? '', editionLabel: edition?.editionLabel ?? '', publisher: edition?.publisher ?? '', publicationYear: edition?.publicationYear ? String(edition.publicationYear) : '' }); setErr(null); } }, [open]); // eslint-disable-line
  const check = useIsbnCheck(f.isbn);
  const save = useMutation({
    mutationFn: () => { const body = { ...f, publicationYear: f.publicationYear ? Number(f.publicationYear) : null }; return edition ? api(`/editions/${edition.id}`, { method: 'PUT', body }) : api(`/books/${bookId}/editions`, { method: 'POST', body }); },
    onSuccess: () => { toast(edition ? 'Edition updated' : 'Edition created'); onDone(); onClose(); },
    onError: e => setErr(e as ApiError),
  });
  const fe = (k: string) => err?.field === k ? err.message : null;
  return (
    <Modal open={open} onClose={onClose} title={edition ? 'Edit edition' : 'New edition'}>
      <form className="stack" onSubmit={e => { e.preventDefault(); save.mutate(); }}>
        {err && !err.field && <ErrorBanner error={err} />}
        <Field label={`ISBN${edition ? '' : ' *'}`} error={fe('isbn') ?? (f.isbn.length >= 10 && check.data?.isbnValid === false ? 'Check digit is wrong.' : null)} hint={check.data?.isbn13 ? `✓ Valid ${check.data.isbn13}${check.data.isbnMatch && check.data.isbnMatch.editionId !== edition?.id ? ' — already catalogued!' : ''}` : undefined}><input className="input mono" value={f.isbn} onChange={e => setF({ ...f, isbn: e.target.value })} /></Field>
        <Field label={`Publication year${edition ? '' : ' *'}`} error={fe('publicationYear')}><input className="input" type="number" value={f.publicationYear} onChange={e => setF({ ...f, publicationYear: e.target.value })} /></Field>
        <Field label="Edition label"><input className="input" value={f.editionLabel} onChange={e => setF({ ...f, editionLabel: e.target.value })} placeholder="2nd ed." /></Field>
        <Field label="Publisher"><input className="input" value={f.publisher} onChange={e => setF({ ...f, publisher: e.target.value })} /></Field>
        <div className="row" style={{ justifyContent: 'flex-end' }}><button type="button" className="btn ghost" onClick={onClose}>Cancel</button><button className="btn" disabled={save.isPending}>Save</button></div>
      </form>
    </Modal>
  );
}
