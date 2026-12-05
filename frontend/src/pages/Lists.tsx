import { FormEvent, useEffect, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, api, qs } from '../api/client';
import type { BookCard, ListSummary } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { Cover, Empty, ErrorBanner, Field, Modal, Skeleton, Status, errMsg, fmtDate, useToast } from '../components/ui';

function ListCard({ l }: { l: ListSummary }) {
  return (
    <Link to={`/lists/${l.id}`} className="card list-card">
      <div className="list-covers">{l.previewCovers.length ? l.previewCovers.map(c => <Cover key={c.id} title={c.title} url={c.coverUrl} />) : <div className="faint" style={{ alignSelf: 'center' }}>No books yet</div>}</div>
      <div><h3>{l.title}</h3>{l.description && <p className="muted" style={{ fontSize: '.88rem', marginTop: 4, display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}>{l.description}</p>}</div>
      <div className="row" style={{ gap: 6 }}>
        <Status s={l.visibility} />{l.courseCode && <span className="pill navy">{l.courseCode}</span>}{l.myRole && <Status s={l.myRole} />}
        <span className="spacer" /><span className="faint">{l.bookCount} books · {l.ownerName}</span>
      </div>
    </Link>
  );
}

export function ListsPage() {
  const lists = useQuery({ queryKey: ['lists'], queryFn: () => api<ListSummary[]>('/lists') });
  const [params, setParams] = useSearchParams();
  const [open, setOpen] = useState(params.get('new') !== null);
  const [filter, setFilter] = useState<'all' | 'owned' | 'shared' | 'course'>('all');
  const { user } = useAuth();
  const shown = (lists.data ?? []).filter(l => filter === 'all' || (filter === 'owned' ? l.myRole === 'OWNER' : filter === 'course' ? !!l.courseCode : l.myRole !== 'OWNER'));
  return (
    <div>
      <div className="page-head">
        <div><div className="eyebrow">Reading lists</div><h1>My reading lists</h1><p className="muted">Lists you own, collaborate on, or can see through your courses.</p></div>
        <div className="row"><Link to="/lists/discover" className="btn ghost">◎ Discover public lists</Link><button className="btn" onClick={() => setOpen(true)}>+ New list</button></div>
      </div>
      <div className="tabs">{(['all', 'owned', 'shared', 'course'] as const).map(f => <button key={f} className={`tab ${filter === f ? 'active' : ''}`} onClick={() => setFilter(f)}>{{ all: 'All', owned: 'Owned by me', shared: 'Shared with me', course: 'Course lists' }[f]}</button>)}</div>
      {lists.isLoading ? <div className="grid g3">{[1, 2, 3].map(i => <div key={i} className="card"><Skeleton h={96} /><Skeleton n={2} /></div>)}</div> :
        lists.error ? <ErrorBanner error={lists.error} retry={lists.refetch} /> :
          shown.length === 0 ? <div className="card"><Empty glyph="☰" title="No lists here yet" action={<button className="btn sm" onClick={() => setOpen(true)}>Create a list</button>}>Collect books for a course, a project or just for fun.</Empty></div> :
            <div className="grid g3">{shown.map(l => <ListCard key={l.id} l={l} />)}</div>}
      <ListForm open={open} onClose={() => { setOpen(false); if (params.get('new') !== null) setParams({}); }} courseMode={params.get('new') === 'course' && user?.role === 'PROFESSOR'} />
    </div>
  );
}

function ListForm({ open, onClose, existing, courseMode }: { open: boolean; onClose(): void; existing?: any; courseMode?: boolean }) {
  const { user } = useAuth();
  const nav = useNavigate();
  const qc = useQueryClient();
  const toast = useToast();
  const courses = useQuery({ queryKey: ['courses'], queryFn: () => api<any[]>('/courses/mine'), enabled: open && user?.role === 'PROFESSOR' });
  const [f, setF] = useState({ title: '', description: '', visibility: 'PRIVATE', courseId: '' });
  const [err, setErr] = useState<ApiError | null>(null);
  useEffect(() => {
    if (open) setF(existing ? { title: existing.title, description: existing.description ?? '', visibility: existing.visibility, courseId: existing.courseId ? String(existing.courseId) : '' }
      : { title: '', description: '', visibility: courseMode ? 'SHARED' : 'PRIVATE', courseId: '' });
    setErr(null);
  }, [open]); // eslint-disable-line
  const save = useMutation({
    mutationFn: () => {
      const body = { ...f, courseId: f.courseId ? Number(f.courseId) : null };
      return existing ? api(`/lists/${existing.id}`, { method: 'PUT', body }) : api<{ id: number }>('/lists', { method: 'POST', body });
    },
    onSuccess: (r: any) => { toast(existing ? 'List updated' : 'List created'); qc.invalidateQueries({ queryKey: ['lists'] }); qc.invalidateQueries({ queryKey: ['list'] }); onClose(); if (!existing) nav(`/lists/${r.id}`); },
    onError: e => setErr(e as ApiError),
  });
  const teaching = courses.data?.filter(c => c.teaching) ?? [];
  const canVis = !existing || existing.can?.CHANGE_VISIBILITY;
  return (
    <Modal open={open} onClose={onClose} title={existing ? 'Edit list details' : 'New reading list'}>
      <form className="stack" onSubmit={(e: FormEvent) => { e.preventDefault(); save.mutate(); }}>
        {err && !err.field && <div className="banner error">⚠ {err.message}</div>}
        <Field label="Title" error={err?.field === 'title' ? err.message : null}><input className="input" value={f.title} onChange={e => setF({ ...f, title: e.target.value })} autoFocus /></Field>
        <Field label="Description"><textarea className="input" rows={3} value={f.description} onChange={e => setF({ ...f, description: e.target.value })} /></Field>
        <Field label="Visibility" hint={canVis ? undefined : 'Only the owner can change visibility.'}>
          <div className="grid g3" style={{ gap: 8 }}>
            {[['PRIVATE', '🔒 Private', 'Only you'], ['SHARED', '👥 Shared', 'People you invite (and enrolled students for course lists)'], ['PUBLIC', '🌐 Public', 'Anyone at Ashoka; appears in Discover']].map(([v, l, d]) =>
              <label key={v} className="card flat" style={{ padding: 12, cursor: canVis ? 'pointer' : 'not-allowed', borderColor: f.visibility === v ? 'var(--green)' : undefined, background: f.visibility === v ? 'var(--green-soft)' : undefined, opacity: canVis ? 1 : .6 }}>
                <input type="radio" name="vis" value={v} checked={f.visibility === v} disabled={!canVis} onChange={() => setF({ ...f, visibility: v })} style={{ display: 'none' }} />
                <b style={{ fontSize: '.9rem' }}>{l}</b><div className="faint" style={{ fontSize: '.76rem' }}>{d}</div>
              </label>)}
          </div>
        </Field>
        {user?.role === 'PROFESSOR' && canVis && (
          <Field label="Course (optional)" hint="Enrolled students can view course lists unless the list is private." error={err?.field === 'courseId' ? err.message : null}>
            <select className="input" value={f.courseId} onChange={e => setF({ ...f, courseId: e.target.value, visibility: e.target.value && f.visibility === 'PRIVATE' ? 'SHARED' : f.visibility })}>
              <option value="">Not linked to a course</option>
              {teaching.map(c => <option key={c.id} value={c.id}>{c.code} · {c.name} ({c.enrolled} students)</option>)}
            </select>
          </Field>
        )}
        <div className="row" style={{ justifyContent: 'flex-end' }}><button type="button" className="btn ghost" onClick={onClose}>Cancel</button><button className="btn" disabled={!f.title.trim() || save.isPending}>{save.isPending ? 'Saving…' : existing ? 'Save changes' : 'Create list'}</button></div>
      </form>
    </Modal>
  );
}

export function ListDetail() {
  const { id } = useParams();
  const { user } = useAuth();
  const nav = useNavigate();
  const qc = useQueryClient();
  const toast = useToast();
  const list = useQuery({ queryKey: ['list', id], queryFn: () => api<any>(`/lists/${id}`), retry: false });
  const [edit, setEdit] = useState(false);
  const [invite, setInvite] = useState(false);
  const [adding, setAdding] = useState(false);
  const inv = () => { qc.invalidateQueries({ queryKey: ['list', id] }); qc.invalidateQueries({ queryKey: ['lists'] }); };
  const remove = useMutation({ mutationFn: (bookId: number) => api(`/lists/${id}/entries/${bookId}`, { method: 'DELETE' }), onSuccess: () => { toast('Removed from list'); inv(); }, onError: e => toast(errMsg(e), 'error') });
  const del = useMutation({ mutationFn: () => api(`/lists/${id}`, { method: 'DELETE' }), onSuccess: () => { toast('List deleted'); qc.invalidateQueries({ queryKey: ['lists'] }); nav('/lists'); }, onError: e => toast(errMsg(e), 'error') });
  const role = useMutation({ mutationFn: ({ uid, r }: { uid: number; r: string }) => api(`/lists/${id}/members/${uid}`, { method: 'PUT', body: { role: r } }), onSuccess: () => { toast('Role updated'); inv(); }, onError: e => toast(errMsg(e), 'error') });
  const kick = useMutation({ mutationFn: (uid: number) => api(`/lists/${id}/members/${uid}`, { method: 'DELETE' }), onSuccess: (_, uid) => { if (uid === user!.id) { toast('You left the list'); nav('/lists'); } else { toast('Member removed'); inv(); } }, onError: e => toast(errMsg(e), 'error') });
  const copyLink = () => { navigator.clipboard?.writeText(window.location.href); toast('Link copied. Only people allowed by the list visibility can open it.', 'info'); };

  if (list.isLoading) return <Skeleton h={40} n={4} />;
  if (list.error) {
    const st = (list.error as ApiError).status;
    return <Empty glyph={st === 404 ? '🔒' : '⚠'} title={st === 404 ? 'List not found' : 'Could not load the list'} action={<Link to="/lists" className="btn sm">Back to my lists</Link>}>{st === 404 ? 'It may be private, or it no longer exists.' : errMsg(list.error)}</Empty>;
  }
  const l = list.data;
  const can = l.can as Record<string, boolean>;
  return (
    <div className="stack" style={{ gap: 22 }}>
      <nav className="faint"><Link to="/lists">Reading lists</Link> / {l.title}</nav>
      <div className="card" style={{ padding: 28 }}>
        <div className="row" style={{ alignItems: 'flex-start' }}>
          <div style={{ flex: 1, minWidth: 280 }}>
            <div className="row" style={{ gap: 6, marginBottom: 10 }}><Status s={l.visibility} />{l.courseCode && <span className="pill navy">{l.courseCode} · {l.courseName}</span>}{l.myRole ? <Status s={l.myRole}>You: {l.myRole.toLowerCase()}</Status> : <span className="pill grey">Public reader</span>}</div>
            <h1>{l.title}</h1>
            {l.description && <p className="muted" style={{ marginTop: 8, maxWidth: 700 }}>{l.description}</p>}
            <p className="faint" style={{ marginTop: 10 }}>By {l.ownerName} · {l.bookCount} books · updated {fmtDate(l.updatedAt)}{l.enrolledCount ? ` · visible to ${l.enrolledCount} enrolled students` : ''}</p>
          </div>
          <div className="row">
            {can.EDIT_ENTRIES && <button className="btn" onClick={() => setAdding(true)}>+ Add books</button>}
            {can.EDIT_ENTRIES && <button className="btn ghost" onClick={() => setEdit(true)}>Edit details</button>}
            {can.MANAGE_MEMBERS && <button className="btn ghost" onClick={() => setInvite(true)}>Invite</button>}
            {l.visibility !== 'PRIVATE' && <button className="btn ghost" onClick={copyLink}>Share link</button>}
            {can.DELETE && <button className="btn danger" onClick={() => { if (confirm('Delete this list for everyone?')) del.mutate(); }}>Delete</button>}
          </div>
        </div>
      </div>
      <div className="split">
        <div className="card" style={{ padding: '6px 20px' }}>
          {l.entries.length === 0 ? <Empty glyph="☰" title="This list is empty" action={can.EDIT_ENTRIES ? <button className="btn sm" onClick={() => setAdding(true)}>Add the first book</button> : undefined} /> :
            l.entries.map((e: any, i: number) => e.book && (
              <div key={e.bookId} className="book-row">
                <span className="faint" style={{ width: 22, paddingTop: 4 }}>{i + 1}</span>
                <Link to={`/books/${e.bookId}`}><Cover title={e.book.title} author={e.book.authors[0]} url={e.book.coverUrl} /></Link>
                <div style={{ flex: 1 }}>
                  <Link to={`/books/${e.bookId}`} style={{ fontWeight: 700, color: 'var(--ink)' }}>{e.book.title}</Link>
                  <div className="faint">{e.book.authors.join('; ') || 'Author not recorded'}</div>
                  {e.note && <div style={{ marginTop: 4, fontSize: '.88rem' }}>“{e.note}”</div>}
                  <div className="faint">Added by {e.addedBy} · {fmtDate(e.addedAt)}</div>
                </div>
                <div className="stack" style={{ alignItems: 'flex-end' }}>
                  <span className={`avail ${e.book.availableCopies ? 'yes' : 'no'}`}>{e.book.availableCopies ? `${e.book.availableCopies} available` : 'All out'}</span>
                  {can.EDIT_ENTRIES && <button className="btn sm danger" onClick={() => remove.mutate(e.bookId)}>Remove</button>}
                </div>
              </div>
            ))}
        </div>
        <div className="card">
          <div className="card-head"><h3>Members</h3>{can.MANAGE_MEMBERS && <button className="btn sm" onClick={() => setInvite(true)}>+ Invite</button>}</div>
          {l.members.length === 0 ? <p className="muted">Collaborators are only visible to list members.</p> : l.members.map((m: any) => (
            <div key={m.userId} className="row" style={{ padding: '8px 0', borderBottom: '1px solid var(--line)' }}>
              <div style={{ flex: 1 }}><div style={{ fontWeight: 600 }}>{m.fullName}{m.userId === user!.id && ' (you)'}</div><div className="faint">{m.email}</div></div>
              {can.MANAGE_MEMBERS && m.role !== 'OWNER' ? (
                <>
                  <select className="input" style={{ width: 'auto', padding: '4px 8px' }} value={m.role} onChange={e => role.mutate({ uid: m.userId, r: e.target.value })} aria-label={`Role for ${m.fullName}`}><option value="EDITOR">Editor</option><option value="VIEWER">Viewer</option></select>
                  <button className="icon-btn" style={{ width: 30, height: 30 }} onClick={() => kick.mutate(m.userId)} aria-label={`Remove ${m.fullName}`}>✕</button>
                </>
              ) : <Status s={m.role} />}
              {!can.MANAGE_MEMBERS && m.userId === user!.id && m.role !== 'OWNER' && <button className="btn link sm" onClick={() => kick.mutate(m.userId)}>Leave</button>}
            </div>
          ))}
          <div className="divider" />
          <div className="faint"><b>Owner</b> manages members, visibility and deletion. <b>Editors</b> add and remove books. <b>Viewers</b> can read the list.</div>
        </div>
      </div>
      <ListForm open={edit} onClose={() => setEdit(false)} existing={l} />
      <InviteModal open={invite} onClose={() => setInvite(false)} listId={l.id} onDone={inv} />
      <AddBooksModal open={adding} onClose={() => setAdding(false)} listId={l.id} existing={new Set(l.entries.map((e: any) => e.bookId))} onDone={inv} />
    </div>
  );
}

function InviteModal({ open, onClose, listId, onDone }: { open: boolean; onClose(): void; listId: number; onDone(): void }) {
  const toast = useToast();
  const [who, setWho] = useState('');
  const [r, setR] = useState('VIEWER');
  const [err, setErr] = useState<string | null>(null);
  const people = useQuery({ queryKey: ['people', who], queryFn: () => api<any[]>('/people' + qs({ q: who })), enabled: open && who.length >= 2 && !who.includes('@') });
  const add = useMutation({
    mutationFn: () => api<any>(`/lists/${listId}/members`, { method: 'POST', body: { who, role: r } }),
    onSuccess: res => { toast(res.madeShared ? 'Invited. The list is now Shared with selected people.' : 'Member invited'); setWho(''); onDone(); onClose(); },
    onError: e => setErr(errMsg(e)),
  });
  return (
    <Modal open={open} onClose={onClose} title="Invite a collaborator">
      <form className="stack" onSubmit={e => { e.preventDefault(); setErr(null); add.mutate(); }}>
        <Field label="Ashoka email or member ID" error={err}><input className="input" value={who} onChange={e => setWho(e.target.value)} placeholder="name@ashoka.edu.in" autoFocus /></Field>
        {people.data && people.data.length > 0 && <div className="card flat" style={{ padding: 6 }}>{people.data.map(p => <button type="button" key={p.id} className="demo-btn" style={{ width: '100%', marginBottom: 4 }} onClick={() => setWho(p.email)}><strong>{p.fullName}</strong>{p.email}</button>)}</div>}
        <Field label="Permission"><select className="input" value={r} onChange={e => setR(e.target.value)}><option value="VIEWER">Viewer — can read the list</option><option value="EDITOR">Editor — can add and remove books</option></select></Field>
        <div className="row" style={{ justifyContent: 'flex-end' }}><button type="button" className="btn ghost" onClick={onClose}>Cancel</button><button className="btn" disabled={!who.trim() || add.isPending}>Send invite</button></div>
      </form>
    </Modal>
  );
}

function AddBooksModal({ open, onClose, listId, existing, onDone }: { open: boolean; onClose(): void; listId: number; existing: Set<number>; onDone(): void }) {
  const toast = useToast();
  const [q, setQ] = useState('');
  const [deb, setDeb] = useState('');
  useEffect(() => { const t = setTimeout(() => setDeb(q), 300); return () => clearTimeout(t); }, [q]);
  const res = useQuery({ queryKey: ['books-pick', deb], queryFn: () => api<{ items: BookCard[] }>('/books' + qs({ q: deb, sort: 'relevance' })), enabled: open && deb.length > 1 });
  const add = useMutation({ mutationFn: (bookId: number) => api(`/lists/${listId}/entries/${bookId}`, { method: 'PUT', body: {} }), onSuccess: () => { toast('Added'); onDone(); }, onError: e => toast(errMsg(e), 'error') });
  return (
    <Modal open={open} onClose={onClose} title="Add books to this list" wide>
      <div className="search-input" style={{ marginBottom: 14 }}><input className="input" autoFocus value={q} onChange={e => setQ(e.target.value)} placeholder="Search the catalogue…" /></div>
      {res.isFetching && <Skeleton n={3} h={40} />}
      {res.data?.items.length === 0 && <p className="muted">No match.</p>}
      {res.data?.items.map(b => (
        <div key={b.id} className="book-row" style={{ padding: '8px 0' }}>
          <Cover title={b.title} url={b.coverUrl} author={b.authors[0]} />
          <div style={{ flex: 1 }}><b>{b.title}</b><div className="faint">{b.authors.join('; ')}</div></div>
          {existing.has(b.id) ? <span className="pill green">✓ On list</span> : <button className="btn sm" onClick={() => add.mutate(b.id)}>Add</button>}
        </div>
      ))}
    </Modal>
  );
}

export function DiscoverLists() {
  const [q, setQ] = useState('');
  const [deb, setDeb] = useState('');
  const [sort, setSort] = useState('recent');
  useEffect(() => { const t = setTimeout(() => setDeb(q), 300); return () => clearTimeout(t); }, [q]);
  const lists = useQuery({ queryKey: ['discover', deb, sort], queryFn: () => api<ListSummary[]>('/lists/discover' + qs({ q: deb, sort })) });
  return (
    <div>
      <div className="page-head">
        <div><div className="eyebrow">Community</div><h1>Discover reading lists</h1><p className="muted">Public lists curated by professors, researchers and students across Ashoka.</p></div>
        <div className="row"><div className="search-input"><input className="input" value={q} onChange={e => setQ(e.target.value)} placeholder="Search lists, curators, courses…" aria-label="Search lists" /></div>
          <select className="input" style={{ width: 'auto' }} value={sort} onChange={e => setSort(e.target.value)} aria-label="Sort lists"><option value="recent">Recently updated</option><option value="popular">Most books</option></select></div>
      </div>
      {lists.isLoading ? <div className="grid g3">{[1, 2, 3].map(i => <div key={i} className="card"><Skeleton h={96} /><Skeleton n={2} /></div>)}</div> :
        lists.error ? <ErrorBanner error={lists.error} retry={lists.refetch} /> :
          lists.data!.length === 0 ? <div className="card"><Empty glyph="◎" title="No public lists found" action={<Link to="/lists?new" className="btn sm">Create a public list</Link>} /></div> :
            <div className="grid g3">{lists.data!.map(l => <ListCard key={l.id} l={l} />)}</div>}
    </div>
  );
}
