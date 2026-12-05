
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ArrowUpRight,
  ArrowDownLeft,
  Check,
  Hourglass,
  Bookmark,
  Clock,
  AlertTriangle,
  List,
  Flame,
  Info,
  Bell
} from 'lucide-react';

import { api } from '../api/client';
import type { Notification } from '../api/types';
import { Empty, ErrorBanner, Skeleton, fmtDateTime } from '../components/ui';

const ICON: Record<string, React.ReactNode> = {
  BORROWED: <ArrowUpRight />,
  RETURNED: <ArrowDownLeft />,
  HOLD_READY: <Check />,
  HOLD_EXPIRED: <Hourglass />,
  HOLD_PLACED: <Bookmark />,
  DUE_SOON: <Clock />,
  OVERDUE: <AlertTriangle />,
  LIST_INVITE: <List />,
  GOAL: <Flame />,
  SYSTEM: <Info />
};

export default function Notifications() {
  const qc = useQueryClient();
  const nav = useNavigate();
  const [unreadOnly, setUnreadOnly] = useState(false);

  const n = useQuery({
    queryKey: ['notifications-page', unreadOnly],
    queryFn: () =>
      api<{ items: Notification[]; unread: number }>(
        `/users/me/notifications?limit=200&unreadOnly=${unreadOnly}`
      ),
    refetchInterval: 60_000
  });

  const inv = () => {
    qc.invalidateQueries({ queryKey: ['notifications'] });
    qc.invalidateQueries({ queryKey: ['notifications-page'] });
  };

  const read = useMutation({
    mutationFn: (id: number) =>
      api(`/notifications/${id}/read`, { method: 'POST' }),
    onSuccess: inv
  });

  const all = useMutation({
    mutationFn: () =>
      api('/notifications/read-all', { method: 'POST' }),
    onSuccess: inv
  });

  return (
    <div>
      <div className="page-head">
        <div>
          <div className="eyebrow">Inbox</div>
          <h1>Notifications</h1>
          <p className="muted">
            Borrowing, returns, holds, due dates and list invitations.
            Checked every 60 seconds.
          </p>
        </div>

        <div className="row">
          <label className="check">
            <input
              type="checkbox"
              checked={unreadOnly}
              onChange={e => setUnreadOnly(e.target.checked)}
            />
            Unread only
          </label>

          <button
            className="btn ghost"
            disabled={!n.data?.unread}
            onClick={() => all.mutate()}
          >
            Mark all as read
          </button>
        </div>
      </div>

      <div className="card" style={{ padding: 0, overflow: 'hidden' }}>
        {n.isLoading ? (
          <div style={{ padding: 20 }}>
            <Skeleton n={6} h={44} />
          </div>
        ) : n.error ? (
          <div style={{ padding: 20 }}>
            <ErrorBanner error={n.error} retry={n.refetch} />
          </div>
        ) : n.data!.items.length === 0 ? (
          <div style={{ padding: 20, textAlign: 'center' }}>
            <Bell
              size={32}
              strokeWidth={1.5}
              color="#8B1A1A"
              style={{ margin: '0 auto 10px' }}
            />
            <Empty
              glyph=""
              title={
                unreadOnly
                  ? 'No unread notifications'
                  : 'No notifications yet'
              }
            />
          </div>
        ) : (
          n.data!.items.map(x => (
            <div
              key={x.id}
              className={`notif ${!x.isRead ? 'unread' : ''}`}
              style={{ padding: '16px 22px' }}
              onClick={() => {
                if (!x.isRead) read.mutate(x.id);
                if (x.link) nav(x.link);
              }}
            >
              <span
                style={{
                  width: 26,
                  height: 26,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  color: '#8B1A1A',
                  flexShrink: 0
                }}
                aria-hidden="true"
              >
                {(() => {
                  const Icon = ICON[x.type] ?? <Info />;
                  return Icon;
                })()}
              </span>

              <div style={{ flex: 1 }}>
                <div style={{ fontWeight: 700 }}>
                  {x.title}
                </div>

                <div className="muted">
                  {x.message}
                </div>

                <div className="faint">
                  {fmtDateTime(x.createdAt)}
                </div>
              </div>

              {!x.isRead && (
                <button
                  className="btn sm ghost"
                  onClick={e => {
                    e.stopPropagation();
                    read.mutate(x.id);
                  }}
                >
                  Mark read
                </button>
              )}
            </div>
          ))
        )}
      </div>
    </div>
  );
}
