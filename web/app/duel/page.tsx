"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { loadSession } from "@/lib/api";
import { useDuel, type Language } from "@/lib/useDuel";
import VersusBar from "@/components/VersusBar";
import CodePane, { LANGUAGES, STARTERS } from "@/components/CodePane";

export default function Duel() {
  const { state, connect, join, submit, disconnect } = useDuel();
  const [guestName, setGuestName] = useState("");
  const [language, setLanguage] = useState<Language>("PYTHON");
  const [code, setCode] = useState(STARTERS.PYTHON);
  const [pane, setPane] = useState<"problem" | "code">("problem");

  useEffect(() => {
    const session = loadSession();
    if (session) connect({ token: session.token });
  }, [connect]);

  const changeLanguage = useCallback((next: Language) => {
    setLanguage(next);
    // Only replace a buffer the player has not touched, or their work vanishes
    // on a mis-click.
    setCode((current) =>
      Object.values(STARTERS).includes(current) ? STARTERS[next] : current,
    );
  }, []);

  const canSubmit =
    state.phase === "dueling" && !state.judging && code.trim().length > 0;

  const onSubmit = useCallback(() => {
    if (canSubmit) submit(language, code);
  }, [canSubmit, submit, language, code]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key === "Enter") {
        e.preventDefault();
        onSubmit();
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onSubmit]);

  const primary =
    "rounded-xl bg-accent px-6 py-3 text-[15px] font-semibold text-white shadow-[0_6px_20px_rgb(79_70_229/0.3)] transition-all enabled:hover:bg-accent-deep disabled:cursor-not-allowed disabled:bg-line-strong disabled:text-ink-faint disabled:shadow-none";

  /* ---------- guest entry ---------- */
  if (state.phase === "idle" && !state.error) {
    return (
      <div className="flex min-h-dvh flex-col">
        <Header />
        <main className="flex flex-1 items-center justify-center px-6 py-12">
          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (guestName.trim()) connect({ guest: guestName.trim() });
            }}
            className="w-full max-w-[24rem]"
          >
            <h1 className="text-3xl font-bold tracking-tight text-ink">
              Play as a guest
            </h1>
            <p className="mt-2 text-sm leading-relaxed text-ink-dim">
              You will be matched against a real opponent. Guest duels are not
              recorded and no rating moves.{" "}
              <Link
                href="/signin"
                className="text-accent underline-offset-4 hover:underline"
              >
                Sign in
              </Link>{" "}
              to be rated.
            </p>
            <input
              value={guestName}
              onChange={(e) => setGuestName(e.target.value)}
              autoFocus
              spellCheck={false}
              placeholder="Pick a display name"
              className="mt-6 block w-full rounded-xl border border-line-strong bg-card px-4 py-3 text-[15px] text-ink outline-none transition-all placeholder:text-ink-faint focus:border-accent focus:shadow-[0_0_0_4px_var(--color-accent-wash)]"
            />
            <button
              type="submit"
              disabled={!guestName.trim()}
              className={`mt-4 w-full ${primary}`}
            >
              Continue
            </button>
          </form>
        </main>
      </div>
    );
  }

  /* ---------- lobby / queue ---------- */
  if (state.phase !== "dueling" && state.phase !== "over") {
    return (
      <div className="flex min-h-dvh flex-col">
        <Header name={state.you} rated={state.rated} />
        <main className="flex flex-1 flex-col items-center justify-center gap-5 px-6 text-center">
          {state.phase === "queued" ? (
            <>
              <Spinner />
              <h1 className="text-3xl font-bold tracking-tight text-ink">
                Finding an opponent
              </h1>
              <p className="font-code text-sm text-ink-dim">
                {state.waiting} {state.waiting === 1 ? "player" : "players"} in
                the queue
              </p>
            </>
          ) : (
            <>
              <h1 className="text-3xl font-bold tracking-tight text-ink">
                {state.phase === "connecting" ? "Connecting…" : "Ready to duel"}
              </h1>
              <p className="max-w-[46ch] text-sm leading-relaxed text-ink-dim">
                You and your opponent get the same problem at the same instant.
                First correct solution wins.
              </p>
              <button
                onClick={join}
                disabled={state.phase !== "lobby"}
                className={`mt-2 ${primary}`}
              >
                Find an opponent
              </button>
            </>
          )}

          {state.error && (
            <p
              role="alert"
              className="max-w-[40ch] rounded-md border border-reject/35 bg-reject/10 px-4 py-3 text-sm text-ink"
            >
              {state.error}{" "}
              <Link href="/" className="text-accent underline-offset-4 hover:underline">
                Go back
              </Link>
            </p>
          )}
        </main>
      </div>
    );
  }

  /* ---------- the duel ---------- */
  const p = state.problem;

  return (
    <div className="relative flex h-dvh flex-col overflow-hidden pt-1">
      <VersusBar
        you={state.you}
        opponent={state.opponent}
        yourAttempt={state.yourAttempt}
        theirAttempt={state.theirAttempt}
        judging={state.judging}
        centre={state.duelId ? `duel ${state.duelId}` : undefined}
      />

      <div className="mx-3 mb-2 flex gap-1 rounded-xl bg-card/60 p-1 lg:hidden">
        {(["problem", "code"] as const).map((k) => (
          <button
            key={k}
            onClick={() => setPane(k)}
            className={`flex-1 rounded-lg py-2 text-sm font-semibold capitalize transition-colors ${
              pane === k ? "bg-accent text-white" : "text-ink-dim"
            }`}
          >
            {k}
          </button>
        ))}
      </div>

      <div className="grid min-h-0 flex-1 gap-3 px-3 pb-3 lg:grid-cols-[minmax(0,32rem)_1fr]">
        {/* Statement */}
        <section
          className={`glass min-h-0 overflow-y-auto rounded-2xl px-7 py-6 ${
            pane === "problem" ? "" : "hidden lg:block"
          }`}
        >
          {p && (
            <>
              <h1 className="text-2xl font-bold tracking-tight text-ink">
                {p.title}
              </h1>
              <p className="mt-2 flex flex-wrap gap-x-2 gap-y-1 font-code text-xs text-ink-faint">
                <span>rating {p.rating}</span>
                <span>·</span>
                <span>{p.timeLimitSeconds}s</span>
                <span>·</span>
                <span>{Math.round(p.memoryLimitKb / 1000)} MB</span>
                {p.tags?.length ? (
                  <>
                    <span>·</span>
                    <span>{p.tags.join(", ")}</span>
                  </>
                ) : null}
              </p>

              <div className="mt-6 max-w-[68ch] text-[15px] leading-[1.7] text-ink-dim">
                <Statement text={p.description} />
              </div>

              {state.examples.map((ex, i) => (
                <div
                  key={i}
                  className="mt-6 overflow-hidden rounded-2xl border border-line bg-card"
                >
                  <p className="border-b border-line bg-sunk px-4 py-2 font-code text-xs font-medium text-ink-faint">
                    Example {i + 1} — input
                  </p>
                  <pre className="overflow-x-auto px-4 py-3 font-code text-[13px] leading-relaxed text-ink">
{ex.input}
                  </pre>
                  <p className="border-y border-line bg-sunk px-4 py-2 font-code text-xs font-medium text-ink-faint">
                    Expected output
                  </p>
                  <pre className="overflow-x-auto px-4 py-3 font-code text-[13px] leading-relaxed text-ink">
{ex.expectedOutput}
                  </pre>
                </div>
              ))}

              {p.sourceUrl && (
                <p className="mt-8 font-code text-xs text-ink-faint">
                  {p.sourceOrigin ?? "Codeforces"} ·{" "}
                  <a
                    href={p.sourceUrl}
                    target="_blank"
                    rel="noreferrer noopener"
                    className="underline decoration-line-strong underline-offset-2 hover:text-ink-dim"
                  >
                    original problem
                  </a>{" "}
                  · CC BY 4.0
                </p>
              )}
            </>
          )}
        </section>

        {/* Editor */}
        <section
          className={`glass flex min-h-0 flex-col overflow-hidden rounded-2xl ${pane === "code" ? "" : "hidden lg:flex"}`}
        >
          <div className="flex items-center justify-between gap-3 border-b border-line/70 px-4 py-2.5">
            <div className="flex gap-1">
              {LANGUAGES.map((l) => (
                <button
                  key={l.id}
                  onClick={() => changeLanguage(l.id)}
                  className={`rounded-lg px-3 py-1.5 text-[13px] font-semibold transition-colors ${
                    language === l.id
                      ? "bg-accent-wash text-accent"
                      : "text-ink-faint hover:bg-sunk hover:text-ink-dim"
                  }`}
                >
                  {l.label}
                </button>
              ))}
            </div>
            <span className="hidden font-code text-xs text-ink-faint sm:block">
              ⌘/Ctrl + ↵ to submit
            </span>
          </div>

          <div className="min-h-0 flex-1 bg-card">
            <CodePane
              language={language}
              value={code}
              onChange={setCode}
              disabled={state.judging || state.phase === "over"}
            />
          </div>

          <Console state={state} onSubmit={onSubmit} canSubmit={canSubmit} primary={primary} />
        </section>
      </div>

      {state.phase === "over" && state.outcome && (
        <Outcome
          outcome={state.outcome}
          you={state.you}
          rated={state.rated}
          primary={primary}
          onLeave={() => {
            disconnect();
            window.location.href = "/";
          }}
        />
      )}
    </div>
  );
}

/* ---------------------------------------------------------------- pieces */

function Header({ name, rated }: { name?: string; rated?: boolean }) {
  return (
    <header className="glass mx-auto mt-4 flex w-[calc(100%-2rem)] max-w-6xl items-center justify-between rounded-2xl px-5 py-3">
      <Link
        href="/"
        className="font-display text-lg font-bold tracking-tight text-ink transition-colors hover:text-accent"
      >
        Versus
      </Link>
      {name && (
        <span className="font-code text-sm text-ink-dim">
          {name}
          <span className={rated ? "text-accept" : "text-ink-faint"}>
            {" · "}
            {rated ? "rated" : "unrated"}
          </span>
        </span>
      )}
    </header>
  );
}

/**
 * Codeforces statements arrive as one plain-text blob with bare "Input",
 * "Output", "Examples" and "Note" lines acting as headings. Left as body text
 * they vanish, and a player scanning for the input format has to read the whole
 * statement. Promoting those exact lines costs nothing and invents nothing.
 */
const SECTION = /^(input|output|examples?|notes?|constraints?|interaction)$/i;

function Statement({ text }: { text: string }) {
  return (
    <>
      {text.split(/\n{2,}/).map((block, i) => {
        const trimmed = block.trim();
        if (SECTION.test(trimmed)) {
          return (
            <h2
              key={i}
              className="mt-7 mb-2 text-[13px] font-semibold uppercase tracking-wider text-ink"
            >
              {trimmed}
            </h2>
          );
        }
        return (
          <p key={i} className="mt-4 whitespace-pre-wrap first:mt-0">
            {block}
          </p>
        );
      })}
    </>
  );
}

function Spinner() {
  return (
    <span
      aria-hidden
      className="h-5 w-5 shrink-0 animate-spin rounded-full border-2 border-line-strong border-t-accent"
    />
  );
}

function Console({
  state,
  onSubmit,
  canSubmit,
  primary,
}: {
  state: ReturnType<typeof useDuel>["state"];
  onSubmit: () => void;
  canSubmit: boolean;
  primary: string;
}) {
  const a = state.yourAttempt;
  const accepted = a?.verdict === "ACCEPTED";

  return (
    <div className="border-t border-line bg-card/70">
      <div className="flex items-start gap-4 px-4 py-3">
        <div className="min-w-0 flex-1">
          {state.judging ? (
            <p className="flex items-center gap-2 text-sm text-wait">
              <Spinner />
              Judging your submission…
            </p>
          ) : a ? (
            <>
              <p className="flex items-baseline gap-2">
                <span
                  className={`text-sm font-semibold ${accepted ? "text-accept" : "text-reject"}`}
                >
                  {accepted ? "Accepted" : a.verdict.replace(/_/g, " ").toLowerCase()}
                </span>
                <span className="font-code text-xs text-ink-dim">
                  {a.testsPassed}/{a.testsTotal} tests
                  {a.judgedInMs ? ` · ${a.judgedInMs} ms` : ""}
                </span>
              </p>
              {a.failureMessage && (
                <pre className="mt-2 max-h-20 overflow-auto whitespace-pre-wrap rounded-xl border border-line bg-sunk px-3.5 py-2.5 font-code text-xs leading-relaxed text-ink-dim">
{a.failureMessage}
                </pre>
              )}
            </>
          ) : (
            <p className="text-sm text-ink-faint">No submission yet</p>
          )}
        </div>

        <button onClick={onSubmit} disabled={!canSubmit} className={`shrink-0 ${primary}`}>
          {state.judging ? "Judging…" : "Submit"}
        </button>
      </div>

      {state.log.length > 0 && (
        <ul className="max-h-16 overflow-y-auto border-t border-line/70 px-4 py-2">
          {state.log
            .slice()
            .reverse()
            .map((l, i) => (
              <li key={i} className="font-code text-xs leading-relaxed">
                <span
                  className={
                    l.side === "them"
                      ? "text-p2"
                      : l.side === "you"
                        ? "text-p1"
                        : "text-ink-faint"
                  }
                >
                  {l.side === "them" ? "opponent" : l.side === "you" ? "you" : "—"}
                </span>{" "}
                <span className="text-ink-dim">{l.text}</span>
              </li>
            ))}
        </ul>
      )}
    </div>
  );
}

function Outcome({
  outcome,
  you,
  rated,
  primary,
  onLeave,
}: {
  outcome: { won: boolean; winner: string; reason: string; durationMs: number };
  you: string;
  rated: boolean;
  primary: string;
  onLeave: () => void;
}) {
  const seconds = (outcome.durationMs / 1000).toFixed(1);
  const forfeit = outcome.reason === "FORFEIT" || outcome.reason === "DISCONNECT";

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={outcome.won ? "You won" : "You lost"}
      className="absolute inset-0 z-50 flex items-center justify-center bg-page/60 px-6 backdrop-blur-sm"
    >
      <div className="glass w-full max-w-[26rem] rounded-3xl p-8">
        <p
          className={`text-sm font-medium ${outcome.won ? "text-accept" : "text-reject"}`}
        >
          {forfeit ? "Won by forfeit" : outcome.won ? "You won" : "You lost"}
        </p>
        <h2 className="mt-2 text-2xl font-bold tracking-tight text-ink">
          {outcome.winner && outcome.winner !== you
            ? `${outcome.winner} solved it first`
            : "Solved"}
        </h2>
        <p className="mt-2 text-sm text-ink-dim">
          Duel lasted {seconds} seconds.{" "}
          {rated ? "Your rating has been updated." : "Guest duels are unrated."}
        </p>

        <div className="mt-7 flex gap-3">
          <button onClick={() => window.location.reload()} className={`flex-1 ${primary}`}>
            Play again
          </button>
          <button
            onClick={onLeave}
            className="glass flex-1 rounded-xl px-5 py-3 text-[15px] font-semibold text-ink transition-colors hover:text-accent"
          >
            Leave
          </button>
        </div>
      </div>
    </div>
  );
}
