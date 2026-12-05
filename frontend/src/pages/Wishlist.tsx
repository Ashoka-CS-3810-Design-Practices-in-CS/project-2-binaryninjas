import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { BookCard } from '../api/types';
import { BookCardView, BookGrid, Empty, ErrorBanner, errMsg, fmtDate, useToast } from '../components/ui';

export default function Wishlist() {
  const qc = useQueryClient();
  const toast = useToast();
  const w = useQuery({ queryKey: ['wishlist'], queryFn: () => api<BookCard[]>('/users/me/wishlist') });
  const remove = useMutation({ mutationFn: (id: number) => api(`/users/me/wishlist/${id}`, { method: 'DELETE' }), onSuccess: () => { toast('Removed from wishlist'); qc.invalidateQueries({ queryKey: ['wishlist'] }); qc.invalidateQueries({ queryKey: ['stats'] }); }, onError: e => toast(errMsg(e), 'error') });
  return (
    <div>
      <div className="page-head"><div><div className="eyebrow">Saved for later</div><h1>Wishlist</h1><p className="muted">Books you want to read. Wishlisted books also shape your recommendations.</p></div></div>
      {w.isLoading ? <BookGrid loading count={5} /> : w.error ? <ErrorBanner error={w.error} retry={w.refetch} /> :
        w.data!.length === 0 ? <div className="card"><Empty glyph="♡" title="Your wishlist is empty" action={<Link className="btn sm" to="/catalogue">Browse the catalogue</Link>}>Tap “Add to wishlist” on any book page.</Empty></div> :
          <div className="book-grid">{w.data!.map(b => <div key={b.id} className="stack" style={{ gap: 6 }}><BookCardView b={b} /><div className="row"><span className="faint">Saved {fmtDate(b.addedAt)}</span><span className="spacer" /><button className="btn link sm" onClick={() => remove.mutate(b.id)}>Remove</button></div></div>)}</div>}
    </div>
  );
}
