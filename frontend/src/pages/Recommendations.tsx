import { Link } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { BookCard } from '../api/types';
import { Cover, Empty, ErrorBanner, Skeleton } from '../components/ui';

export default function Recommendations() {
  const qc = useQueryClient();
  const r = useQuery({ queryKey: ['recs'], queryFn: () => api<{ items: BookCard[]; coldStart: boolean; seedCount: number; cached: boolean; method: string }>('/users/me/recommendations') });
  const popular = useQuery({ queryKey: ['popular-public'], queryFn: () => api<(BookCard & { score: number })[]>('/analytics/popular?window=30d&limit=8') });
  const refresh = async () => { await qc.fetchQuery({ queryKey: ['recs'], queryFn: () => api('/users/me/recommendations?refresh=true') }); };
  return (
    <div className="stack" style={{ gap: 24 }}>
      <div className="page-head">
        <div><div className="eyebrow">Discovery</div><h1>Recommended for you</h1><p className="muted">Explainable, rule-based suggestions computed inside the library system — no external AI.</p></div>
        <div className="row"><Link to="/profile" className="btn ghost">Edit interests</Link><button className="btn" onClick={refresh}>↻ Recalculate</button></div>
      </div>
      {r.data && <div className="banner info">ℹ {r.data.coldStart ? 'We don’t know your taste yet, so these are popular titles. Borrow, wishlist or add interests to personalise.' : `Built from ${r.data.seedCount} book(s) in your history, wishlist and lists, plus your interests.`} <span className="faint">{r.data.cached ? '(cached, refreshed every 10 min)' : ''}</span></div>}
      {r.isLoading ? <Skeleton n={5} h={90} /> : r.error ? <ErrorBanner error={r.error} retry={r.refetch} /> :
        r.data!.items.length === 0 ? <Empty title="No recommendations yet" /> :
          <div className="grid g2">
            {r.data!.items.map((b, i) => (
              <Link key={b.id} to={`/books/${b.id}`} className="card row" style={{ alignItems: 'flex-start', gap: 16, color: 'var(--ink)', flexWrap: 'nowrap' }}>
                <div style={{ width: 70 }}><Cover title={b.title} author={b.authors[0]} url={b.coverUrl} /></div>
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div className="row" style={{ gap: 6 }}><span className="faint">#{i + 1}</span><span className={`pill ${b.label === 'popular' ? 'gold' : 'green'}`}>{b.label}</span><span className={`avail ${b.availableCopies ? 'yes' : 'no'}`}>{b.availableCopies ? 'Available' : 'All out'}</span></div>
                  <div style={{ fontWeight: 700, marginTop: 4 }}>{b.title}</div>
                  <div className="faint">{b.authors.join('; ') || 'Author not recorded'}</div>
                  <ul style={{ margin: '8px 0 0', paddingLeft: 18, fontSize: '.86rem' }} className="muted">{b.reasons?.map(x => <li key={x}>{x}</li>)}</ul>
                </div>
                <div className="faint" title="Score">{b.score}</div>
              </Link>
            ))}
          </div>}
      {r.data && <p className="faint">Method: {r.data.method}. Co-occurrence and popularity come from the nightly 02:00 summary job.</p>}
      <div className="card">
        <div className="card-head"><h2>Popular in the library (30 days)</h2></div>
        {popular.data?.length === 0 ? <p className="muted">No circulation in the last 30 days.</p> :
          <div className="grid g2">{popular.data?.map((b, i) => <Link key={b.id} to={`/books/${b.id}`} className="row" style={{ color: 'var(--ink)', padding: '6px 0' }}><span className="faint" style={{ width: 20 }}>{i + 1}</span><span style={{ flex: 1, fontWeight: 600 }}>{b.title}</span><span className="faint">{b.authors[0]}</span></Link>)}</div>}
      </div>
    </div>
  );
}
