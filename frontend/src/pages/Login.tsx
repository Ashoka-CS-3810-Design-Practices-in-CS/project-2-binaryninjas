
import { FormEvent, useState } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { errMsg } from '../components/ui';
import BookFlipAnimation from './BookFlipAnimation';
import './BookFlipAnimation.css';

const DEMO = [
  { email: 'student@ashoka.edu.in', role: 'Student', name: 'Arjun' },
  { email: 'professor@ashoka.edu.in', role: 'Professor', name: 'Prof. PPD' },
  { email: 'researcher@ashoka.edu.in', role: 'Researcher', name: 'Dr. Soumyadip' },
  { email: 'staff@ashoka.edu.in', role: 'University Staff', name: 'Roshini' },
  { email: 'librarian@ashoka.edu.in', role: 'Librarian', name: 'Saransh' },
  { email: 'diya.kapoor@ashoka.edu.in', role: 'Student', name: 'Bhumi' },
];

export default function Login() {
  const { user, login } = useAuth();
  const nav = useNavigate();
  const loc = useLocation() as { state?: { from?: string } };

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [show, setShow] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [fieldErr, setFieldErr] = useState<{ email?: string; password?: string }>({});
  const [busy, setBusy] = useState(false);

  if (user) return <Navigate to={loc.state?.from ?? '/'} replace />;

  const submit = async (e: FormEvent) => {
    e.preventDefault();

    const fe: typeof fieldErr = {};
    if (!/^\S+@\S+\.\S+$/.test(email)) {
      fe.email = 'Enter your Ashoka email address.';
    }
    if (!password) {
      fe.password = 'Enter your password.';
    }

    setFieldErr(fe);
    setErr(null);

    if (Object.keys(fe).length) return;

    setBusy(true);
    try {
      await login(email, password);
      nav(loc.state?.from ?? '/', { replace: true });
    } catch (e) {
      setErr(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="login">
      
<section className="login-art">
  <div className="brand">
    <div className="brand-mark">A</div>
    <div>
      <strong>Ashoka Library</strong>
      <span>Discovery &amp; Circulation</span>
    </div>
  </div>

  <div className="reading-nook">
    <BookFlipAnimation />

    <div className="reading-nook-text">
      <h1>Welcome to Ashoka Reading Nook</h1>
      <p>Where every page opens a new possibility.</p>
    </div>
  </div>
</section>


      <section className="login-form">
        <form onSubmit={submit} noValidate>
          <div>
            <h1 style={{ fontSize: '2.1rem' }}>Sign in</h1>
            <p className="muted" style={{ marginTop: 8 }}>
              Use your Ashoka email.
            </p>
          </div>

          {err && <div className="banner error" role="alert">⚠ {err}</div>}

          <div className="field">
            <label htmlFor="email">Email</label>
            <input
              id="email"
              className={`input ${fieldErr.email ? 'invalid' : ''}`}
              type="email"
              autoComplete="username"
              placeholder="name@ashoka.edu.in"
              value={email}
              onChange={e => setEmail(e.target.value)}
            />
            {fieldErr.email && (
              <span className="field-error">{fieldErr.email}</span>
            )}
          </div>

          <div className="field">
            <label htmlFor="pw">Password</label>
            <div style={{ position: 'relative' }}>
              <input
                id="pw"
                className={`input ${fieldErr.password ? 'invalid' : ''}`}
                type={show ? 'text' : 'password'}
                autoComplete="current-password"
                value={password}
                onChange={e => setPassword(e.target.value)}
              />
              <button
                type="button"
                className="btn link sm"
                style={{ position: 'absolute', right: 14, top: 11 }}
                onClick={() => setShow(s => !s)}
              >
                {show ? 'Hide' : 'Show'}
              </button>
            </div>
            {fieldErr.password && (
              <span className="field-error">{fieldErr.password}</span>
            )}
          </div>

          <button className="btn lg" disabled={busy}>
            {busy ? 'Signing in…' : 'Sign in'}
          </button>

          <p className="faint">
            Forgot your password? Ask the circulation desk to reset it — accounts use your Ashoka identity.
          </p>

          <div className="divider" style={{ margin: '4px 0' }} />

          <div>
            <div className="eyebrow" style={{ marginBottom: 8 }}>
              Demo accounts · password Ashoka@123
            </div>
            <div className="demo-grid">
              {DEMO.map(d => (
                <button
                  type="button"
                  key={d.email}
                  className="demo-btn"
                  onClick={() => {
                    setEmail(d.email);
                    setPassword('Ashoka@123');
                  }}
                >
                  <strong>{d.role}</strong>
                  {d.name}
                </button>
              ))}
            </div>
          </div>
        </form>
      </section>
    </div>
  );
}
