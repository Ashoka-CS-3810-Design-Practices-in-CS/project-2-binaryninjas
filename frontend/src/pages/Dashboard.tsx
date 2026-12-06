import { Link, useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { FormEvent, useState } from 'react';
import { api } from '../api/client';
import type { BookCard, Goal, Hold, ListSummary, Loan } from '../api/types';
import { roleLabel, useAuth } from '../auth/AuthContext';
import { BookGrid, Cover, Empty, ErrorBanner, Skeleton, Stat, Status, daysUntil, fmtDate, rupees } from '../components/ui';
import { GoalWidget } from './Goals';
import LibrarianDashboard from './LibrarianDashboard';

const GREETING = () => { const h = new Date().getHours(); return h < 12 ? 'Good morning' : h < 17 ? 'Good afternoon' : 'Good evening'; };

export default function Dashboard() {
  const { user } = useAuth();
  if (user!.role === 'LIBRARIAN') return <LibrarianDashboard />;
  return <MemberDashboard />;
}

const INTRO: Record<string, string> = {
  STUDENT: 'Your loans, holds and course reading in one place.',
  PROFESSOR: 'Manage course reading lists and keep track of what your students are reading.',
  RESEARCHER: 'Extended loans, research shelves and new acquisitions in your fields.',
  STAFF: 'Borrow, reserve and keep up with what is new on the shelves.',
};

function MemberDashboard() {
  const { user } = useAuth();
  const nav = useNavigate();
  const [q, setQ] = useState('');
  const stats = useQuery({ queryKey: ['stats'], queryFn: () => api<any>('/users/me/stats') });
  const loans = useQuery({ queryKey: ['loans', 'ACTIVE'], queryFn: () => api<Loan[]>('/users/me/loans?status=ACTIVE') });
  const holds = useQuery({ queryKey: ['holds', true], queryFn: () => api<Hold[]>('/users/me/holds?activeOnly=true') });
  const recs = useQuery({ queryKey: ['recs'], queryFn: () => api<{ items: BookCard[] }>('/users/me/recommendations') });
  const lists = useQuery({ queryKey: ['lists'], queryFn: () => api<ListSummary[]>('/lists') });
  const courses = useQuery({ queryKey: ['courses'], queryFn: () => api<any[]>('/courses/mine'), enabled: user!.role === 'PROFESSOR' || user!.role === 'STUDENT' });
  const recent = useQuery({ queryKey: ['recent'], queryFn: () => api<BookCard[]>('/books/recent?limit=6') });
  const goal = useQuery({ queryKey: ['goal'], queryFn: () => api<Goal>('/users/me/reading-goal') });
  const s = stats.data;
  const search = (e: FormEvent) => { e.preventDefault(); nav(`/catalogue?q=${encodeURIComponent(q)}`); };
  const ready = holds.data?.filter(h => h.status === 'READY') ?? [];
  const role = user!.role;

  return (
    <div className="stack" style={{ gap: 24 }}>
      <div className="page-head">
        <div><div className="eyebrow">{roleLabel[role]} dashboard</div><h1>{GREETING()}, {user!.fullName.split(' ').slice(role === 'PROFESSOR' || role === 'RESEARCHER' ? 1 : 0)[0]}</h1><p className="muted">{INTRO[role]}</p></div>
        <form onSubmit={search} className="row" style={{ minWidth: 340 }}>
          <div className="search-input" style={{ flex: 1 }}><input className="input" placeholder="Search books, authors, subjects…" value={q} onChange={e => setQ(e.target.value)} aria-label="Search" /></div>
          <button className="btn">Search</button>
        </form>
      </div>

      {ready.map(h => <div key={h.id} className="banner success" role="status">✓ <b>Ready to collect:</b> “{h.title}” — pick it up at the circulation desk by <b>{fmtDate(h.expiresAt)}</b> (copy {h.readyBarcode}).<Link to="/holds" className="btn sm" style={{ marginLeft: 'auto' }}>View hold</Link></div>)}
      {s?.overdueLoans > 0 && <div className="banner error" role="alert">⚠ You have {s.overdueLoans} overdue loan{s.overdueLoans > 1 ? 's' : ''}. Fines grow daily until returned.<Link to="/loans" className="btn sm danger" style={{ marginLeft: 'auto' }}>See loans</Link></div>}

      <div className="grid g4">
        {stats.isLoading ? Array.from({ length: 4 }).map((_, i) => <div key={i} className="card"><Skeleton n={2} /></div>) : <>
          <Stat label="Books on loan" value={s?.activeLoans ?? 0} sub={s?.dueSoon ? `${s.dueSoon} due in the next 3 days` : 'Nothing due soon'} tone="accent" to="/loans" />
          <Stat label="Active holds" value={s?.activeHolds ?? 0} sub={`${s?.readyHolds ?? 0} ready · max 5`} to="/holds" tone="accent" />
          <Stat label="Wishlist" value={s?.wishlist ?? 0} sub="Saved for later" to="/wishlist" tone="accent"/>
          <Stat label="Unpaid fines" value={rupees(s?.unpaidFines)} sub={role === 'RESEARCHER' || role === 'PROFESSOR' ? 'Extended loan period applies' : 'Pay at the desk'}  to="/profile" tone="accent" />
        </>}
      </div>

      <div className="split">
        <div className="stack" style={{ gap: 18 }}>
          <div className="card">
            <div className="card-head"><h2>Due soon</h2><Link to="/loans">All loans →</Link></div>
            {loans.isLoading ? <Skeleton n={3} h={50} /> : loans.error ? <ErrorBanner error={loans.error} retry={loans.refetch} /> :
              loans.data!.length === 0 ? <Empty glyph="📖" title="No loans yet" action={<Link to="/catalogue" className="btn sm">Browse the catalogue</Link>}>Borrow books at the circulation desk.</Empty> :
                loans.data!.slice(0, 4).map(l => {
                  const d = daysUntil(l.dueAt);
                  return (
                    <Link to={`/books/${l.bookId}`} key={l.id} className="book-row" style={{ color: 'inherit', textDecoration: 'none' }}>
                      <Cover title={l.title} author={l.authors} />
                      <div style={{ flex: 1 }}><div style={{ fontWeight: 700 }}>{l.title}</div><div className="faint">{l.authors} · Copy {l.barcode}</div></div>
                      <div style={{ textAlign: 'right' }}>{l.overdue ? <Status s="EXPIRED">{l.daysOverdue} day(s) overdue</Status> : <span className={`pill ${d <= 3 ? 'amber' : 'grey'}`}>Due {fmtDate(l.dueAt)}</span>}</div>
                    </Link>
                  );
                })}
          </div>

          {role === 'PROFESSOR' && <CoursesCard courses={courses.data} />}

          <div className="card">
            <div className="card-head"><div><h2>Recommended for you</h2><p className="faint">Based on your borrowing, wishlist, lists and interests</p></div><Link to="/recommendations">Why these? →</Link></div>
            <BookGrid books={recs.data?.items.slice(0, role === 'STAFF' ? 4 : 5)} loading={recs.isLoading} count={5} />
          </div>

          {(role === 'RESEARCHER' || role === 'STAFF') && (
            <div className="card">
              <div className="card-head"><div><h2>Recently added to the collection</h2><p className="faint">Latest accessions from the catalogue</p></div><Link to="/catalogue">Browse →</Link></div>
              <BookGrid books={recent.data} loading={recent.isLoading} count={6} />
            </div>
          )}
        </div>

        <div className="stack" style={{ gap: 18 }}>
          {goal.data && <GoalWidget g={goal.data} compact />}
          <div className="card">
            <div className="card-head"><h3>My holds</h3><Link to="/holds">Manage →</Link></div>
            {holds.isLoading ? <Skeleton n={3} /> : holds.data!.length === 0 ? <p className="muted">No active holds. When every copy is out, place a hold from the book page.</p> :
              holds.data!.map(h => (
                <div key={h.id} className="row" style={{ padding: '8px 0', borderBottom: '1px solid var(--line)' }}>
                  <Link to={`/books/${h.bookId}`} style={{ flex: 1, fontWeight: 600, color: 'var(--ink)' }}>{h.title}</Link>
                  {h.status === 'READY' ? <Status s="READY">Ready</Status> : <span className="pill navy">#{h.position} of {h.queueLength}</span>}
                </div>
              ))}
          </div>
          <div className="card">
            <div className="card-head"><h3>{role === 'STUDENT' ? 'Course & reading lists' : 'My reading lists'}</h3><Link to="/lists">All →</Link></div>
            {lists.isLoading ? <Skeleton n={3} /> : lists.data!.length === 0 ? <p className="muted">No lists yet. <Link to="/lists">Create one</Link>.</p> :
              lists.data!.slice(0, 5).map(l => (
                <Link key={l.id} to={`/lists/${l.id}`} className="row" style={{ padding: '8px 0', borderBottom: '1px solid var(--line)', color: 'var(--ink)' }}>
                  <span style={{ flex: 1, fontWeight: 600 }}>{l.title}</span>{l.courseCode && <span className="pill navy">{l.courseCode}</span>}<span className="faint">{l.bookCount}</span>
                </Link>
              ))}
          </div>
          {role === 'STUDENT' && courses.data && courses.data.length > 0 && (
            <div className="card"><h3 style={{ marginBottom: 10 }}>Enrolled courses</h3>{courses.data.map(c => <div key={c.id} className="row" style={{ padding: '6px 0' }}><span className="pill navy">{c.code}</span><span style={{ flex: 1 }}>{c.name}</span><span className="faint">{c.lists} list{c.lists === 1 ? '' : 's'}</span></div>)}</div>
          )}
        </div>
      </div>
    </div>
  );
}

function CoursesCard({ courses }: { courses?: any[] }) {
  return (
    <div className="card">
      <div className="card-head"><div><h2>My courses</h2><p className="faint">Attach reading lists to a course; enrolled students see them automatically.</p></div><Link to="/lists?new=course" className="btn sm">+ Course reading list</Link></div>
      {!courses ? <Skeleton n={2} /> : courses.filter(c => c.teaching).length === 0 ? <p className="muted">You are not teaching any courses this term.</p> :
        <div className="table-wrap"><table className="table"><thead><tr><th>Course</th><th>Students</th><th>Reading lists</th></tr></thead><tbody>
          {courses.filter(c => c.teaching).map(c => <tr key={c.id}><td><span className="pill navy">{c.code}</span> {c.name}</td><td>{c.enrolled}</td><td>{c.lists}</td></tr>)}
        </tbody></table></div>}
    </div>
  );
}
