import { useState } from "react";
import { useNavigate, useLocation, Link } from "react-router-dom";
import { useLogin } from "../hooks/useAuth";
import { getSavedTheme, setTheme, type Theme } from "../lib/theme";

const inputClass =
  "bg-bg-canvas border border-border-default rounded-lg px-3.5 py-2.5 w-full text-sm text-text-strong placeholder:text-text-faint focus:outline-none focus:ring-2 focus:ring-primary focus:border-primary transition-colors";

export default function Login() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [theme, setThemeState] = useState<Theme>(() => getSavedTheme());

  const login = useLogin();
  const navigate = useNavigate();
  const location = useLocation();
  const registrationMessage = (location.state as { registrationMessage?: string } | null)?.registrationMessage;

  const toggleTheme = () => {
    const next: Theme = theme === "dark" ? "light" : "dark";
    setTheme(next);
    setThemeState(next);
  };

  const onSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    setError("");
    login.mutate(
      { email, password },
      {
        onSuccess: () => navigate("/"),
        onError: (err: Error) => setError(err.message),
      }
    );
  };

  return (
    <div className="min-h-screen flex items-center justify-center bg-bg-app p-4 relative">
      <button
        type="button"
        onClick={toggleTheme}
        className="fixed top-4 right-4 w-10 h-10 rounded-full bg-bg-card border border-border-default flex items-center justify-center text-text-muted hover:text-text-strong hover:bg-bg-inset shadow-sm transition-colors"
        aria-label={theme === "dark" ? "Switch to light theme" : "Switch to dark theme"}
        title={theme === "dark" ? "Switch to light theme" : "Switch to dark theme"}
      >
        {theme === "dark" ? (
          <svg className="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="4" /><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M4.93 19.07l1.41-1.41M17.66 6.34l1.41-1.41" /></svg>
        ) : (
          <svg className="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z" /></svg>
        )}
      </button>
      <div className="w-full max-w-md">
        <div className="flex flex-col items-center mb-6">
          <div className="w-14 h-14 rounded-2xl bg-primary text-white flex items-center justify-center shadow-lg mb-4">
            <svg className="w-7 h-7" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M12 3l7 3v5c0 5-3 8-7 10-4-2-7-5-7-10V6l7-3z" /><path d="M9 12l2 2 4-4" /></svg>
          </div>
          <h1 className="text-2xl font-bold text-text-strong tracking-tight">Sign in to Research</h1>
          <p className="text-sm text-text-muted mt-1">
            Sign in to your pentest logging workspace.
          </p>
        </div>

        <div className="bg-bg-card rounded-xl shadow-sm border border-border-default p-6 md:p-8">
          {registrationMessage && (
            <p className="bg-success-soft text-success rounded-lg p-3 text-sm mb-4">
              {registrationMessage}
            </p>
          )}
          <form onSubmit={onSubmit} className="flex flex-col gap-4">
            <label className="flex flex-col gap-1.5">
              <span className="text-sm font-medium text-text-strong">Email</span>
              <input
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                required
                placeholder="you@example.com"
                className={inputClass}
              />
            </label>
            <label className="flex flex-col gap-1.5">
              <span className="text-sm font-medium text-text-strong">Password</span>
              <input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
                placeholder="••••••••"
                className={inputClass}
              />
            </label>
            {error && (
              <div className="bg-danger-soft border border-danger/30 text-danger rounded-lg p-3 text-sm font-medium">
                {error}
              </div>
            )}
            <button
              type="submit"
              disabled={login.isPending}
              className="w-full bg-primary text-white rounded-lg px-4 py-2.5 text-sm font-semibold hover:bg-primary-hover disabled:opacity-50 transition-colors mt-1"
            >
              {login.isPending ? "Signing in..." : "Sign in"}
            </button>
          </form>
        </div>

        <p className="text-text-muted text-sm mt-6 text-center">
          No account?{" "}
          <Link to="/register" className="text-primary font-medium hover:underline">
            Create one
          </Link>
        </p>
      </div>
    </div>
  );
}
