import { useEffect, useState, FormEvent } from "react";
import { useNavigate } from "react-router-dom";
import { getCsrf, login } from "../lib/api";

export default function Login() {
  const navigate = useNavigate();
  const [error, setError] = useState("");
  const [loggingIn, setLoggingIn] = useState(false);

  useEffect(() => {
    void getCsrf().catch(() => {
      // Bootstrap best-effort; the login response will surface any real failure.
    });
  }, []);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const username = (form.elements.namedItem("username") as HTMLInputElement).value;
    const password = (form.elements.namedItem("password") as HTMLInputElement).value;

    setError("");
    setLoggingIn(true);
    try {
      const res = await login(username, password);
      if (res.ok) {
        // Spring rotates the CSRF token on login; fetch the fresh token.
        await getCsrf();
        navigate("/", { replace: true });
        return;
      }
      setError(
        res.status === 429 ? "Too many attempts. Try again later." : "Invalid username or password"
      );
    } catch {
      setError("Invalid username or password");
    } finally {
      setLoggingIn(false);
    }
  }

  return (
    <div data-testid="page-login">
      <h1>Login</h1>
      <form onSubmit={handleSubmit} noValidate>
        <label>
          Username <input name="username" type="text" required />
        </label>
        <label>
          Password <input name="password" type="password" required />
        </label>
        <button type="submit" disabled={loggingIn}>
          {loggingIn ? "Signing in…" : "Sign in"}
        </button>
        {error && <p>{error}</p>}
      </form>
    </div>
  );
}
