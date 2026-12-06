import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { Hold, Loan, Subject } from '../api/types';
import { roleLabel, useAuth } from '../auth/AuthContext';
import { ErrorBanner, Skeleton, Stat, Status, errMsg, fmtDate, rupees, useToast } from '../components/ui';

export default function Profile() {
  const { user } = useAuth();
  const qc = useQueryClient();
  const toast = useToast();
  const p = useQuery({ queryKey: ['profile'], queryFn: () => api<any>('/users/me/profile') });
  const subjects = useQuery({ queryKey: ['subjects'], queryFn: () => api<Subject[]>('/subjects'), staleTime: 600_000 });
  const loans = useQuery({ queryKey: ['loans', 'ALL'], queryFn: () => api<Loan[]>('/users/me/loans?status=ALL'), enabled: user?.role !== 'LIBRARIAN' });
  const holds = useQuery({ queryKey: ['holds', true], queryFn: () => api<Hold[]>('/users/me/holds?activeOnly=true'), enabled: user?.role !== 'LIBRARIAN' });
  const [picked, setPicked] = useState<Set<number>>(new Set());
  useEffect(() => { if (p.data) setPicked(new Set(p.data.interests.map((i: Subject) => i.id))); }, [p.data]);
  const save = useMutation({ mutationFn: () => api('/users/me/interests', { method: 'PUT', body: { subjectIds: [...picked] } }), onSuccess: () => { toast('Interests saved — recommendations updated'); qc.invalidateQueries({ queryKey: ['profile'] }); qc.invalidateQueries({ queryKey: ['recs'] }); }, onError: e => toast(errMsg(e), 'error') });
  if (p.isLoading) return <Skeleton h={40} n={5} />;
  if (p.error) return <ErrorBanner error={p.error} retry={p.refetch} />;
  const u = p.data.user, s = p.data.stats;
  const toggle = (id: number) => setPicked(prev => { const n = new Set(prev); n.has(id) ? n.delete(id) : n.add(id); return n; });
  const changed = p.data.interests.length !== picked.size || p.data.interests.some((i: Subject) => !picked.has(i.id));
  const active = loans.data?.filter(l => l.status === 'ACTIVE') ?? [];
  const history = loans.data?.filter(l => l.status === 'RETURNED') ?? [];
  return (
    <div className="stack" style={{ gap: 22 }}>
      <div className="card row" style={{ gap: 24, padding: 28 }}>
        <div style={{ width: 88, height: 88, borderRadius: '50%', background: 'var(--green)', color: '#fff', display: 'grid', placeItems: 'center', fontFamily: 'var(--serif)', fontSize: '2.1rem' }}>{u.fullName.split(' ').filter((w: string) => !w.endsWith('.')).map((w: string) => w[0]).slice(0, 2).join('')}</div>
        <div style={{ flex: 1 }}>
          <div className="eyebrow">{roleLabel[u.role]}</div>
          <h1>{u.fullName}</h1>
          <p className="muted">{u.email} · {u.department ?? 'Ashoka University'}</p>
          <div className="row" style={{ marginTop: 8 }}><span className="pill member-id mono">Member ID {u.memberCode}</span><Status s={u.status} />{p.data.policy && <span className="pill grey">Loan period {p.data.policy.loanDays} days · up to {p.data.policy.maxLoans} books · {rupees(p.data.policy.finePerDay)}/day fine</span>}</div>
        </div>
      </div>
      {u.status === 'SUSPENDED' && <div className="banner error">⚠ Your account is suspended. You can't borrow or place new holds; waiting holds keep their place in the queue.</div>}
      {u.role !== 'LIBRARIAN' && <div className="grid g4">
        <Stat label="Books borrowed (all time)" value={s.booksBorrowed} tone="accent" />
        <Stat label="On loan now" value={s.activeLoans} sub={s.overdueLoans ? `${s.overdueLoans} overdue` : 'None overdue'} to="/loans" tone="accent" />
        <Stat label="Active holds" value={s.activeHolds} to="/holds" tone="accent"/>
        <Stat label="Unpaid fines" value={rupees(s.unpaidFines)} tone="accent" to="/my-library?tab=fines" />
      </div>}
      <div className="split">
        <div className="stack" style={{ gap: 18 }}>
          {u.role !== 'LIBRARIAN' && (
            <div className="card">
              <div className="card-head"><h2>Active loans &amp; overdue</h2><Link to="/loans">Details →</Link></div>
              {active.length === 0 ? <p className="muted">Nothing on loan.</p> : active.map(l => <div key={l.id} className="row" style={{ padding: '8px 0', borderBottom: '1px solid var(--line)' }}><Link to={`/books/${l.bookId}`} style={{ flex: 1, fontWeight: 600 }}>{l.title}</Link>{l.overdue ? <span className="pill red">Overdue {l.daysOverdue}d · {rupees(l.accruingFine)}</span> : <span className="pill grey">Due {fmtDate(l.dueAt)}</span>}</div>)}
              <h3 style={{ margin: '18px 0 8px' }}>Active holds</h3>
              {holds.data?.length === 0 ? <p className="muted">No active holds.</p> : holds.data?.map(h => <div key={h.id} className="row" style={{ padding: '6px 0' }}><span style={{ flex: 1 }}>{h.title}</span>{h.status === 'READY' ? <Status s="READY" /> : <span className="pill navy">#{h.position} of {h.queueLength}</span>}</div>)}
              <h3 style={{ margin: '18px 0 8px' }}>Recent borrowing history</h3>
              {history.slice(0, 6).map(l => <div key={l.id} className="row faint" style={{ padding: '4px 0' }}><Link to={`/books/${l.bookId}`} style={{ flex: 1 }}>{l.title}</Link><span>returned {fmtDate(l.returnedAt)}</span></div>)}
              {history.length > 6 && <Link to="/my-library?tab=history">See all {history.length} →</Link>}
            </div>
          )}
          <div className="card">
            <div className="card-head"><div><h2>Reading interests</h2><p className="faint">Used by your recommendations. Subjects follow the library's Dewey classification.</p></div><button className="btn goal-update-btn" disabled={!changed || save.isPending} onClick={() => save.mutate()}>{save.isPending ? 'Saving…' : 'Save interests'}</button></div>
            <div>{subjects.data?.filter(x => (x.ddcCode ?? '').length > 3).map(x => <button key={x.id} type="button" onClick={() => toggle(x.id)} className={`pill ${picked.has(x.id) ? 'green' : 'grey'}`} style={{ border: 0, cursor: 'pointer', margin: '0 6px 8px 0', padding: '6px 12px', fontSize: '.82rem' }} aria-pressed={picked.has(x.id)}>{picked.has(x.id) ? '✓ ' : '+ '}{x.name}</button>)}</div>
          </div>
        </div>
        <div className="stack" style={{ gap: 18 }}>
          <div className="card"><div className="card-head"><h3>Lists I contribute to</h3><Link to="/lists">All →</Link></div>
            {p.data.listsContributed.length === 0 ? <p className="muted">None yet.</p> : p.data.listsContributed.map((l: any) => <Link key={l.id} to={`/lists/${l.id}`} className="row" style={{ padding: '6px 0', color: 'var(--ink)' }}><span style={{ flex: 1 }}>{l.title}</span><Status s={l.role} /></Link>)}
          </div>
          <div className="card stack">
            <h3>Quick links</h3>
            <Link to="/wishlist">♡ Wishlist ({s.wishlist})</Link>
            <Link to="/notifications">Notifications ({s.unreadNotifications} unread)</Link>
            <Link to="/goals">Daily reading goal ({u.dailyPageGoal} pages)</Link>
            <Link to="/recommendations">✦ Recommendations</Link>
          </div>
        </div>
      </div>
    </div>
  );
}
