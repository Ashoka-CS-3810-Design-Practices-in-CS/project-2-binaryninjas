
import { FormEvent, useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { api } from '../api/client';
import type { Goal } from '../api/types';
import {
  ErrorBanner,
  Modal,
  Skeleton,
  errMsg,
  fmtDate,
  useToast
} from '../components/ui';
import { Star } from 'lucide-react';

const STAR_COLOR = '#8B1A1A';

export function GoalWidget({ g, compact }: { g: Goal; compact?: boolean }) {
  const pct = Math.min(100, Math.round((g.todayPages / g.goal) * 100));

  return (
    <div className="card goal-card">
      <div className="row" style={{ gap: 18, flexWrap: 'nowrap' }}>
        <div className="goal-ring" style={{ ['--p' as any]: pct }}>
          <div>
            <div>
              <strong>{g.todayPages}</strong>
              <span style={{ fontSize: '.72rem', opacity: .8 }}>
                of {g.goal} pages
              </span>
            </div>
          </div>
        </div>

        <div style={{ flex: 1 }}>
          <div className="eyebrow" style={{ color: "black" }}>
            Daily reading goal
          </div>

          <h3 style={{ fontSize: '1.3rem', margin: '4px 0' }}>
            {g.completedToday
              ? 'Goal complete!'
              : `${g.remaining} pages to go`}
          </h3>

          <div
            style={{
              fontSize: '.88rem',
              opacity: .85,
              display: 'flex',
              alignItems: 'center',
              gap: 5
            }}
          >
            <Star
              size={16}
              strokeWidth={1.8}
              color={STAR_COLOR}
            />
            <span>
              <b>{g.streak}</b>-day streak · best {g.bestStreak} · level {g.level}
            </span>
          </div>

          {compact && (
            <Link
              to="/goals"
              className="btn sm"
              style={{
                marginTop: 10,
                background: '#8B1A1A',
                color: 'white'
              }}
            >
              {g.completedToday ? 'View progress' : 'Log pages'}
            </Link>
          )}
        </div>
      </div>

      <div className="week" style={{ marginTop: 16 }}>
        {g.week.map(d => (
          <div
            key={d.date}
            className={`d ${d.met ? 'met' : ''}`}
            title={`${d.pages} pages`}
          >
            <i>{d.met ? '✓' : d.pages || ''}</i>
            {d.day.slice(0, 2)}
          </div>
        ))}
      </div>
    </div>
  );
}

export default function Goals() {
  const qc = useQueryClient();
  const toast = useToast();

  const g = useQuery({
    queryKey: ['goal'],
    queryFn: () => api<Goal>('/users/me/reading-goal')
  });

  const board = useQuery({
    queryKey: ['leaderboard'],
    queryFn: () => api<any[]>('/users/me/reading-goal/leaderboard')
  });

  const [pages, setPages] = useState('');
  const [bookId, setBookId] = useState('');
  const [goalEdit, setGoalEdit] = useState('');
  const [celebrate, setCelebrate] = useState(false);
  const [remind, setRemind] = useState(false);

  useEffect(() => {
    if (g.data) setGoalEdit(String(g.data.goal));
  }, [g.data?.goal]);

  // Show the reminder once per session if today's goal isn't met.
  useEffect(() => {
    if (
      g.data &&
      !g.data.completedToday &&
      !sessionStorage.getItem('goal-nag')
    ) {
      setRemind(true);
      sessionStorage.setItem('goal-nag', '1');
    }
  }, [g.data]);

  const inv = () => {
    qc.invalidateQueries({ queryKey: ['goal'] });
    qc.invalidateQueries({ queryKey: ['leaderboard'] });
    qc.invalidateQueries({ queryKey: ['notifications'] });
  };

  const log = useMutation({
    mutationFn: () =>
      api<Goal>('/users/me/reading-goal/logs', {
        method: 'POST',
        body: {
          pages: Number(pages),
          bookId: bookId ? Number(bookId) : null
        }
      }),

    onSuccess: r => {
      setPages('');
      inv();

      if (r.justCompleted) {
        setCelebrate(true);
      } else {
        toast(`Logged ${r.todayPages} pages today`);
      }
    },

    onError: e => toast(errMsg(e), 'error')
  });

  const setGoal = useMutation({
    mutationFn: () =>
      api('/users/me/reading-goal', {
        method: 'PUT',
        body: { pages: Number(goalEdit) }
      }),

    onSuccess: () => {
      toast('Daily goal updated');
      inv();
    },

    onError: e => toast(errMsg(e), 'error')
  });

  const del = useMutation({
    mutationFn: (id: number) =>
      api(`/users/me/reading-goal/logs/${id}`, {
        method: 'DELETE'
      }),

    onSuccess: () => {
      toast('Entry removed');
      inv();
    },

    onError: e => toast(errMsg(e), 'error')
  });

  if (g.isLoading) return <Skeleton h={120} n={3} />;
  if (g.error) return <ErrorBanner error={g.error} retry={g.refetch} />;

  const d = g.data!;

  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (Number(pages) > 0) log.mutate();
  };

  return (
    <div className="stack" style={{ gap: 22 }}>
      <div className="page-head">
        <div>
          <div className="eyebrow">Reading habit</div>
          <h1>Daily reading goal</h1>
          <p className="muted">
            Pick a daily page target, log what you read, and keep your streak alive.
            Miss a day and the streak resets to zero.
          </p>
        </div>
      </div>

      <div className="split">
        <div className="stack" style={{ gap: 18 }}>
          <GoalWidget g={d} />

          <form className="card stack" onSubmit={submit}>
            <h2>Log today's reading</h2>

            <div className="row" style={{ alignItems: 'flex-end' }}>
              <div className="field" style={{ width: 140 }}>
                <label htmlFor="pg">Pages read</label>
                <input
                  id="pg"
                  className="input"
                  type="number"
                  min={1}
                  max={1000}
                  value={pages}
                  onChange={e => setPages(e.target.value)}
                  placeholder="e.g. 15"
                />
              </div>

              <div className="field" style={{ flex: 1, minWidth: 200 }}>
                <label htmlFor="bk">Book (optional)</label>
                <select
                  id="bk"
                  className="input"
                  value={bookId}
                  onChange={e => setBookId(e.target.value)}
                >
                  <option value="">— Any book —</option>
                  {d.currentlyReading.map(b => (
                    <option key={b.id} value={b.id}>
                      {b.title}
                    </option>
                  ))}
                </select>
              </div>

              <button
  className="btn lg goal-update-btn"
  disabled={!(Number(pages) > 0) || log.isPending}
>
  + Log pages
</button>
            </div>

            <div className="row">
              {[5, 10, 20, 30].map(n => (
                <button
                  type="button"
                  key={n}
                  className="btn ghost sm"
                  onClick={() => setPages(String(n))}
                >
                  {n} pages
                </button>
              ))}
            </div>
          </form>

          <div className="card">
            <h3 style={{ marginBottom: 10 }}>Recent entries</h3>

            {d.recent.length === 0 ? (
              <p className="muted">Nothing logged yet.</p>
            ) : (
              d.recent.map(r => (
                <div
                  key={r.id}
                  className="row"
                  style={{
                    padding: '6px 0',
                    borderBottom: '1px solid var(--line)'
                  }}
                >
                  <span style={{ width: 110 }} className="faint">
                    {fmtDate(r.date)}
                  </span>

                  <b>{r.pages} pages</b>

                  <span className="faint" style={{ flex: 1 }}>
                    {r.title ?? ''}
                  </span>

                  {new Date(r.date).toDateString() ===
                    new Date().toDateString() && (
                    <button
                      className="btn link sm"
                      onClick={() => del.mutate(r.id)}
                    >
                      Undo
                    </button>
                  )}
                </div>
              ))
            )}
          </div>
        </div>

        <div className="stack" style={{ gap: 18 }}>
          <form
            className="card stack"
            onSubmit={e => {
              e.preventDefault();
              setGoal.mutate();
            }}
          >
            <h3>Your daily target</h3>

            <div className="row">
              <input
                className="input"
                style={{ width: 110 }}
                type="number"
                min={1}
                max={500}
                value={goalEdit}
                onChange={e => setGoalEdit(e.target.value)}
                aria-label="Daily page goal"
              />
              <span className="muted">pages / day</span>
            </div>

            <div className="row">
              {[10, 20, 40, 60].map(n => (
                <button
                  type="button"
                  key={n}
                  className="btn ghost sm"
                  onClick={() => setGoalEdit(String(n))}
                >
                  {n}
                </button>
              ))}
            </div>

            <button
  className="btn goal-update-btn"
  disabled={
    Number(goalEdit) === d.goal || setGoal.isPending
  }
>
  Update goal
</button>
          </form>

          <div className="card">
            <h3>Your stats</h3>

            <dl className="kv" style={{ marginTop: 10 }}>
              <dt>Total pages</dt>
              <dd>{d.totalPages}</dd>

              <dt>XP</dt>
              <dd>{d.xp} (10 per page)</dd>

              <dt>Level</dt>
              <dd>{d.level} (every 250 pages)</dd>

              <dt>Best streak</dt>
              <dd>{d.bestStreak} days</dd>
            </dl>
          </div>

          <div className="card">
            <h3 style={{ marginBottom: 8 }}>
              This week's top readers
            </h3>

            {board.data?.length === 0 && (
              <p className="muted">
                No one has logged pages this week.
              </p>
            )}

            {board.data?.map((b, i) => (
              <div
                key={i}
                className="row"
                style={{ padding: '5px 0' }}
              >
                <span style={{ width: 22 }}>
                  {['🥇', '🥈', '🥉'][i] ?? i + 1}
                </span>
                <span style={{ flex: 1 }}>{b.name}</span>
                <b>{b.pages}</b>
              </div>
            ))}
          </div>
        </div>
      </div>

      <Modal
        open={remind}
        onClose={() => setRemind(false)}
        title="Time to read!"
      >
        <p style={{ fontSize: '1.05rem' }}>
          You still need <b>{d.remaining} pages</b> today to{' '}
          {d.streak > 0 ? (
            <>
              keep your <b>{d.streak}-day streak</b>
            </>
          ) : (
            'start a new streak'
          )}
          .
        </p>

        <div
          className="row"
          style={{ marginTop: 18, justifyContent: 'flex-end' }}
        >
          <button
            className="btn ghost"
            onClick={() => setRemind(false)}
          >
            Remind me later
          </button>

          <button
            className="btn"
            onClick={() => {
              setRemind(false);
              document.getElementById('pg')?.focus();
            }}
          >
            Log pages now
          </button>
        </div>
      </Modal>

      <Modal
        open={celebrate}
        onClose={() => setCelebrate(false)}
        title="Goal complete!"
      >
        <p style={{ fontSize: '1.05rem' }}>
          You hit {d.goal} pages today. Your streak is now{' '}
          <b>
            {d.streak} day{d.streak === 1 ? '' : 's'}
          </b>
          . See you tomorrow!
        </p>

        <div
          className="row"
          style={{ marginTop: 18, justifyContent: 'flex-end' }}
        >
          <button
            className="btn"
            onClick={() => setCelebrate(false)}
          >
            Keep going
          </button>
        </div>
      </Modal>
    </div>
  );
}
