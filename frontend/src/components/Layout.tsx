
import { FormEvent, ReactNode, useEffect, useRef, useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Bell as BellIcon } from 'lucide-react';
import { BookOpen } from 'lucide-react';
import { Target } from 'lucide-react';

import { api } from '../api/client';
import type { Goal, Notification } from '../api/types';
import { roleLabel, useAuth } from '../auth/AuthContext';
import { timeAgo } from './ui';

type Item = {
  to: string;
  label: string;
  ico: ReactNode;
  count?: number;
};

function useNotifications() {
  // Poll every 60 seconds
  return useQuery({
    queryKey: ['notifications'],
    queryFn: () =>
      api<{ items: Notification[]; unread: number }>(
        '/users/me/notifications?limit=20'
      ),
    refetchInterval: 60_000
  });
}

export function Layout() {
  const { user, logout } = useAuth();
  const nav = useNavigate();
  const loc = useLocation();

  const [collapsed, setCollapsed] = useState(false);
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState('');

  const notif = useNotifications();
  const isLib = user?.role === 'LIBRARIAN';

  const goal = useQuery({
    queryKey: ['goal'],
    queryFn: () => api<Goal>('/users/me/reading-goal'),
    enabled: !isLib
  });

  const stats = useQuery({
    queryKey: ['stats'],
    queryFn: () => api<any>('/users/me/stats'),
    enabled: !isLib,
    refetchInterval: 60_000
  });

  useEffect(() => setOpen(false), [loc.pathname]);

  const member: Item[] = [
    { to: '/', label: 'Dashboard', ico: '◐' },
    { to: '/catalogue', label: 'Catalogue', ico: '⌕' },
    { to: '/recommendations', label: 'For you', ico: '✦' },
    { to: '/goals', label: 'Reading goal', ico: '◎' }
  ];

  const mine: Item[] = [
    { to: '/my-library', label: 'My Library', ico: '▤' },
    { to: '/loans', label: 'My Loans', ico: '↗', count: stats.data?.overdueLoans || undefined },
    { to: '/holds', label: 'My Holds', ico: '◆', count: stats.data?.readyHolds || undefined },
    { to: '/wishlist', label: 'Wishlist', ico: '♡' },
    { to: '/lists', label: 'Reading Lists', ico: '☰' },
    { to: '/lists/discover', label: 'Discover Lists', ico: '◎' }
  ];

  const lib: Item[] = [
    { to: '/', label: 'Dashboard', ico: '◐' },
    { to: '/circulation', label: 'Circulation Desk', ico: '⇄' },
    { to: '/manage', label: 'Catalogue Mgmt', ico: '✎' },
    { to: '/members', label: 'Members & Policy', ico: '👥' },
    { to: '/analytics', label: 'Analytics', ico: '▥' }
  ];

  const libBrowse: Item[] = [
    { to: '/catalogue', label: 'Catalogue', ico: '⌕' },
    { to: '/lists/discover', label: 'Discover Lists', ico: '◎' }
  ];

  const account: Item[] = [
    {
      to: '/notifications',
      label: 'Notifications',
      ico: <BellIcon size={15} strokeWidth={1.8} color="white" />,
      count: notif.data?.unread || undefined
    },
    { to: '/profile', label: 'Profile', ico: '◯' }
  ];

  const link = (i: Item) => (
    <NavLink
      key={i.to}
      to={i.to}
      end={i.to === '/' || i.to === '/lists'}
      className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
    >
      <span className="ico" aria-hidden="true">
        {i.ico}
      </span>
      {i.label}
      {i.count ? <span className="count">{i.count}</span> : null}
    </NavLink>
  );

  const search = (e: FormEvent) => {
    e.preventDefault();
    nav(`/catalogue?q=${encodeURIComponent(q)}`);
  };

  const showNag =
    !isLib &&
    goal.data &&
    !goal.data.completedToday &&
    loc.pathname !== '/goals';

  return (
    <div className={`shell ${collapsed ? 'sidebar-collapsed' : ''}`}>
      <aside
        className={`sidebar ${open ? 'open' : ''}`}
        aria-label="Main navigation"
      >
        <Link to="/" className="brand" style={{ textDecoration: 'none' }}>
          <div className="brand-mark">A</div>
          <div>
            <strong>Ashoka Library</strong>
            <span>Discovery &amp; Circulation</span>
          </div>
        </Link>

        {isLib ? (
          <>
            {lib.map(link)}
            <div className="nav-section">Browse</div>
            {libBrowse.map(link)}
          </>
        ) : (
          <>
            {member.map(link)}
            <div className="nav-section">My library</div>
            {mine.map(link)}
          </>
        )}

        <div className="nav-section">Account</div>
        {account.map(link)}

        <div className="sidebar-foot">
          <div style={{ fontWeight: 700, color: '#fff' }}>
            {user?.fullName}
          </div>

          <div style={{ opacity: .7 }}>
            {roleLabel[user!.role]} · {user?.memberCode}
          </div>

          <button
            className="btn sm ghost"
            style={{
              marginTop: 10,
              color: '#fff',
              borderColor: 'rgba(255,255,255,.3)'
            }}
            onClick={async () => {
              await logout();
              nav('/login');
            }}
          >
            Sign out
          </button>
        </div>
      </aside>

      <div className="main">
        <header className="topbar">
          <button
            className="icon-btn menu-btn"
            onClick={() => {
              if (window.innerWidth <= 860) {
                setOpen(o => !o);
              } else {
                setCollapsed(c => !c);
              }
            }}
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            aria-expanded={window.innerWidth <= 860 ? open : !collapsed}
          >
            ☰
          </button>

          <form onSubmit={search} role="search">
            <div className="search-input">
              <input
                className="input"
                value={q}
                onChange={e => setQ(e.target.value)}
                placeholder="Search by title, author, subject or ISBN…"
                aria-label="Search the catalogue"
              />
            </div>
          </form>

          <div className="spacer" />

          {!isLib && goal.data && (
            <Link
              to="/goals"
              className="pill gold"
              title="Reading streak"
              style={{ fontSize: '.85rem', padding: '5px 12px' }}
            >
              <BookOpen size={17} strokeWidth={1.8} color="#8B1A1A" />
            {goal.data.streak}
              {goal.data.streak}
            </Link>
          )}

          <Bell
            items={notif.data?.items ?? []}
            unread={notif.data?.unread ?? 0}
          />
        </header>

        {showNag && (
          <div className="nag" role="status">
            <span className="flame"><Target size={20} strokeWidth={1.8} color="#8B1A1A" /></span>

            <span style={{ flex: 1 }}>
              <b>{goal.data!.remaining} pages to go today.</b>{' '}
              {goal.data!.streak > 0
                ? `Don't break your ${goal.data!.streak}-day streak!`
                : 'Start a streak today.'}
            </span>

            <Link to="/goals" className="btn sm navy">
              Log reading
            </Link>
          </div>
        )}

        <main className="content" id="main">
          <Outlet />
        </main>
      </div>
    </div>
  );
}

function Bell({
  items,
  unread
}: {
  items: Notification[];
  unread: number;
}) {
  const [open, setOpen] = useState(false);

  const ref = useRef<HTMLDivElement>(null);
  const qc = useQueryClient();
  const nav = useNavigate();

  const read = useMutation({
    mutationFn: (id: number) =>
      api(`/notifications/${id}/read`, { method: 'POST' }),
    onSuccess: () =>
      qc.invalidateQueries({ queryKey: ['notifications'] })
  });

  const readAll = useMutation({
    mutationFn: () =>
      api('/notifications/read-all', { method: 'POST' }),
    onSuccess: () =>
      qc.invalidateQueries({ queryKey: ['notifications'] })
  });

  useEffect(() => {
    const h = (e: MouseEvent) => {
      if (
        ref.current &&
        !ref.current.contains(e.target as Node)
      ) {
        setOpen(false);
      }
    };

    document.addEventListener('mousedown', h);

    return () =>
      document.removeEventListener('mousedown', h);
  }, []);

  return (
    <div style={{ position: 'relative' }} ref={ref}>
      <button
        className="icon-btn"
        onClick={() => setOpen(o => !o)}
        aria-label={`Notifications, ${unread} unread`}
        aria-expanded={open}
      >
        <BellIcon
          size={21}
          strokeWidth={1.7}
          color="#8B1A1A"
        />

        {unread > 0 && (
          <span className="dot">
            {unread > 9 ? '9+' : unread}
          </span>
        )}
      </button>

      {open && (
        <div className="dropdown">
          <div
            className="card-head"
            style={{ padding: '14px 16px 0' }}
          >
            <h3>Notifications</h3>

            {unread > 0 && (
              <button
                className="btn link sm"
                onClick={() => readAll.mutate()}
              >
                Mark all read
              </button>
            )}
          </div>

          <div
            style={{
              maxHeight: 400,
              overflowY: 'auto',
              marginTop: 8
            }}
          >
            {items.length === 0 && (
              <div className="empty" style={{ padding: 24 }}>
                You're all caught up.
              </div>
            )}

            {items.slice(0, 8).map(n => (
              <div
                key={n.id}
                className={`notif ${!n.isRead ? 'unread' : ''}`}
                onClick={() => {
                  if (!n.isRead) read.mutate(n.id);

                  setOpen(false);

                  if (n.link) nav(n.link);
                }}
              >
                <span className="nd" />

                <div>
                  <div style={{ fontWeight: 600, fontSize: '.9rem' }}>
                    {n.title}
                  </div>

                  <div className="muted" style={{ fontSize: '.84rem' }}>
                    {n.message}
                  </div>

                  <div className="faint">
                    {timeAgo(n.createdAt)}
                  </div>
                </div>
              </div>
            ))}
          </div>

          <Link
            to="/notifications"
            onClick={() => setOpen(false)}
            style={{
              display: 'block',
              padding: 12,
              textAlign: 'center',
              borderTop: '1px solid var(--line)',
              fontWeight: 600
            }}
          >
            View all notifications
          </Link>
        </div>
      )}
    </div>
  );
}
