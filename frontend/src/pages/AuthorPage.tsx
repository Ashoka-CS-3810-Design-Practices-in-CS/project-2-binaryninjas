import { Link, useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { BookCard } from '../api/types';
import { BookGrid, ErrorBanner, Skeleton } from '../components/ui';

export default function AuthorPage() {
  const { id } = useParams();
  const a = useQuery({ queryKey: ['author', id], queryFn: () => api<{ id: number; name: string; books: BookCard[]; subjects: any[]; totalCopies: number }>(`/authors/${id}`) });
  if (a.isLoading) return <Skeleton h={40} n={3} />;
  if (a.error) return <ErrorBanner error={a.error} retry={a.refetch} />;
  const d = a.data!;
  const [last, first] = d.name.split(',').map(s => s.trim());
  return (
    <div className="stack" style={{ gap: 24 }}>
      <nav className="faint"><Link to="/catalogue">Catalogue</Link> / Authors</nav>
      <div className="card row" style={{ gap: 24, alignItems: 'center' }}>
        <div style={{ width: 84, height: 84, borderRadius: '50%', background: 'var(--navy)', color: '#fff', display: 'grid', placeItems: 'center', fontFamily: 'var(--serif)', fontSize: '2rem' }}>{(first?.[0] ?? '') + (last?.[0] ?? '')}</div>
        <div style={{ flex: 1 }}>
          <div className="eyebrow">Author</div>
          <h1>{first ? `${first} ${last}` : d.name}</h1>
          <p className="muted">{d.books.length} title{d.books.length === 1 ? '' : 's'} and {d.totalCopies} physical cop{d.totalCopies === 1 ? 'y' : 'ies'} in the Ashoka collection. Catalogued as “{d.name}”.</p>
          <div style={{ marginTop: 8 }}>{d.subjects.map(s => <Link key={s.id} className="tag" to={`/catalogue?subject=${s.id}`}>{s.name} · {s.books}</Link>)}</div>
        </div>
      </div>
      <BookGrid books={d.books} />
    </div>
  );
}
