import { createContext, ReactNode, useCallback, useContext, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import type { BookCard as Card, CopyStatus } from '../api/types';
import { ApiError } from '../api/client';

// ------------------------------------------------------------------ toasts (aria-live)
type Toast = { id: number; kind: 'success' | 'error' | 'info'; text: string };
const ToastCtx = createContext<(text: string, kind?: Toast['kind']) => void>(() => {});
export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<Toast[]>([]);
  const push = useCallback((text: string, kind: Toast['kind'] = 'success') => {
    const id = Date.now() + Math.random();
    setItems(t => [...t, { id, kind, text }]);
    setTimeout(() => setItems(t => t.filter(x => x.id !== id)), 4500);
  }, []);
  return (
    <ToastCtx.Provider value={push}>
      {children}
      <div className="toast-stack" aria-live="polite" role="status">
        {items.map(t => <div key={t.id} className={`toast ${t.kind}`}><span>{t.kind === 'error' ? '⚠' : t.kind === 'success' ? '✓' : 'ℹ'}</span><span>{t.text}</span></div>)}
      </div>
    </ToastCtx.Provider>
  );
}
export const useToast = () => useContext(ToastCtx);
export const errMsg = (e: unknown) => e instanceof ApiError ? e.message : 'Something went wrong. Please try again.';

// ------------------------------------------------------------------ cover with deterministic placeholder
const PALETTE = ['#1f4d3a', '#1b2a4a', '#6b3a2e', '#2d4170', '#3e5a3a', '#5a3d5c', '#244b55', '#7a5a22'];
function hash(s: string) { let h = 0; for (const c of s) h = (h * 31 + c.charCodeAt(0)) | 0; return Math.abs(h); }
export function Cover({ title, author, url, size }: { title: string; author?: string; url?: string | null; size?: string }) {
  const [failed, setFailed] = useState(false);
  if (url && !failed) return <div className="cover" style={size ? { width: size } : undefined}><img src={url} alt={`Cover of ${title}`} loading="lazy" onError={() => setFailed(true)} /></div>;
  const bg = PALETTE[hash(title) % PALETTE.length];
  return (
    <div className="cover placeholder" style={{ background: `linear-gradient(160deg, ${bg} 0%, ${bg}dd 100%)`, ...(size ? { width: size } : {}) }} role="img" aria-label={`Cover placeholder for ${title}`}>
      <div><div className="crule" /><div className="ct">{title}</div></div>
      <div className="ca">{author ? author.split(',')[0] : 'Ashoka Library'}</div>
    </div>
  );
}

export function BookCardView({ b, extra }: { b: Card; extra?: ReactNode }) {
  return (
    <Link to={`/books/${b.id}`} className="book-card">
      <Cover title={b.title} author={b.authors?.[0]} url={b.coverUrl} />
      <div>
        <div className="t">{b.title}</div>
        <div className="a">{b.authors?.join('; ') || 'Author not recorded'}</div>
      </div>
      <div className="row" style={{ gap: 6 }}>
        <span className={`avail ${b.availableCopies > 0 ? 'yes' : 'no'}`}>{b.availableCopies > 0 ? `${b.availableCopies} of ${b.totalCopies} available` : `All ${b.totalCopies} on loan`}</span>
      </div>
      {extra}
    </Link>
  );
}

export function BookGrid({ books, loading, count = 10 }: { books?: Card[]; loading?: boolean; count?: number }) {
  if (loading) return <div className="book-grid">{Array.from({ length: count }).map((_, i) => <div key={i}><div className="skel" style={{ aspectRatio: '2/3' }} /><div className="skel" style={{ height: 14, marginTop: 10 }} /><div className="skel" style={{ height: 12, marginTop: 6, width: '60%' }} /></div>)}</div>;
  return <div className="book-grid">{books?.map(b => <BookCardView key={b.id} b={b} />)}</div>;
}

export const STATUS_LABEL: Record<string, string> = { AVAILABLE: 'Available', ON_LOAN: 'On loan', RESERVED: 'Reserved', WITHDRAWN: 'Withdrawn', WAITING: 'Waiting', READY: 'Ready', FULFILLED: 'Fulfilled', EXPIRED: 'Expired', CANCELLED: 'Cancelled', ACTIVE: 'Active', RETURNED: 'Returned', SUSPENDED: 'Suspended', UNPAID: 'Unpaid', PAID: 'Paid', WAIVED: 'Waived', PRIVATE: 'Private', SHARED: 'Shared', PUBLIC: 'Public', OWNER: 'Owner', EDITOR: 'Editor', VIEWER: 'Viewer' };
const STATUS_TONE: Record<string, string> = { AVAILABLE: 'green', ON_LOAN: 'navy', RESERVED: 'gold', WITHDRAWN: 'grey', WAITING: 'navy', READY: 'green', FULFILLED: 'grey', EXPIRED: 'red', CANCELLED: 'grey', ACTIVE: 'green', RETURNED: 'grey', SUSPENDED: 'red', UNPAID: 'red', PAID: 'green', WAIVED: 'grey', PRIVATE: 'grey', SHARED: 'navy', PUBLIC: 'green', OWNER: 'gold', EDITOR: 'navy', VIEWER: 'grey' };
const STATUS_ICON: Record<string, string> = {
  AVAILABLE: '◯',
  ON_LOAN: '⟶',
  RESERVED: '◇',
  WITHDRAWN: '⊗',
  READY: '✓',
  EXPIRED: '⌛',
  UNPAID: 'ⓘ',
  PRIVATE: '⌑',
  SHARED: '⇄',
  PUBLIC: '◎',
};
export function Status({ s, children }: { s: CopyStatus | string; children?: ReactNode }) {
  return <span className={`pill ${STATUS_TONE[s] ?? 'grey'}`}>{STATUS_ICON[s] && <span aria-hidden>{STATUS_ICON[s]}</span>}{children ?? STATUS_LABEL[s] ?? s}</span>;
}

export function Empty({ glyph = '📚', title, children, action }: { glyph?: string; title: string; children?: ReactNode; action?: ReactNode }) {
  return <div className="empty"><div className="glyph" aria-hidden>{glyph}</div><h3>{title}</h3>{children && <p className="muted" style={{ marginBottom: 14 }}>{children}</p>}{action}</div>;
}

export function ErrorBanner({ error, retry }: { error: unknown; retry?: () => void }) {
  return <div className="banner error" role="alert"><span>⚠</span><span style={{ flex: 1 }}>{errMsg(error)}</span>{retry && <button className="btn sm danger" onClick={retry}>Retry</button>}</div>;
}

export function Skeleton({ h = 16, w = '100%', n = 1 }: { h?: number; w?: string | number; n?: number }) {
  return <>{Array.from({ length: n }).map((_, i) => <div key={i} className="skel" style={{ height: h, width: w, marginBottom: 10 }} />)}</>;
}

export function Modal({ open, onClose, title, children, wide }: { open: boolean; onClose(): void; title: string; children: ReactNode; wide?: boolean }) {
  useEffect(() => {
    if (!open) return;
    const k = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', k);
    return () => window.removeEventListener('keydown', k);
  }, [open, onClose]);
  if (!open) return null;
  return (
    <div className="modal-back" onMouseDown={e => e.target === e.currentTarget && onClose()}>
      <div className={`modal ${wide ? 'wide' : ''}`} role="dialog" aria-modal="true" aria-label={title}>
        <div className="card-head"><h2>{title}</h2><button className="icon-btn" onClick={onClose} aria-label="Close">✕</button></div>
        {children}
      </div>
    </div>
  );
}

export function Stat({ label, value, sub, tone, to }: { label: string; value: ReactNode; sub?: ReactNode; tone?: 'accent' | 'navy'; to?: string }) {
  const inner = <div className={`card stat ${tone ?? ''}`}><div className="label">{label}</div><div className="value">{value}</div>{sub && <div className="sub">{sub}</div>}</div>;
  return to ? <Link to={to} style={{ color: 'inherit', textDecoration: 'none' }}>{inner}</Link> : inner;
}

export function Field({ label, error, children, hint }: { label: string; error?: string | null; children: ReactNode; hint?: string }) {
  return <div className="field"><label>{label}</label>{children}{hint && !error && <span className="faint">{hint}</span>}{error && <span className="field-error">{error}</span>}</div>;
}

export const fmtDate = (d?: string | null) => d ? new Date(d).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' }) : '—';
export const fmtDateTime = (d?: string | null) => d ? new Date(d).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' }) : '—';
export const rupees = (n?: number | null) => `₹${Number(n ?? 0).toFixed(2)}`;
export function timeAgo(d: string) {
  const s = (Date.now() - new Date(d).getTime()) / 1000;
  if (s < 60) return 'just now';
  if (s < 3600) return `${Math.floor(s / 60)} min ago`;
  if (s < 86400) return `${Math.floor(s / 3600)} h ago`;
  return `${Math.floor(s / 86400)} d ago`;
}
export function daysUntil(d: string) { return Math.ceil((new Date(d).getTime() - Date.now()) / 86400000); }

/** Single-series vertical bar chart (one hue, hover tooltip, no legend needed). */
export function BarChart({ data, height = 180, format = (v: number) => String(v) }: { data: { label: string; value: number }[]; height?: number; format?: (v: number) => string }) {
  const [hover, setHover] = useState<number | null>(null);
  const W = 640, H = height, pad = { l: 34, r: 8, t: 10, b: 26 };
  const max = Math.max(1, ...data.map(d => d.value));
  const nice = Math.ceil(max / 4) * 4 || 4;
  const bw = (W - pad.l - pad.r) / Math.max(1, data.length);
  const y = (v: number) => pad.t + (H - pad.t - pad.b) * (1 - v / nice);
  return (
    <div className="chart">
      <svg viewBox={`0 0 ${W} ${H}`} role="img" aria-label="Bar chart">
        {[0, .25, .5, .75, 1].map(f => <g key={f}><line x1={pad.l} x2={W - pad.r} y1={y(nice * f)} y2={y(nice * f)} stroke="#e3dccb" strokeWidth={1} /><text x={pad.l - 6} y={y(nice * f) + 4} fontSize={10} textAnchor="end" fill="#7a807b">{Math.round(nice * f)}</text></g>)}
        {data.map((d, i) => {
          const x = pad.l + i * bw + 2, w = Math.max(2, bw - 4), top = y(d.value), h = H - pad.b - top;
          return (
            <g key={i} onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)}>
              <rect x={pad.l + i * bw} y={pad.t} width={bw} height={H - pad.t - pad.b} fill="transparent" />
              {h > 0 && <path d={`M${x},${H - pad.b} V${top + Math.min(4, h)} q0,-4 4,-4 h${w - 8} q4,0 4,4 V${H - pad.b} Z`} fill={hover === i ? '#1f4d3a' : '#2c6a50'} />}
              {(data.length <= 14 || i % Math.ceil(data.length / 10) === 0) && <text x={x + w / 2} y={H - 8} fontSize={10} textAnchor="middle" fill="#7a807b">{d.label}</text>}
            </g>
          );
        })}
      </svg>
      {hover !== null && <div className="tip" style={{ left: `${((pad.l + hover * bw + bw / 2) / W) * 100}%`, top: `${(y(data[hover].value) / H) * 100}%` }}>{data[hover].label}: <b>{format(data[hover].value)}</b></div>}
    </div>
  );
}

export function HBars({ rows, unit = '' }: { rows: { label: ReactNode; value: number; key: string | number }[]; unit?: string }) {
  const max = Math.max(1, ...rows.map(r => r.value));
  return <div>{rows.map(r => <div className="hbar" key={r.key} title={`${r.value}${unit}`}><div style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{r.label}</div><div className="track"><div className="fill" style={{ width: `${(r.value / max) * 100}%` }} /></div><div className="num">{r.value}</div></div>)}</div>;
}
