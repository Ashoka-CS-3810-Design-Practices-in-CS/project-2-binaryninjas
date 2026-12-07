import { FormEvent, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, api, qs } from '../api/client';
import type { Loan } from '../api/types';
import { Empty, ErrorBanner, Skeleton, Status, errMsg, fmtDate, fmtDateTime, rupees, useToast } from '../components/ui';

export default function Circulation() {
  const qc = useQueryClient();
  const [params, setParams] = useSearchParams();
  const tab = params.get('tab') ?? 'active';
  const refreshAll = () => ['loans-desk', 'overdue', 'ready-shelf', 'an-summary', 'borrower', 'fines-desk', 'book'].forEach(k => qc.invalidateQueries({ queryKey: [k] }));
  return (
    <div className="stack" style={{ gap: 22 }}>
      <div className="page-head"><div><div className="eyebrow">Librarian</div><h1>Circulation desk</h1><p className="muted">Scan a copy barcode and a member ID to issue; scan the barcode alone to return. Holds are promoted automatically.</p></div></div>
      <div className="desk"><IssuePanel onDone={refreshAll} /><ReturnPanel onDone={refreshAll} /></div>
      <BorrowerLookup />
      <div>
        <div className="tabs">{[['active', 'Active loans'], ['overdue', 'Overdue'], ['ready', 'Pickup shelf'], ['fines', 'Fines']].map(([k, l]) => <button key={k} className={`tab ${tab === k ? 'active' : ''}`} onClick={() => setParams({ tab: k })}>{l}</button>)}</div>
        {tab === 'active' && <LoansTable overdueOnly={false} />}
        {tab === 'overdue' && <LoansTable overdueOnly />}
        {tab === 'ready' && <ReadyShelf onDone={refreshAll} />}
        {tab === 'fines' && <FinesTable />}
      </div>
    </div>
  );
}

function IssuePanel({ onDone }: { onDone(): void }) {
  const [barcode, setBarcode] = useState('');
  const [borrower, setBorrower] = useState('');
  const [result, setResult] = useState<any>(null);
  const [err, setErr] = useState<ApiError | null>(null);
  const ref = useRef<HTMLInputElement>(null);
  const issue = useMutation({
    mutationFn: () => api<any>('/loans', { method: 'POST', body: { barcode, borrowerId: borrower } }),
    onSuccess: r => { setResult(r); setErr(null); setBarcode(''); onDone(); ref.current?.focus(); },
    onError: e => { setErr(e as ApiError); setResult(null); },
  });
  const submit = (e: FormEvent) => { e.preventDefault(); issue.mutate(); };
  return (
    <form className="card stack" onSubmit={submit}>
      <div className="card-head" style={{ marginBottom: 0 }}><h2>↗ Issue a book</h2></div>
      <div className="field"><label htmlFor="ib">Copy barcode</label><input id="ib" ref={ref} className={`input scan ${err?.field === 'barcode' ? 'invalid' : ''}`} value={barcode} onChange={e => setBarcode(e.target.value)} placeholder="Scan or type e.g. 73972" autoComplete="off" />{err?.field === 'barcode' && <span className="field-error">{err.message}</span>}</div>
      <div className="field"><label htmlFor="iu">Borrower ID</label><input id="iu" className={`input scan ${err?.field === 'borrower' ? 'invalid' : ''}`} value={borrower} onChange={e => setBorrower(e.target.value)} placeholder="Member ID (ST-1001) or email" autoComplete="off" />{err?.field === 'borrower' && <span className="field-error">{err.message}</span>}</div>
      <button className="btn goal-update-btn" disabled={!barcode.trim() || !borrower.trim() || issue.isPending}>{issue.isPending ? 'Issuing…' : 'Issue loan'}</button>
      {err && !err.field && <div className="result bad">⚠ {err.message}</div>}
      {result && <div className="result ok" role="status"><b>✓ Issued “{result.title}”</b><div>to {result.borrower.fullName} ({result.borrower.memberCode}, {result.borrower.role.toLowerCase()})</div><div>Due <b>{fmtDate(result.dueAt)}</b> · {result.loanDays}-day loan{result.fulfilledHoldId ? ' · hold fulfilled' : ''}</div></div>}
    </form>
  );
}

function ReturnPanel({ onDone }: { onDone(): void }) {
  const [barcode, setBarcode] = useState('');
  const [damaged, setDamaged] = useState(false);
  const [result, setResult] = useState<any>(null);
  const [err, setErr] = useState<ApiError | null>(null);
  const ret = useMutation({
    mutationFn: () => api<any>('/loans/return', { method: 'POST', body: { barcode, damaged } }),
    onSuccess: r => { setResult(r); setErr(null); setBarcode(''); setDamaged(false); onDone(); },
    onError: e => { setErr(e as ApiError); setResult(null); },
  });
  return (
    <form className="card stack" onSubmit={e => { e.preventDefault(); ret.mutate(); }}>
      <div className="card-head" style={{ marginBottom: 0 }}><h2>↩ Return a book</h2></div>
      <div className="field"><label htmlFor="rb">Copy barcode</label><input id="rb" className={`input scan ${err ? 'invalid' : ''}`} value={barcode} onChange={e => setBarcode(e.target.value)} placeholder="Scan the returned copy" autoComplete="off" />{err?.field === 'barcode' && <span className="field-error">{err.message}</span>}</div>
      <label className="check"><input type="checkbox" checked={damaged} onChange={e => setDamaged(e.target.checked)} />Copy is damaged — withdraw it instead of re-shelving</label>
      <button className="btn goal-update-btn" disabled={!barcode.trim() || ret.isPending}>{ret.isPending ? 'Processing…' : 'Check in'}</button>
      {err && !err.field && <div className="result bad">⚠ {err.message}</div>}
      {result && (
        <div className="result ok" role="status">
          <b>✓ Returned “{result.title}”</b><div>from {result.borrowerName} · due {fmtDate(result.dueAt)}</div>
          {Number(result.fine) > 0 ? <div className="pill red" style={{ marginTop: 6 }}>{result.daysLate} day(s) late · fine {rupees(result.fine)}</div> : <div className="faint">Returned on time — no fine.</div>}
          <div style={{ marginTop: 8 }}>
            {result.promotedHold ? <><Status s="RESERVED" /> Put on the pickup shelf for <b>{result.promotedHold.userName}</b> (notified; collect by {fmtDate(result.promotedHold.expiresAt)})</> :
              result.copyStatus === 'WITHDRAWN' ? <><Status s="WITHDRAWN" /> Copy withdrawn</> : <><Status s="AVAILABLE" /> Re-shelve — no one is waiting</>}
          </div>
        </div>
      )}
    </form>
  );
}

function BorrowerLookup() {
  const qc = useQueryClient();
  const toast = useToast();
  const [ref, setRef] = useState('');
  const [query, setQuery] = useState('');
  const b = useQuery({ queryKey: ['borrower', query], queryFn: () => api<any>('/users/lookup' + qs({ ref: query })), enabled: !!query, retry: false });
  const status = useMutation({ mutationFn: (s: string) => api(`/users/${b.data.user.id}/status`, { method: 'PATCH', body: { status: s } }), onSuccess: () => { toast('Member status updated'); qc.invalidateQueries({ queryKey: ['borrower'] }); }, onError: e => toast(errMsg(e), 'error') });
  return (
    <div className="card">
      <form className="row" onSubmit={e => { e.preventDefault(); setQuery(ref.trim()); }}>
        <h3 style={{ marginRight: 10 }}>Member lookup</h3>
        <input className="input" style={{ flex: 1, minWidth: 220 }} value={ref} onChange={e => setRef(e.target.value)} placeholder="Member ID or email" />
        <button className="btn ghost">Look up</button>
      </form>
      {b.isFetching && <div style={{ marginTop: 12 }}><Skeleton n={2} /></div>}
      {b.error && <div style={{ marginTop: 12 }}><ErrorBanner error={b.error} /></div>}
      {b.data && (
        <div style={{ marginTop: 16 }}>
          <div className="row"><b style={{ fontSize: '1.1rem' }}>{b.data.user.fullName}</b><span className="pill green">{b.data.user.memberCode}</span><Status s={b.data.user.status} /><span className="pill green">{b.data.user.role.toLowerCase()} · {b.data.policy.loanDays}-day loans · max {b.data.policy.maxLoans}</span><span className="spacer" />
            {b.data.unpaidFines > 0 && <span className="pill red">Unpaid {rupees(b.data.unpaidFines)}</span>}
            {b.data.user.role !== 'LIBRARIAN' && (b.data.user.status === 'ACTIVE' ? <button className="btn sm danger" onClick={() => status.mutate('SUSPENDED')}>Suspend</button> : <button className="btn sm" onClick={() => status.mutate('ACTIVE')}>Reactivate</button>)}
          </div>
          <div className="grid g2" style={{ marginTop: 12 }}>
            <div><div className="eyebrow">Loans ({b.data.loans.length})</div>{b.data.loans.map((l: Loan) => <div key={l.id} className="row faint" style={{ padding: '4px 0' }}><span className="mono">{l.barcode}</span><span style={{ flex: 1, color: 'var(--ink)' }}>{l.title}</span>{l.overdue ? <span className="pill red">overdue</span> : <span>due {fmtDate(l.dueAt)}</span>}</div>)}</div>
            <div><div className="eyebrow">Holds ({b.data.holds.length})</div>{b.data.holds.map((h: any) => <div key={h.id} className="row faint" style={{ padding: '4px 0' }}><span style={{ flex: 1, color: 'var(--ink)' }}>{h.title}</span>{h.status === 'READY' ? <Status s="READY">Ready · {h.readyBarcode}</Status> : <span>#{h.position}</span>}</div>)}</div>
          </div>
        </div>
      )}
    </div>
  );
}

function LoansTable({ overdueOnly }: { overdueOnly: boolean }) {
  const [q, setQ] = useState('');
  const loans = useQuery({ queryKey: [overdueOnly ? 'overdue' : 'loans-desk', q], queryFn: () => api<Loan[]>(`/loans/${overdueOnly ? 'overdue' : 'active'}` + qs({ q })) });
  return (
    <div className="stack">
      <input className="input" style={{ maxWidth: 360 }} value={q} onChange={e => setQ(e.target.value)} placeholder="Filter by member, barcode or title" aria-label="Filter loans" />
      {loans.isLoading ? <Skeleton n={5} h={40} /> : loans.error ? <ErrorBanner error={loans.error} retry={loans.refetch} /> :
        loans.data!.length === 0 ? <div className="card"><Empty glyph="✓" title={overdueOnly ? 'No overdue loans' : 'No active loans'} /></div> :
          <div className="table-wrap"><table className="table"><thead><tr><th>Book</th><th>Barcode</th><th>Borrower</th><th>Borrowed</th><th>Due</th><th>Status</th></tr></thead><tbody>
            {loans.data!.map(l => <tr key={l.id} className={l.overdue ? 'overdue' : ''}><td><Link to={`/books/${l.bookId}`} style={{ fontWeight: 600 }}>{l.title}</Link></td><td className="mono">{l.barcode}</td><td>{l.userName}<div className="faint">{l.memberCode} · {l.userRole?.toLowerCase()}</div></td><td>{fmtDate(l.borrowedAt)}</td><td>{fmtDate(l.dueAt)}</td><td>{l.overdue ? <span className="pill red">⚠ {l.daysOverdue}d overdue</span> : <Status s="ON_LOAN" />}</td></tr>)}
          </tbody></table></div>}
    </div>
  );
}

function ReadyShelf({ onDone }: { onDone(): void }) {
  const toast = useToast();
  const r = useQuery({ queryKey: ['ready-shelf'], queryFn: () => api<any[]>('/holds/ready') });
  const expire = useMutation({ mutationFn: () => api<any>('/holds/expire-now', { method: 'POST' }), onSuccess: d => { toast(`${d.expired} expired hold(s) processed`); onDone(); } });
  return (
    <div className="stack">
      <div className="row"><span className="faint">Uncollected holds expire 3 days after they become ready. The expiry job runs automatically every 15 minutes.</span><span className="spacer" /><button className="btn ghost sm" onClick={() => expire.mutate()}>Run expiry check now</button></div>
      {r.isLoading ? <Skeleton n={3} h={40} /> : r.data!.length === 0 ? <div className="card"><Empty glyph="◆" title="Pickup shelf is empty" /></div> :
        <div className="table-wrap"><table className="table"><thead><tr><th>Book</th><th>Copy</th><th>For</th><th>Ready since</th><th>Collect by</th></tr></thead><tbody>
          {r.data!.map(h => <tr key={h.id}><td><Link to={`/books/${h.bookId}`}>{h.title}</Link></td><td className="mono">{h.barcode}</td><td>{h.userName}<div className="faint">{h.memberCode}</div></td><td>{fmtDateTime(h.readyAt)}</td><td>{fmtDateTime(h.expiresAt)}</td></tr>)}
        </tbody></table></div>}
    </div>
  );
}

function FinesTable() {
  const qc = useQueryClient();
  const toast = useToast();
  const f = useQuery({ queryKey: ['fines-desk'], queryFn: () => api<any[]>('/fines') });
  const settle = useMutation({ mutationFn: ({ id, s }: { id: number; s: string }) => api(`/fines/${id}/settle`, { method: 'POST', body: { status: s } }), onSuccess: () => { toast('Fine updated'); qc.invalidateQueries({ queryKey: ['fines-desk'] }); }, onError: e => toast(errMsg(e), 'error') });
  if (f.isLoading) return <Skeleton n={4} h={40} />;
  if (f.data!.length === 0) return <div className="card"><Empty glyph="✓" title="No fines recorded" /></div>;
  return (
    <div className="table-wrap"><table className="table"><thead><tr><th>Member</th><th>Book</th><th>Days late</th><th>Amount</th><th>Status</th><th></th></tr></thead><tbody>
      {f.data!.map(x => <tr key={x.id}><td>{x.userName}<div className="faint">{x.memberCode}</div></td><td>{x.title}</td><td>{x.daysLate}</td><td>{rupees(x.amount)}</td><td><Status s={x.status} /></td><td>{x.status === 'UNPAID' && <div className="row" style={{ gap: 6 }}><button className="btn sm" onClick={() => settle.mutate({ id: x.id, s: 'PAID' })}>Mark paid</button><button className="btn sm ghost" onClick={() => settle.mutate({ id: x.id, s: 'WAIVED' })}>Waive</button></div>}</td></tr>)}
    </tbody></table></div>
  );
}
