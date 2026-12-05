import { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useQuery, keepPreviousData } from '@tanstack/react-query';
import { api, qs } from '../api/client';
import type { BookCard, Subject } from '../api/types';
import { BookGrid, Empty, ErrorBanner } from '../components/ui';

interface Page { items: BookCard[]; total: number; nextCursor?: string; nextPage?: number; sort: string; }

export default function Catalogue() {
  const [params, setParams] = useSearchParams();
  const q = params.get('q') ?? '';
  const subject = params.get('subject') ?? '';
  const yearFrom = params.get('yearFrom') ?? '';
  const yearTo = params.get('yearTo') ?? '';
  const available = params.get('available') === 'true';
  const sort = params.get('sort') ?? (q ? 'relevance' : 'title');
  const [text, setText] = useState(q);
  const [cursors, setCursors] = useState<string[]>([]); // stack of keyset cursors for "Previous"
  const [page, setPage] = useState(1);
  const subjects = useQuery({ queryKey: ['subjects'], queryFn: () => api<Subject[]>('/subjects'), staleTime: 600_000 });

  useEffect(() => setText(q), [q]);
  // 300 ms debounce on typing (A5 §7.2)
  useEffect(() => {
    const t = setTimeout(() => { if (text !== q) update({ q: text, sort: text ? (params.get('sort') ?? 'relevance') : 'title' }); }, 300);
    return () => clearTimeout(t);
  }, [text]); // eslint-disable-line
  const filterKey = [q, subject, yearFrom, yearTo, available, sort].join('|');
  useEffect(() => { setCursors([]); setPage(1); }, [filterKey]);

  const yearInvalid = !!yearFrom && !!yearTo && Number(yearFrom) > Number(yearTo);
  const cursor = cursors[cursors.length - 1];
  const query = useQuery({
    queryKey: ['books', filterKey, cursor, page],
    queryFn: () => api<Page>('/books' + qs({ q, subject, yearFrom, yearTo, available, sort, cursor, page: sort === 'relevance' ? page : undefined })),
    placeholderData: keepPreviousData, enabled: !yearInvalid,
  });

  function update(patch: Record<string, string | boolean>) {
    const p = new URLSearchParams(params);
    Object.entries(patch).forEach(([k, v]) => { if (v === '' || v === false) p.delete(k); else p.set(k, String(v)); });
    setParams(p, { replace: true });
  }
  const pageNo = sort === 'relevance' ? page : cursors.length + 1;
  const subjName = useMemo(() => subjects.data?.find(s => String(s.id) === subject)?.name, [subjects.data, subject]);
  const broad = subjects.data?.filter(s => (s.ddcCode ?? '').length === 3) ?? [];
  const specific = subjects.data?.filter(s => (s.ddcCode ?? '').length !== 3) ?? [];
  const hasFilters = subject || yearFrom || yearTo || available;

  return (
    <div>
      <div className="page-head">
        <div><div className="eyebrow">Computer Science collection</div><h1>Catalogue</h1><p className="muted">Every title in the official Ashoka CS catalogue, with live copy availability.</p></div>
      </div>
      <div className="cat-layout">
        <aside className="card filters" aria-label="Filters">
          <div className="field"><label htmlFor="cq">Search</label><div className="search-input"><input id="cq" className="input" value={text} onChange={e => setText(e.target.value)} placeholder="Title, author, subject, ISBN…" /></div></div>
          <div className="field"><label htmlFor="subj">Subject</label>
            <select id="subj" className="input" value={subject} onChange={e => update({ subject: e.target.value })}>
              <option value="">All subjects</option>
              <optgroup label="Broad classes">{broad.map(s => <option key={s.id} value={s.id}>{s.ddcCode} · {s.name} ({s.books})</option>)}</optgroup>
              <optgroup label="Specific subjects">{specific.map(s => <option key={s.id} value={s.id}>{s.name} ({s.books})</option>)}</optgroup>
            </select>
            <span className="faint">Subjects derived from Dewey call numbers</span>
          </div>
          <div className="field"><label>Publication year</label>
            <div className="row" style={{ flexWrap: 'nowrap' }}>
              <input className={`input ${yearInvalid ? 'invalid' : ''}`} type="number" placeholder="From" value={yearFrom} onChange={e => update({ yearFrom: e.target.value })} aria-label="Year from" />
              <input className={`input ${yearInvalid ? 'invalid' : ''}`} type="number" placeholder="To" value={yearTo} onChange={e => update({ yearTo: e.target.value })} aria-label="Year to" />
            </div>
            {yearInvalid ? <span className="field-error">“From” must not be after “To”.</span> : <span className="faint">The imported catalogue has no publication years; this filter applies to editions where librarians recorded one.</span>}
          </div>
          <label className="check"><input type="checkbox" checked={available} onChange={e => update({ available: e.target.checked })} />Available now only</label>
          <div className="field"><label htmlFor="sort">Sort by</label>
            <select id="sort" className="input" value={sort} onChange={e => update({ sort: e.target.value })}>
              <option value="relevance" disabled={!q}>Relevance{!q ? ' (needs a search)' : ''}</option>
              <option value="title">Title A–Z</option>
              <option value="title_desc">Title Z–A</option>
            </select>
          </div>
          {hasFilters && <button className="btn ghost sm" onClick={() => setParams(q ? { q } : {})}>Clear filters</button>}
        </aside>
        <section>
          <div className="row" style={{ marginBottom: 16 }}>
            <div className="muted" aria-live="polite">
              {query.data ? <><b style={{ color: 'var(--ink)' }}>{query.data.total.toLocaleString()}</b> {query.data.total === 1 ? 'book' : 'books'}{q && <> for “{q}”</>}{subjName && <> in {subjName}</>}</> : 'Searching…'}
            </div>
            <div className="spacer" />
            {query.isFetching && <span className="faint">Updating…</span>}
          </div>
          {yearInvalid ? <div className="banner warn">Fix the year range to see results.</div> :
            query.error ? <ErrorBanner error={query.error} retry={query.refetch} /> :
              query.data && query.data.items.length === 0 ? <div className="card"><Empty glyph="🔍" title="No match" action={<button className="btn sm" onClick={() => setParams({})}>Clear search</button>}>Try a different spelling, fewer words or remove a filter.</Empty></div> :
                <BookGrid books={query.data?.items} loading={query.isLoading} count={20} />}
          {query.data && query.data.items.length > 0 && (
            <nav className="row" style={{ justifyContent: 'center', marginTop: 32, gap: 14 }} aria-label="Pagination">
              <button className="btn ghost" disabled={pageNo === 1} onClick={() => { if (sort === 'relevance') setPage(p => p - 1); else setCursors(c => c.slice(0, -1)); window.scrollTo(0, 0); }}>← Previous</button>
              <span className="muted">Page {pageNo} of {Math.max(1, Math.ceil(Math.min(query.data.total, sort === 'relevance' ? 200 : Infinity) / 20))}</span>
              <button className="btn ghost" disabled={!(query.data.nextCursor || query.data.nextPage)} onClick={() => { if (sort === 'relevance') setPage(p => p + 1); else setCursors(c => [...c, query.data!.nextCursor!]); window.scrollTo(0, 0); }}>Next →</button>
            </nav>
          )}
          {sort === 'relevance' && (query.data?.total ?? 0) > 200 && <p className="faint" style={{ textAlign: 'center', marginTop: 8 }}>Relevance ranking shows the top 200 results; sort by title to browse everything.</p>}
        </section>
      </div>
    </div>
  );
}
