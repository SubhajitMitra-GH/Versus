/**
 * Everything the browser knows about the backend.
 *
 * One gateway is the only origin the UI talks to: it fronts user-service,
 * judge-service and duel-service, and upgrades the duel WebSocket. Pointing
 * anything here at a service port directly would work locally and break the
 * moment this is deployed behind the real gateway.
 */

export const API =
  process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080";

export function wsURL(path: string): string {
  const base = API.replace(/^http/, "ws");
  return `${base}${path}`;
}

/* --- session ---------------------------------------------------------- */

const TOKEN_KEY = "versus.token";
const NAME_KEY = "versus.username";

export type Session = { token: string; username: string };

export function saveSession(s: Session) {
  try {
    localStorage.setItem(TOKEN_KEY, s.token);
    localStorage.setItem(NAME_KEY, s.username);
  } catch {
    /* private mode, or storage disabled — the duel still works, unrated. */
  }
}

export function loadSession(): Session | null {
  try {
    const token = localStorage.getItem(TOKEN_KEY);
    const username = localStorage.getItem(NAME_KEY);
    return token && username ? { token, username } : null;
  } catch {
    return null;
  }
}

export function clearSession() {
  try {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(NAME_KEY);
  } catch {
    /* nothing to clear */
  }
}

/* --- auth ------------------------------------------------------------- */

type AuthResult =
  | { ok: true; session: Session }
  | { ok: false; error: string };

async function auth(
  path: "/api/auth/login" | "/api/auth/register",
  username: string,
  password: string,
): Promise<AuthResult> {
  let res: Response;
  try {
    res = await fetch(`${API}${path}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username, password }),
    });
  } catch {
    return { ok: false, error: "Can't reach the server. Is the gateway running on :8080?" };
  }

  const body = await res.json().catch(() => ({}) as Record<string, string>);
  if (!res.ok) {
    // 429 is the gateway's rate limiter, which returns no body at all.
    if (res.status === 429) {
      return { ok: false, error: "Too many attempts. Wait a moment and try again." };
    }
    return { ok: false, error: body.error ?? "That didn't work. Try again." };
  }
  return { ok: true, session: { token: body.token, username: body.username } };
}

export const login = (u: string, p: string) => auth("/api/auth/login", u, p);
export const register = (u: string, p: string) => auth("/api/auth/register", u, p);

/* --- profile ---------------------------------------------------------- */

export type Profile = {
  username: string;
  rating: number;
  duelsPlayed: number;
  duelsWon: number;
  winRate: number;
};

export async function me(token: string): Promise<Profile | null> {
  try {
    const res = await fetch(`${API}/api/users/me`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    return res.ok ? ((await res.json()) as Profile) : null;
  } catch {
    return null;
  }
}

export async function leaderboard(limit = 10): Promise<Profile[]> {
  try {
    const res = await fetch(`${API}/api/users/leaderboard?limit=${limit}`);
    return res.ok ? ((await res.json()) as Profile[]) : [];
  } catch {
    return [];
  }
}
