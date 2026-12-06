import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { BookCard, Loan } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { BarChart, Empty, ErrorBanner, Skeleton, Stat, fmtDate, fmtDateTime, rupees } from '../components/ui';

export default function LibrarianDashboard() {
  const { user } = useAuth();
  const sum = useQuery({ queryKey: ['an-summary'], queryFn: () => api<any>('/analytics/summary'), refetchInterval: 60_000 });
  const overdue = useQuery({ queryKey: ['overdue'], queryFn: () => api<Loan[]>('/loans/overdue') });
  const ready = useQuery({ queryKey: ['ready-shelf'], queryFn: () => api<any[]>('/holds/ready') });
  const popular = useQuery({ queryKey: ['popular', 30], queryFn: () => api<(BookCard & { score: number })[]>('/analytics/popular?window=30d&limit=6') });
  const trends = useQuery({ queryKey: ['trends', 12], queryFn: () => api<any>('/analytics/trends?weeks=12') });
  const s = sum.data;
  const cs = s?.copiesByStatus ?? {};
  const total = s?.copies || 1;
  return (
    <div className="stack" style={{ gap: 24 }}>
      <div className="page-head">
        <div><div className="eyebrow">Librarian dashboard</div><h1>Good to see you, {user!.fullName.split(' ')[0]}</h1><p className="muted">Collection health, circulation and holds at a glance.</p></div>
        <div className="row"><Link to="/circulation" className="btn lg">⇄ Open circulation desk</Link><Link to="/manage/new" className="btn ghost lg">+ Add book</Link></div>
      </div>
      {sum.error && <ErrorBanner error={sum.error} retry={sum.refetch} />}
      <div className="grid g4">
        {!s ? Array.from({ length: 4 }).map((_, i) => <div key={i} className="card"><Skeleton n={2} /></div>) : <>
          <Stat label="Titles (books)" value={s.books} sub={`${s.editions} editions · ${s.authors} authors`} tone="accent" to="/manage" />
          <Stat label="Physical copies" value={s.copies} sub={`${s.importedCopies} from the official catalogue`} tone="accent" />
          <Stat label="Overdue loans" value={s.overdueLoans} sub={`${s.activeLoans} active loans · ${s.dueToday} due today`} tone="accent" to="/circulation?tab=overdue" />
          <Stat label="Active holds" value={s.activeHolds} sub={`${s.readyHolds} on the pickup shelf · ${s.waitingHolds} waiting`} to="/circulation?tab=ready" tone="accent"  />
        </>}
      </div>
      {s && (
        <div className="card">
          <div className="card-head"><h3>Copy status</h3><span className="faint">Today: {s.loansToday} issued · {s.returnsToday} returned · {rupees(s.unpaidFines)} unpaid fines</span></div>
          <div className="meter" style={{ height: 16 }} role="img" aria-label="Copies by status">
            <span style={{ width: `${cs.AVAILABLE / total * 100}%`, background: '#2c6a50' }} />
            <span style={{ width: `${cs.ON_LOAN / total * 100}%`, background: '#1b2a4a' }} />
            <span style={{ width: `${cs.RESERVED / total * 100}%`, background: '#b8873b' }} />
            <span style={{ width: `${cs.WITHDRAWN / total * 100}%`, background: '#9aa09b' }} />
          </div>
          <div className="row" style={{ marginTop: 12, gap: 22, fontSize: '.88rem' }}>
            {[['Available', cs.AVAILABLE, '#2c6a50'], ['On loan (borrowed)', cs.ON_LOAN, '#1b2a4a'], ['Reserved', cs.RESERVED, '#b8873b'], ['Withdrawn', cs.WITHDRAWN, '#9aa09b']].map(([l, v, c]) =>
              <span key={l as string} className="row" style={{ gap: 6 }}><span style={{ width: 10, height: 10, borderRadius: 3, background: c as string }} />{l}: <b>{v as number}</b></span>)}
          </div>
        </div>
      )}
      <div className="split">
        <div className="stack" style={{ gap: 18 }}>
          <div className="card">
            <div className="card-head"><div><h2>Loans per week</h2><p className="faint">Last 12 weeks · from the nightly summary (refreshed {fmtDateTime(s?.lastRefresh)})</p></div><Link to="/analytics">Analytics →</Link></div>
            {trends.data ? <BarChart data={trends.data.weekly.map((w: any) => ({ label: new Date(w.week).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }), value: w.loans }))} format={v => `${v} loans`} /> : <Skeleton h={180} />}
          </div>
          <div className="card">
            <div className="card-head"><h2>Overdue loans</h2><Link to="/circulation?tab=overdue">Manage →</Link></div>
            {overdue.isLoading ? <Skeleton n={3} /> : overdue.data!.length === 0 ? <Empty glyph="✓" title="Nothing overdue" /> :
              <div className="table-wrap"><table className="table"><thead><tr><th>Book</th><th>Borrower</th><th>Due</th><th>Late</th></tr></thead><tbody>
                {overdue.data!.slice(0, 6).map(l => <tr key={l.id} className="overdue"><td><Link to={`/books/${l.bookId}`}>{l.title}</Link><div className="faint mono">{l.barcode}</div></td><td>{l.userName}<div className="faint">{l.memberCode}</div></td><td>{fmtDate(l.dueAt)}</td><td><span className="pill red">{l.daysOverdue} d</span></td></tr>)}
              </tbody></table></div>}
          </div>
        </div>
        <div className="stack" style={{ gap: 18 }}>
          <div className="card">
            <div className="card-head"><h3>Pickup shelf</h3><span className="pill gold">{ready.data?.length ?? 0}</span></div>
            {ready.data?.length === 0 && <p className="muted">No holds waiting for pickup.</p>}
            {ready.data?.map(h => <div key={h.id} style={{ padding: '8px 0', borderBottom: '1px solid var(--line)' }}><div style={{ fontWeight: 600 }}>{h.title}</div><div className="faint">{h.userName} ({h.memberCode}) · copy <span className="mono">{h.barcode}</span> · until {fmtDate(h.expiresAt)}</div></div>)}
          </div>
          <div className="card">
            <div className="card-head"><h3>Popular this month</h3></div>
            {popular.data?.length === 0 && <p className="muted">No loans in the last 30 days.</p>}
            {popular.data?.map((b, i) => <Link key={b.id} to={`/books/${b.id}`} className="row" style={{ padding: '7px 0', color: 'var(--ink)', borderBottom: '1px solid var(--line)' }}><span className="faint" style={{ width: 18 }}>{i + 1}</span><span style={{ flex: 1, fontWeight: 600, fontSize: '.9rem' }}>{b.title}</span><span className="pill green">{b.score}</span></Link>)}
          </div>
        </div>
      </div>
    </div>
  );
}
