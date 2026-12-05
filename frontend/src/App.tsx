import { Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { ReactNode } from 'react';
import { useAuth } from './auth/AuthContext';
import { Layout } from './components/Layout';
import Login from './pages/Login';
import Dashboard from './pages/Dashboard';
import Catalogue from './pages/Catalogue';
import BookDetails from './pages/BookDetails';
import AuthorPage from './pages/AuthorPage';
import MyLibrary from './pages/MyLibrary';
import { ListsPage, ListDetail, DiscoverLists } from './pages/Lists';
import Wishlist from './pages/Wishlist';
import Recommendations from './pages/Recommendations';
import Notifications from './pages/Notifications';
import Profile from './pages/Profile';
import Goals from './pages/Goals';
import Circulation from './pages/Circulation';
import CatalogueManagement, { BookEditor } from './pages/CatalogueManagement';
import Analytics from './pages/Analytics';
import Members from './pages/Members';
import { Empty } from './components/ui';

function Protected({ children, roles }: { children: ReactNode; roles?: string[] }) {
  const { user, loading } = useAuth();
  const loc = useLocation();
  if (loading) return <div style={{ display: 'grid', placeItems: 'center', height: '100vh' }} className="muted">Loading Ashoka Library…</div>;
  if (!user) return <Navigate to="/login" state={{ from: loc.pathname + loc.search }} replace />;
  if (roles && !roles.includes(user.role)) return <Empty glyph="🔒" title="You don't have access to this page">This area is for {roles.map(r => r.toLowerCase()).join(', ')} accounts.</Empty>;
  return <>{children}</>;
}

const MEMBERS = ['STUDENT', 'PROFESSOR', 'RESEARCHER', 'STAFF'];

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route element={<Protected><Layout /></Protected>}>
        <Route index element={<Dashboard />} />
        <Route path="catalogue" element={<Catalogue />} />
        <Route path="books/:id" element={<BookDetails />} />
        <Route path="authors/:id" element={<AuthorPage />} />
        <Route path="my-library" element={<Protected roles={MEMBERS}><MyLibrary /></Protected>} />
        <Route path="loans" element={<Protected roles={MEMBERS}><MyLibrary fixed="loans" /></Protected>} />
        <Route path="holds" element={<Protected roles={MEMBERS}><MyLibrary fixed="holds" /></Protected>} />
        <Route path="lists" element={<ListsPage />} />
        <Route path="lists/discover" element={<DiscoverLists />} />
        <Route path="lists/:id" element={<ListDetail />} />
        <Route path="wishlist" element={<Wishlist />} />
        <Route path="recommendations" element={<Recommendations />} />
        <Route path="notifications" element={<Notifications />} />
        <Route path="profile" element={<Profile />} />
        <Route path="goals" element={<Goals />} />
        <Route path="circulation" element={<Protected roles={['LIBRARIAN']}><Circulation /></Protected>} />
        <Route path="manage" element={<Protected roles={['LIBRARIAN']}><CatalogueManagement /></Protected>} />
        <Route path="manage/new" element={<Protected roles={['LIBRARIAN']}><BookEditor /></Protected>} />
        <Route path="manage/books/:id" element={<Protected roles={['LIBRARIAN']}><BookEditor /></Protected>} />
        <Route path="analytics" element={<Protected roles={['LIBRARIAN']}><Analytics /></Protected>} />
        <Route path="members" element={<Protected roles={['LIBRARIAN']}><Members /></Protected>} />
        <Route path="*" element={<Empty glyph="🧭" title="Page not found">That page isn't on our shelves.</Empty>} />
      </Route>
    </Routes>
  );
}
