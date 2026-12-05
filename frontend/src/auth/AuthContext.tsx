import { createContext, useCallback, useContext, useEffect, useState, ReactNode } from 'react';
import { api, setSessionExpiredHandler, tokens } from '../api/client';
import type { User } from '../api/types';
import { useQueryClient } from '@tanstack/react-query';

interface AuthCtx { user: User | null; loading: boolean; login(email: string, password: string): Promise<User>; logout(): Promise<void>; reload(): Promise<void>; }
const Ctx = createContext<AuthCtx>(null!);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState(true);
  const qc = useQueryClient();

  const reload = useCallback(async () => {
    if (!tokens.access && !tokens.refresh) { setUser(null); setLoading(false); return; }
    try { setUser(await api<User>('/auth/me')); } catch { setUser(null); } finally { setLoading(false); }
  }, []);

  useEffect(() => {
    setSessionExpiredHandler(() => { setUser(null); qc.clear(); });
    reload();
  }, [reload, qc]);

  const login = async (email: string, password: string) => {
    const d = await api<{ accessToken: string; refreshToken: string; user: User }>('/auth/login', { method: 'POST', body: { email, password } });
    tokens.set(d.accessToken, d.refreshToken);
    qc.clear();
    setUser(d.user);
    return d.user;
  };
  const logout = async () => {
    try { await api('/auth/logout', { method: 'POST', body: { refreshToken: tokens.refresh } }); } catch { /* ignore */ }
    tokens.clear(); qc.clear(); setUser(null);
  };
  return <Ctx.Provider value={{ user, loading, login, logout, reload }}>{children}</Ctx.Provider>;
}
export const useAuth = () => useContext(Ctx);
export const roleLabel: Record<string, string> = { STUDENT: 'Student', PROFESSOR: 'Professor', RESEARCHER: 'Researcher', STAFF: 'University Staff', LIBRARIAN: 'Librarian' };
