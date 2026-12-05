import { Link, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { Hold, Loan } from '../api/types';
import { Cover, Empty, ErrorBanner, Skeleton, Status, daysUntil, errMsg, fmtDate, rupees, useToast } from '../components/ui';

type Tab = 'loans' | 'holds' | 'history' | 'fines';

export default function MyLibrary({ fixed }: { fixed?: 'loans' | 'holds' }) {
  const [params, setParams] = useSearchParams();
  const tab = (fixed ?? params.get('tab') ?? 'loans') as Tab;
  const loans = useQuery({ queryKey: ['loans', 'ACTIVE'], queryFn: () => api<Loan[]>('/users/me/loans?status=ACTIVE') });
  const holds = useQuery({ queryKey: ['holds', false], queryFn: () => api<Hold[]>('/users/me/holds?activeOnly=false') });
  const history = useQuery({ queryKey: ['loans', 'RETURNED'], queryFn: () => api<Loan[]>('/users/me/loans?status=RETURNED'), enabled: tab === 'history' });
  const fines = useQuery({ queryKey: ['fines'], queryFn: () => api<any[]>('/users/me/fines'), enabled: tab === 'fines' });
  const activeHolds = holds.data?.filter(h => h.status === 'WAITING' || h.status === 'READY') ?? [];
  const title = fixed === 'loans' ? 'My Loans' : fixed === 'holds' ? 'My Holds' : 'My Library';
  const tabs: [Tab, string, number | undefined][] = [['loans', 'Loans', loans.data?.length], ['holds', 'Holds', activeHolds.length], ['history', 'Borrowing history', undefined], ['fines', 'Fines', undefined]];

  return (
    <div>
      <div className="page-head"><div><div className="eyebrow">My library</div><h1>{title}</h1><p className="muted">Loans, holds and your borrowing record. Renewals and returns happen at the circulation desk.</p></div></div>
      {!fixed && <div className="tabs" role="tablist">{tabs.map(([k, l, n]) => <button key={k} role="tab" aria-selected={tab === k} className={`tab ${tab === k ? 'active' : ''}`} onClick={() => setParams({ tab: k })}>{l}{n !== undefined && <span className="n">{n}</span>}</button>)}</div>}
      {tab === 'loans' && <LoansTab q={loans} />}
      {tab === 'holds' && <HoldsTab q={holds} />}
      {tab === 'history' && (history.isLoading ? <Skeleton n={5} h={40} /> : history.error ? <ErrorBanner error={history.error} retry={history.refetch} /> :
        history.data!.length === 0 ? <div className="card"><Empty title="No borrowing history yet" /></div> :
          <div className="table-wrap"><table className="table"><thead><tr><th>Book</th><th>Copy</th><th>Borrowed</th><th>Returned</th><th>Fine</th></tr></thead><tbody>
            {history.data!.map(l => <tr key={l.id}><td><Link to={`/books/${l.bookId}`} style={{ fontWeight: 600 }}>{l.title}</Link><div className="faint">{l.authors}</div></td><td className="mono">{l.barcode}</td><td>{fmtDate(l.borrowedAt)}</td><td>{fmtDate(l.returnedAt)}</td><td>{l.fine ? <Status s={l.fineStatus!}>{rupees(l.fine)} · {l.fineStatus?.toLowerCase()}</Status> : <span className="faint">On time</span>}</td></tr>)}
          </tbody></table></div>)}
      {tab === 'fines' && (fines.isLoading ? <Skeleton n={3} h={40} /> : fines.data!.length === 0 ? <div className="card"><Empty glyph="✓" title="No fines">You have always returned books on time.</Empty></div> :
        <div className="table-wrap"><table className="table"><thead><tr><th>Book</th><th>Days late</th><th>Amount</th><th>Status</th><th>Recorded</th></tr></thead><tbody>
          {fines.data!.map(f => <tr key={f.id}><td>{f.title}</td><td>{f.daysLate}</td><td>{rupees(f.amount)}</td><td><Status s={f.status} /></td><td>{fmtDate(f.createdAt)}</td></tr>)}
        </tbody></table></div>)}
    </div>
  );
}

function LoansTab({ q }: { q: any }) {
  if (q.isLoading) return <Skeleton n={4} h={70} />;
  if (q.error) return <ErrorBanner error={q.error} retry={q.refetch} />;
  const loans = q.data as Loan[];
  if (!loans.length) return <div className="card"><Empty glyph="📖" title="No loans yet" action={<Link to="/catalogue" className="btn sm">Find something to read</Link>}>Borrow books at the circulation desk with your member ID.</Empty></div>;
  return (
    <div className="card" style={{ padding: '6px 20px' }}>
      {loans.map(l => {
        const d = daysUntil(l.dueAt);
        return (
          <div key={l.id} className="book-row">
            <Link to={`/books/${l.bookId}`}><Cover title={l.title} author={l.authors} /></Link>
            <div style={{ flex: 1 }}>
              <Link to={`/books/${l.bookId}`} style={{ fontWeight: 700, color: 'var(--ink)' }}>{l.title}</Link>
              <div className="faint">{l.authors} · Copy <span className="mono">{l.barcode}</span> · {l.callNumber}</div>
              <div className="faint">Borrowed {fmtDate(l.borrowedAt)}</div>
            </div>
            <div style={{ textAlign: 'right' }} className="stack">
              {l.overdue ? <><Status s="EXPIRED">Overdue by {l.daysOverdue} day{l.daysOverdue > 1 ? 's' : ''}</Status><span className="faint">Fine so far {rupees(l.accruingFine)}</span></> :
                <><span className={`pill ${d <= 3 ? 'amber' : 'green'}`}>Due {fmtDate(l.dueAt)}</span><span className="faint">{d <= 0 ? 'Due today' : `${d} day${d > 1 ? 's' : ''} left`}</span></>}
            </div>
          </div>
        );
      })}
    </div>
  );
}

function HoldsTab({ q }: { q: any }) {
  const qc = useQueryClient();
  const toast = useToast();
  const cancel = useMutation({
    mutationFn: (id: number) => api(`/holds/${id}`, { method: 'DELETE' }),
    onSuccess: () => { toast('Hold cancelled. Queue positions behind you move up.'); ['holds', 'stats', 'book'].forEach(k => qc.invalidateQueries({ queryKey: [k] })); },
    onError: e => toast(errMsg(e), 'error'),
  });
  if (q.isLoading) return <Skeleton n={4} h={70} />;
  if (q.error) return <ErrorBanner error={q.error} retry={q.refetch} />;
  const holds = q.data as Hold[];
  const active = holds.filter(h => h.status === 'WAITING' || h.status === 'READY');
  const past = holds.filter(h => !(h.status === 'WAITING' || h.status === 'READY'));
  return (
    <div className="stack" style={{ gap: 18 }}>
      <div className="banner info">ℹ You can hold up to 5 titles. When a copy comes back, the first person in the queue gets 3 days to collect it.</div>
      {active.length === 0 ? <div className="card"><Empty glyph="◆" title="No active holds">When every copy of an edition is out, use “Place hold” on the book page.</Empty></div> :
        <div className="card" style={{ padding: '6px 20px' }}>
          {active.map(h => (
            <div key={h.id} className="book-row">
              <Link to={`/books/${h.bookId}`}><Cover title={h.title} author={h.authors} /></Link>
              <div style={{ flex: 1 }}>
                <Link to={`/books/${h.bookId}`} style={{ fontWeight: 700, color: 'var(--ink)' }}>{h.title}</Link>
                <div className="faint">{h.authors} · ISBN {h.isbn13 ?? '—'}</div>
                <div className="faint">Placed {fmtDate(h.placedAt)}</div>
                {h.status === 'READY' && <div className="banner success" style={{ marginTop: 8 }}>✓ Ready: collect copy <b className="mono">{h.readyBarcode}</b> by <b>{fmtDate(h.expiresAt)}</b></div>}
              </div>
              <div className="stack" style={{ alignItems: 'flex-end' }}>
                {h.status === 'WAITING' ? <span className="pill navy" style={{ fontSize: '.85rem' }}>You are #{h.position} of {h.queueLength}</span> : <Status s="READY" />}
                <button className="btn sm danger" onClick={() => cancel.mutate(h.id)} disabled={cancel.isPending}>Cancel</button>
              </div>
            </div>
          ))}
        </div>}
      {past.length > 0 && <div><h3 style={{ marginBottom: 10 }}>Past holds</h3><div className="table-wrap"><table className="table"><thead><tr><th>Book</th><th>Placed</th><th>Closed</th><th>Outcome</th></tr></thead><tbody>
        {past.map(h => <tr key={h.id}><td><Link to={`/books/${h.bookId}`}>{h.title}</Link></td><td>{fmtDate(h.placedAt)}</td><td>{fmtDate(h.closedAt)}</td><td><Status s={h.status} /></td></tr>)}
      </tbody></table></div></div>}
    </div>
  );
}
