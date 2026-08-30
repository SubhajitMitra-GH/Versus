"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { login, register, saveSession } from "@/lib/api";

type Mode = "signin" | "register";

export default function SignIn() {
  const router = useRouter();
  const [mode, setMode] = useState<Mode>("signin");
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError("");
    setBusy(true);
    const result =
      mode === "signin"
        ? await login(username.trim(), password)
        : await register(username.trim(), password);
    setBusy(false);
    if (!result.ok) return setError(result.error);
    saveSession(result.session);
    router.push("/duel");
  }

  const canSubmit = username.trim().length > 0 && password.length > 0 && !busy;
  const field =
    "mt-2 block w-full rounded-xl border border-line-strong bg-card px-4 py-3 text-[15px] text-ink outline-none transition-all placeholder:text-ink-faint focus:border-accent focus:shadow-[0_0_0_4px_var(--color-accent-wash)]";

  return (
    <div className="flex min-h-dvh flex-col">
      <header className="glass mx-auto mt-4 flex w-[calc(100%-2rem)] max-w-6xl items-center justify-between rounded-2xl px-5 py-3">
        <Link
          href="/"
          className="font-display text-lg font-bold tracking-tight text-ink transition-colors hover:text-accent"
        >
          Versus
        </Link>
        <Link
          href="/duel"
          className="rounded-lg px-3 py-2 text-sm font-medium text-ink-dim transition-colors hover:bg-accent-wash hover:text-accent"
        >
          Play as guest
        </Link>
      </header>

      <main className="flex flex-1 items-center justify-center px-6 py-12">
        <div className="w-full max-w-[24rem]">
          <h1 className="text-3xl font-bold tracking-tight text-ink">
            {mode === "signin" ? "Sign in" : "Create an account"}
          </h1>
          <p className="mt-2 text-sm leading-relaxed text-ink-dim">
            {mode === "signin"
              ? "Signed-in duels move your Elo rating."
              : "No email needed. Your rating starts at 1200."}
          </p>

          <form
            onSubmit={onSubmit}
            className="glass mt-7 rounded-3xl p-7"
          >
            <label className="block">
              <span className="text-[13px] font-semibold text-ink-dim">
                Username
              </span>
              <input
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                autoComplete="username"
                autoFocus
                spellCheck={false}
                placeholder="tourist"
                className={field}
              />
            </label>

            <label className="mt-5 block">
              <span className="text-[13px] font-semibold text-ink-dim">
                Password
              </span>
              <input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete={mode === "signin" ? "current-password" : "new-password"}
                placeholder="••••••••"
                className={field}
              />
            </label>

            {error && (
              <p
                role="alert"
                className="mt-5 rounded-xl border border-reject/25 bg-reject/8 px-4 py-3 text-sm font-medium text-reject"
              >
                {error}
              </p>
            )}

            <button
              type="submit"
              disabled={!canSubmit}
              className="mt-7 w-full rounded-xl bg-accent px-5 py-3.5 text-[15px] font-semibold text-white shadow-[0_6px_20px_rgb(79_70_229/0.3)] transition-all enabled:hover:bg-accent-deep disabled:cursor-not-allowed disabled:bg-line-strong disabled:text-ink-faint disabled:shadow-none"
            >
              {busy ? "Working…" : mode === "signin" ? "Sign in" : "Create account"}
            </button>
          </form>

          <p className="mt-5 text-center text-sm text-ink-dim">
            {mode === "signin" ? "No account yet?" : "Already have one?"}{" "}
            <button
              type="button"
              onClick={() => {
                setMode(mode === "signin" ? "register" : "signin");
                setError("");
              }}
              className="font-semibold text-accent underline-offset-4 hover:underline"
            >
              {mode === "signin" ? "Create one" : "Sign in"}
            </button>
          </p>
        </div>
      </main>
    </div>
  );
}
