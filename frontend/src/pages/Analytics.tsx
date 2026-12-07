import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { BookCard } from '../api/types';
import { BarChart, ErrorBanner, HBars, Skeleton, Stat, errMsg, fmtDateTime, rupees, useToast } from '../components/ui';

export default function Analytics() {
  const qc = useQueryClient();
  const toast = useToast();
  const [win, setWin] = useState('30d');
  const [weeks, setWeeks] = useState(12);
  const sum = useQuery({ queryKey: ['an-summary'], queryFn: () => api<any>('/analytics/summary') });
  const pop = useQuery({ queryKey: ['popular', win], queryFn: () => api<(BookCard & { score: number })[]>(`/analytics/popular?window=${win}&limit=10`) });
  const cur = useQuery({ queryKey: ['curated'], queryFn: () => api<(BookCard & { score: number })[]>('/analytics/curated?window=90d&limit=10') });
  const tr = useQuery({ queryKey: ['trends', weeks], queryFn: () => api<any>(`/analytics/trends?weeks=${weeks}`) });
  const refresh = useMutation({ mutationFn: () => api<any>('/analytics/refresh', { method: 'POST' }), onSuccess: r => { toast(`Summary rebuilt: ${r.cooccurrencePairs} co-occurrence pairs, ${r.popularRows} popular rows`); qc.invalidateQueries(); }, onError: e => toast(errMsg(e), 'error') });
  const s = sum.data;
  const wk = (w: string) => new Date(w).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
  return (
    <div className="stack" style={{ gap: 22 }}>
      <div className="page-head">
        <div><div className="eyebrow">Librarian</div><h1>Analytics</h1><p className="muted">Popular books, frequently curated titles and borrowing trends. Summaries are rebuilt nightly at 02:00 (last: {fmtDateTime(s?.lastRefresh)}).</p></div>
        <div className="row">
          <select className="input" style={{ width: 'auto' }} value={weeks} onChange={e => setWeeks(Number(e.target.value))} aria-label="Trend range"><option value={8}>Last 8 weeks</option><option value={12}>Last 12 weeks</option><option value={26}>Last 26 weeks</option><option value={52}>Last 52 weeks</option></select>
          <button className="btn ghost" onClick={() => refresh.mutate()} disabled={refresh.isPending}>{refresh.isPending ? 'Rebuilding…' : '↻ Rebuild summaries now'}</button>
        </div>
      </div>
      {sum.error && <ErrorBanner error={sum.error} retry={sum.refetch} />}
      <div className="grid g4">
        {!s ? [1, 2, 3, 4].map(i => <div key={i} className="card"><Skeleton n={2} /></div>) : <>
          <Stat label="Books / editions / copies" value={`${s.books} / ${s.editions} / ${s.copies}`} tone="accent" />
          <Stat label="Borrowed now" value={s.copiesByStatus.ON_LOAN} sub={`${s.overdueLoans} overdue`} tone="accent"/>
          <Stat label="Reserved for pickup" value={s.copiesByStatus.RESERVED} sub={`${s.activeHolds} active holds`} tone="accent" />
          <Stat label="Unpaid fines" value={rupees(s.unpaidFines)} sub={`${s.members} members · ${s.publicLists} public lists`} tone="accent" />
        </>}
      </div>
      <div className="grid g2">
        <div className="card"><div className="card-head"><div><h3>Loans per week</h3><p className="faint">Single series · hover a bar for the value</p></div></div>{tr.data ? <BarChart data={tr.data.weekly.map((w: any) => ({ label: wk(w.week), value: w.loans }))} format={v => `${v} loans`} /> : <Skeleton h={180} />}</div>
        <div className="card"><div className="card-head"><div><h3>Books added to reading lists per week</h3><p className="faint">Curation activity</p></div></div>{tr.data ? <BarChart data={tr.data.weekly.map((w: any) => ({ label: wk(w.week), value: w.listAdds }))} format={v => `${v} additions`} /> : <Skeleton h={180} />}</div>
      </div>
      <div className="grid g2">
        <div className="card">
          <div className="card-head"><h3>Popular books</h3><div className="row" style={{ gap: 4 }}>{['7d', '30d', '90d'].map(w => <button key={w} className={`btn sm ${win === w ? '' : 'ghost'}`} onClick={() => setWin(w)}>{w}</button>)}</div></div>
          {pop.isLoading ? <Skeleton n={6} /> : pop.data!.length === 0 ? <p className="muted">No loans in this window.</p> : <HBars rows={pop.data!.map(b => ({ key: b.id, value: b.score, label: <Link to={`/books/${b.id}`}>{b.title}</Link> }))} />}
          <p className="faint" style={{ marginTop: 8 }}>Score = 2 × loans + list additions; top-50 selected with a min-heap.</p>
        </div>
        <div className="card">
          <div className="card-head"><h3>Frequently curated (90 days)</h3></div>
          {cur.isLoading ? <Skeleton n={6} /> : cur.data!.length === 0 ? <p className="muted">No list activity yet.</p> : <HBars rows={cur.data!.map(b => ({ key: b.id, value: b.score, label: <Link to={`/books/${b.id}`}>{b.title}</Link> }))} />}
        </div>
      </div>
      <div className="grid g3">
        <div className="card"><h3 style={{ marginBottom: 10 }}>Loans by subject (90 days)</h3>{tr.data ? <HBars rows={tr.data.bySubject.map((r: any) => ({ key: r.name, label: r.name, value: Number(r.loans) }))} /> : <Skeleton n={5} />}</div>
        <div className="card"><h3 style={{ marginBottom: 10 }}>Loans by role (90 days)</h3>{tr.data ? <HBars rows={tr.data.byRole.map((r: any) => ({ key: r.role, label: r.role.charAt(0) + r.role.slice(1).toLowerCase(), value: Number(r.loans) }))} /> : <Skeleton n={5} />}</div>
        <div className="card"><h3 style={{ marginBottom: 10 }}>Collection by Dewey class</h3>{tr.data ? <HBars rows={tr.data.collectionBySubject.map((r: any) => ({ key: r.ddcCode, label: `${r.ddcCode} ${r.name}`, value: Number(r.books) }))} /> : <Skeleton n={4} />}</div>
      </div>
      <div className="card"><div className="card-head"><div><h3>Copies accessioned per year</h3><p className="faint">From the accession dates in the official catalogue</p></div></div>{tr.data ? <BarChart data={tr.data.accessionsByYear.map((r: any) => ({ label: String(r.year), value: Number(r.copies) }))} format={v => `${v} copies`} /> : <Skeleton h={180} />}</div>
    </div>
  );
}
