import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, qs } from '../api/client';
import { roleLabel } from '../auth/AuthContext';
import { ErrorBanner, Skeleton, Status, errMsg, useToast } from '../components/ui';

export default function Members() {
  const qc = useQueryClient();
  const toast = useToast();
  const [q, setQ] = useState('');
  const [deb, setDeb] = useState('');
  useEffect(() => { const t = setTimeout(() => setDeb(q), 300); return () => clearTimeout(t); }, [q]);
  const users = useQuery({ queryKey: ['users', deb], queryFn: () => api<any[]>('/users' + qs({ q: deb })) });
  const policies = useQuery({ queryKey: ['policies'], queryFn: () => api<any[]>('/policies') });
  const status = useMutation({ mutationFn: ({ id, s }: { id: number; s: string }) => api(`/users/${id}/status`, { method: 'PATCH', body: { status: s } }), onSuccess: () => { toast('Member updated'); qc.invalidateQueries({ queryKey: ['users'] }); }, onError: e => toast(errMsg(e), 'error') });
  return (
    <div className="stack" style={{ gap: 22 }}>
      <div className="page-head"><div><div className="eyebrow">Librarian</div><h1>Members &amp; loan policy</h1><p className="muted">Suspend or reactivate members and configure role-based loan periods, limits and fines.</p></div></div>
      <div className="card">
        <div className="card-head"><div><h2>Loan policy</h2><p className="faint">Due date = issue date + loan days (end of day). Fines accrue per started day late, capped at the maximum.</p></div></div>
        {policies.isLoading ? <Skeleton n={5} /> : policies.error ? <ErrorBanner error={policies.error} /> :
          <div className="table-wrap"><table className="table"><thead><tr><th>Role</th><th>Loan days</th><th>Max loans</th><th>Fine / day (₹)</th><th>Max fine (₹)</th><th></th></tr></thead><tbody>{policies.data!.map(p => <PolicyRow key={p.role} p={p} />)}</tbody></table></div>}
      </div>
      <div className="card">
        <div className="card-head"><h2>Members</h2><input className="input" style={{ maxWidth: 320 }} placeholder="Search name, email or ID" value={q} onChange={e => setQ(e.target.value)} aria-label="Search members" /></div>
        {users.isLoading ? <Skeleton n={6} /> : <div className="table-wrap"><table className="table"><thead><tr><th>Name</th><th>Member ID</th><th>Role</th><th>Loans</th><th>Holds</th><th>Status</th><th></th></tr></thead><tbody>
          {users.data!.map(u => <tr key={u.id}><td><b>{u.fullName}</b><div className="faint">{u.email}</div></td><td className="mono">{u.memberCode}</td><td>{roleLabel[u.role]}</td><td>{u.activeLoans}{u.overdueLoans > 0 && <span className="pill red" style={{ marginLeft: 6 }}>{u.overdueLoans} overdue</span>}</td><td>{u.activeHolds}</td><td><Status s={u.status} /></td>
            <td>{u.role !== 'LIBRARIAN' && (u.status === 'ACTIVE' ? <button className="btn sm danger" onClick={() => status.mutate({ id: u.id, s: 'SUSPENDED' })}>Suspend</button> : <button className="btn sm" onClick={() => status.mutate({ id: u.id, s: 'ACTIVE' })}>Reactivate</button>)}</td></tr>)}
        </tbody></table></div>}
        <p className="faint" style={{ marginTop: 10 }}>Suspended members cannot borrow or place holds. Their waiting holds are skipped during promotion but keep their queue position.</p>
      </div>
    </div>
  );
}

function PolicyRow({ p }: { p: any }) {
  const qc = useQueryClient();
  const toast = useToast();
  const [f, setF] = useState(p);

  const dirty = JSON.stringify(f) !== JSON.stringify(p);

  const save = useMutation({
    mutationFn: () =>
      api(`/policies/${p.role}`, {
        method: 'PUT',
        body: {
          ...f,
          loanDays: Number(f.loanDays),
          maxLoans: Number(f.maxLoans),
          finePerDay: Number(f.finePerDay),
          maxFine: Number(f.maxFine),
        },
      }),
    onSuccess: () => {
      toast(`${roleLabel[p.role]} policy saved`);
      qc.invalidateQueries({ queryKey: ['policies'] });
    },
    onError: e => toast(errMsg(e), 'error'),
  });

  const num = (k: string) => (
    <input
      className="input"
      style={{ width: 100 }}
      type="number"
      value={f[k]}
      onChange={e => setF({ ...f, [k]: e.target.value })}
      aria-label={`${k} for ${p.role}`}
    />
  );

  return (
    <tr>
      <td><b>{roleLabel[p.role]}</b></td>
      <td>{num('loanDays')}</td>
      <td>{num('maxLoans')}</td>
      <td>{num('finePerDay')}</td>
      <td>{num('maxFine')}</td>
      <td>
        <button
          className="btn goal-update-btn"
          disabled={!dirty || save.isPending}
          onClick={() => save.mutate()}
        >
          {save.isPending ? 'Saving...' : 'Save'}
        </button>
      </td>
    </tr>
  );
}
