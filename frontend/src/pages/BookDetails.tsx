import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { BookDetail, Edition } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { BookGrid, Cover, Empty, ErrorBanner, Modal, Skeleton, Status, errMsg, fmtDate, useToast } from '../components/ui';

export default function BookDetails() {
  const { id } = useParams();
  const { user } = useAuth();
  const qc = useQueryClient();
  const toast = useToast();
  const book = useQuery({ queryKey: ['book', id], queryFn: () => api<BookDetail>(`/books/${id}`) });
  const [listOpen, setListOpen] = useState(false);
  const isLib = user?.role === 'LIBRARIAN';
  const wish = useMutation({
    mutationFn: (on: boolean) => api(`/users/me/wishlist/${id}`, { method: on ? 'PUT' : 'DELETE' }),
    onSuccess: (_, on) => { toast(on ? 'Saved to your wishlist' : 'Removed from your wishlist'); qc.invalidateQueries({ queryKey: ['book', id] }); qc.invalidateQueries({ queryKey: ['wishlist'] }); qc.invalidateQueries({ queryKey: ['stats'] }); },
    onError: e => toast(errMsg(e), 'error'),
  });

  if (book.isLoading) return <div className="detail-hero"><div className="skel" style={{ aspectRatio: '2/3' }} /><div><Skeleton h={36} w="70%" /><Skeleton n={4} /></div></div>;
  if (book.error) return <ErrorBanner error={book.error} retry={book.refetch} />;
  const b = book.data!;
  const all = b.editions.flatMap(e => e.copies);
  const avail = all.filter(c => c.status === 'AVAILABLE').length;
  const circulating = all.filter(c => c.status !== 'WITHDRAWN').length;

  return (
    <div className="stack" style={{ gap: 28 }}>
      <nav className="faint"><Link to="/catalogue">Catalogue</Link> / {b.subjects[0] && <><Link to={`/catalogue?subject=${b.subjects[b.subjects.length - 1].id}`}>{b.subjects[b.subjects.length - 1].name}</Link> / </>}<span>{b.title}</span></nav>
      <section className="detail-hero">
        <Cover title={b.title} author={b.authors[0]?.name} url={b.coverUrl} />
        <div className="stack" style={{ gap: 16 }}>
          {b.status === 'WITHDRAWN' && <div className="banner warn">This title has been withdrawn from circulation.</div>}
          <div>
            <h1 style={{ fontSize: '2.3rem' }}>{b.title}</h1>
            <p style={{ fontSize: '1.08rem', marginTop: 8 }}>{b.authors.length ? <>by {b.authors.map((a, i) => <span key={a.id}>{i > 0 && '; '}<Link to={`/authors/${a.id}`}>{a.name}</Link></span>)}</> : <span className="muted">Author not recorded in the catalogue</span>}</p>
          </div>
          <div className="row">
            <span className={`avail ${avail ? 'yes' : 'no'}`} style={{ fontSize: '.95rem' }}>{avail ? `${avail} of ${circulating} copies available` : circulating ? `All ${circulating} copies are out` : 'No circulating copies'}</span>
            <span className="faint">· {b.editions.length} edition{b.editions.length > 1 ? 's' : ''}</span>
          </div>
          <div>{b.subjects.map(s => <Link key={s.id} className="tag" to={`/catalogue?subject=${s.id}`}>{s.ddcCode ? `${s.ddcCode} · ` : ''}{s.name}</Link>)}</div>
          {b.description && <p className="muted" style={{ maxWidth: 720 }}>{b.description}</p>}
          <div className="row">
            {!isLib && <button className={`btn ${b.inWishlist ? 'ghost' : ''}`} onClick={() => wish.mutate(!b.inWishlist)} disabled={wish.isPending}>{b.inWishlist ? '♥ In wishlist' : '♡ Add to wishlist'}</button>}
            <button className="btn ghost" onClick={() => setListOpen(true)}>☰ Add to reading list</button>
            {isLib && <Link className="btn goal-update-btn" to={`/manage/books/${b.id}`}>✎ Edit in catalogue</Link>}
          </div>
          <dl className="kv">
            <dt>Call number</dt><dd className="mono">{[...new Set(all.map(c => c.callNumber).filter(Boolean))].join(', ') || '—'}</dd>
            <dt>ISBN(s)</dt><dd className="mono">{b.editions.map(e => e.isbn13 ?? e.isbnRaw).filter(Boolean).join(', ') || 'Not recorded'}</dd>
            <dt>First accessioned</dt><dd>{fmtDate(all.map(c => c.accessionDate).filter(Boolean).sort()[0])}</dd>
            {b.publicLists.length > 0 && <><dt>On public lists</dt><dd>{b.publicLists.map((l, i) => <span key={l.id}>{i > 0 && ', '}<Link to={`/lists/${l.id}`}>{l.title}</Link></span>)}</dd></>}
          </dl>
        </div>
      </section>

      <section className="stack">
        <h2>Editions &amp; copies</h2>
        {b.editions.map(e => <EditionPanel key={e.id} e={e} bookId={b.id} isLib={isLib} />)}
      </section>

      {b.moreByAuthor.length > 0 && <section><h2 style={{ marginBottom: 16 }}>More by {b.authors[0]?.name}</h2><BookGrid books={b.moreByAuthor} /></section>}
      {b.similar.length > 0 && <section><h2 style={{ marginBottom: 16 }}>Related titles in {b.subjects[b.subjects.length - 1]?.name}</h2><BookGrid books={b.similar} /></section>}
      <AddToListModal open={listOpen} onClose={() => setListOpen(false)} bookId={b.id} />
    </div>
  );
}

function EditionPanel({ e, bookId, isLib }: { e: Edition; bookId: number; isLib: boolean }) {
  const qc = useQueryClient();
  const toast = useToast();
  const circulating = e.copies.filter(c => c.status !== 'WITHDRAWN').length;
  const allOut = circulating > 0 && e.counts.AVAILABLE === 0;
  const preview = useQuery({ queryKey: ['hold-preview', e.id], queryFn: () => api<any>(`/editions/${e.id}/hold-preview`), enabled: allOut && !isLib && !e.myHold && !e.myLoan });
  const queue = useQuery({ queryKey: ['queue', e.id], queryFn: () => api<any[]>(`/editions/${e.id}/queue`), enabled: isLib && e.queueLength > 0 });
  const refresh = () => { ['book', 'holds', 'stats', 'hold-preview'].forEach(k => qc.invalidateQueries({ queryKey: [k] })); };
  const place = useMutation({ mutationFn: () => api<any>(`/editions/${e.id}/holds`, { method: 'POST' }), onSuccess: r => { toast(`Hold placed — you are number ${r.position} of ${r.queueLength}.`); refresh(); }, onError: err => toast(errMsg(err), 'error') });
  const cancel = useMutation({ mutationFn: () => api(`/holds/${e.myHold!.id}`, { method: 'DELETE' }), onSuccess: () => { toast('Hold cancelled'); refresh(); }, onError: err => toast(errMsg(err), 'error') });

  return (
    <div className="edition">
      <div className="edition-head">
        <div style={{ flex: 1, minWidth: 220 }}>
          <div style={{ fontWeight: 700 }}>{e.editionLabel ?? 'Edition'}{e.publicationYear ? ` · ${e.publicationYear}` : ''}{e.publisher ? ` · ${e.publisher}` : ''}</div>
          <div className="faint mono">ISBN {e.isbn13 ?? (e.isbnRaw ? `${e.isbnRaw} (as recorded)` : 'not recorded')}</div>
        </div>
        <div className="row" style={{ gap: 6 }}>
          {(['AVAILABLE', 'ON_LOAN', 'RESERVED', 'WITHDRAWN'] as const).filter(s => e.counts[s] > 0).map(s => <Status key={s} s={s}>{e.counts[s]} {s === 'ON_LOAN' ? 'on loan' : s.toLowerCase()}</Status>)}
          {e.queueLength > 0 && <span className="pill navy">{e.queueLength} waiting</span>}
        </div>
        {!isLib && (
          <div style={{ minWidth: 240, textAlign: 'right' }}>
            {e.myLoan ? <span className="pill green">You have this on loan · due {fmtDate(e.myLoan.dueAt)}</span> :
              e.myHold ? (
                <div className="row" style={{ justifyContent: 'flex-end' }}>
                  {e.myHold.status === 'READY' ? <Status s="READY">Ready — collect by {fmtDate(e.myHold.expiresAt)}</Status> : <span className="pill navy">You are #{e.myHold.position} of {e.queueLength}</span>}
                  <button className="btn sm danger" onClick={() => cancel.mutate()} disabled={cancel.isPending}>Cancel hold</button>
                </div>
              ) : e.counts.AVAILABLE > 0 ? <span className="faint">Copies are available: borrow at the desk.</span> :
                circulating === 0 ? <span className="faint">No circulating copies</span> :
                  preview.data ? (
                    preview.data.canPlace ? (
                      <div className="row" style={{ justifyContent: 'flex-end' }}>
                        <span className="faint">{preview.data.queueLength} waiting · you'd be #{preview.data.wouldBePosition}</span>
                        <button className="btn sm" onClick={() => place.mutate()} disabled={place.isPending}>{place.isPending ? 'Placing…' : 'Place hold'}</button>
                      </div>
                    ) : <span className="faint">⚠ {preview.data.reason}</span>
                  ) : <Skeleton h={30} w={180} />}
          </div>
        )}
      </div>
      <div style={{ overflowX: 'auto' }}>
        <table className="table">
          <thead><tr><th>Barcode</th><th>Call number</th><th>Accession date</th><th>Shelf</th><th>Status</th><th>Due back</th></tr></thead>
          <tbody>{e.copies.map(c => <tr key={c.id}><td className="mono">{c.barcode}</td><td className="mono">{c.callNumber ?? '—'}</td><td>{fmtDate(c.accessionDate)}</td><td>{c.shelfLocation ?? '—'}</td><td><Status s={c.status} /></td><td>{c.dueAt ? fmtDate(c.dueAt) : '—'}</td></tr>)}</tbody>
        </table>
      </div>
      {isLib && queue.data && queue.data.length > 0 && (
        <div style={{ padding: '14px 20px', borderTop: '1px solid var(--line)' }}>
          <div className="eyebrow" style={{ marginBottom: 6 }}>Hold queue (FIFO)</div>
          {queue.data.map((h, i) => <div key={h.id} className="row faint" style={{ padding: '3px 0' }}><b style={{ color: 'var(--ink)' }}>{i + 1}.</b> {h.userName} <span className="mono">seq {h.seqNo}</span><Status s={h.status} />{h.userStatus === 'SUSPENDED' && <Status s="SUSPENDED">Suspended — skipped</Status>}</div>)}
        </div>
      )}
    </div>
  );
}

export function AddToListModal({ open, onClose, bookId }: { open: boolean; onClose(): void; bookId: number }) {
  const qc = useQueryClient();
  const toast = useToast();
  const lists = useQuery({ queryKey: ['editable-lists', bookId], queryFn: () => api<any[]>(`/lists/editable?bookId=${bookId}`), enabled: open });
  const [title, setTitle] = useState('');
  const add = useMutation({
    mutationFn: (listId: number) => api(`/lists/${listId}/entries/${bookId}`, { method: 'PUT', body: {} }),
    onSuccess: () => { toast('Added to the list'); qc.invalidateQueries({ queryKey: ['editable-lists', bookId] }); qc.invalidateQueries({ queryKey: ['lists'] }); },
    onError: e => toast(errMsg(e), 'error'),
  });
  const create = useMutation({
    mutationFn: async () => { const r = await api<{ id: number }>('/lists', { method: 'POST', body: { title, visibility: 'PRIVATE' } }); await api(`/lists/${r.id}/entries/${bookId}`, { method: 'PUT', body: {} }); },
    onSuccess: () => { toast('List created with this book'); setTitle(''); qc.invalidateQueries({ queryKey: ['editable-lists', bookId] }); qc.invalidateQueries({ queryKey: ['lists'] }); },
    onError: e => toast(errMsg(e), 'error'),
  });
  return (
    <Modal open={open} onClose={onClose} title="Add to a reading list">
      {lists.isLoading ? <Skeleton n={3} /> : lists.data?.length === 0 ? <p className="muted" style={{ marginBottom: 12 }}>You don't own or edit any lists yet.</p> :
        <div className="stack" style={{ gap: 6, marginBottom: 16 }}>
          {lists.data?.map(l => <div key={l.id} className="row" style={{ padding: '8px 0', borderBottom: '1px solid var(--line)' }}><span style={{ flex: 1, fontWeight: 600 }}>{l.title}</span><Status s={l.visibility} />{l.containsBook ? <span className="pill green">✓ Added</span> : <button className="btn sm" onClick={() => add.mutate(l.id)}>Add</button>}</div>)}
        </div>}
      <form className="row" onSubmit={e => { e.preventDefault(); if (title.trim()) create.mutate(); }}>
        <input className="input" style={{ flex: 1 }} placeholder="New private list title…" value={title} onChange={e => setTitle(e.target.value)} />
        <button className="btn ghost" disabled={!title.trim() || create.isPending}>Create &amp; add</button>
      </form>
    </Modal>
  );
}

export function NotFoundBook() { return <Empty title="Book not found" />; }
