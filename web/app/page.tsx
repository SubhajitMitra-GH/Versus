"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import gsap from "gsap";
import { loadSession, type Session } from "@/lib/api";

/**
 * The landing surface.
 *
 * The demo panel is the argument: your row is sharp, your opponent's row is
 * frosted. A visitor understands the rule — you see their progress, never their
 * code — before reading a word of it.
 */
export default function Home() {
  const root = useRef<HTMLDivElement>(null);
  const [session, setSession] = useState<Session | null>(null);

  useEffect(() => setSession(loadSession()), []);

  useEffect(() => {
    const ctx = gsap.context(() => {
      gsap
        .timeline({ defaults: { ease: "expo.out", duration: 1 } })
        .from(".rise", { y: 26, opacity: 0, stagger: 0.08 }, 0)
        .from(".panel", { y: 34, opacity: 0, duration: 1.1 }, 0.35)
        // The bars run at the pace a duel actually resolves at, so the first
        // thing a visitor sees the product do is the mechanic itself.
        .from(".bar-you", { scaleX: 0, transformOrigin: "left", duration: 1.5 }, 0.8)
        .from(".bar-opp", { scaleX: 0, transformOrigin: "left", duration: 2.0 }, 0.8);
    }, root);
    return () => ctx.revert();
  }, []);

  return (
    <div ref={root} className="flex min-h-dvh flex-col">
      <header className="sticky top-0 z-20">
        <div className="glass mx-auto mt-4 flex w-[calc(100%-2rem)] max-w-6xl items-center justify-between rounded-2xl px-5 py-3">
          <span className="font-display text-lg font-bold tracking-tight text-ink">
            Versus
          </span>
          <nav className="flex items-center gap-2">
            <Link
              href="/duel"
              className="rounded-lg px-3 py-2 text-sm font-medium text-ink-dim transition-colors hover:bg-accent-wash hover:text-accent"
            >
              Play
            </Link>
            {session ? (
              <span className="rounded-lg bg-accent-wash px-3 py-2 font-code text-sm text-accent">
                {session.username}
              </span>
            ) : (
              <Link
                href="/signin"
                className="rounded-lg px-3 py-2 text-sm font-medium text-ink-dim transition-colors hover:bg-accent-wash hover:text-accent"
              >
                Sign in
              </Link>
            )}
          </nav>
        </div>
      </header>

      <main className="mx-auto grid w-full max-w-6xl flex-1 items-center gap-14 px-6 py-16 lg:grid-cols-[1fr_minmax(0,26rem)] lg:gap-16 lg:py-24">
        <div>
          <span className="rise inline-flex items-center gap-2 rounded-full border border-accent/20 bg-accent-wash px-3 py-1.5 font-code text-xs font-medium text-accent">
            <span className="h-1.5 w-1.5 rounded-full bg-accent" />
            Real-time 1v1
          </span>

          <h1 className="rise mt-6 text-[clamp(2.7rem,5.6vw,4.2rem)] font-bold leading-[1.05] text-ink">
            Race someone.
            <br />
            Not the clock.
          </h1>

          <p className="rise mt-6 max-w-[46ch] text-[17px] leading-relaxed text-ink-dim">
            You and one opponent get the same Codeforces problem at the same
            instant. Their tests pass in front of you as you type. You never see
            a line of their code. First correct solution wins.
          </p>

          <div className="rise mt-9 flex flex-wrap items-center gap-3">
            <Link
              href="/duel"
              className="group inline-flex items-center gap-2 rounded-xl bg-accent px-7 py-3.5 text-[15px] font-semibold text-white shadow-[0_6px_20px_rgb(79_70_229/0.32)] transition-all hover:bg-accent-deep hover:shadow-[0_8px_26px_rgb(79_70_229/0.4)]"
            >
              Play a duel
              <span aria-hidden className="transition-transform group-hover:translate-x-0.5">
                →
              </span>
            </Link>
            {!session && (
              <Link
                href="/signin"
                className="glass inline-flex items-center rounded-xl px-7 py-3.5 text-[15px] font-semibold text-ink transition-colors hover:text-accent"
              >
                Sign in to be rated
              </Link>
            )}
          </div>

          <dl className="rise mt-12 grid max-w-lg grid-cols-2 gap-x-8 gap-y-5 sm:grid-cols-4">
            {[
              ["Problems", "109"],
              ["Rating", "800–1200"],
              ["Languages", "3"],
              ["Hidden tests", "1,870"],
            ].map(([k, v]) => (
              <div key={k}>
                <dt className="text-xs font-medium text-ink-faint">{k}</dt>
                <dd className="mt-1 font-display text-xl font-bold text-ink">{v}</dd>
              </div>
            ))}
          </dl>
        </div>

        {/* The rule, demonstrated. Sharp you, frosted them. */}
        <section aria-label="What a duel looks like" className="panel">
          <div className="glass rounded-3xl p-6">
            <div className="flex items-center justify-between">
              <span className="font-display text-sm font-bold text-ink">
                Live duel
              </span>
              <span className="font-code text-xs text-ink-faint">21 tests</span>
            </div>

            {/* You: fully legible. */}
            <div className="mt-6 rounded-2xl border border-line bg-card p-4">
              <div className="flex items-baseline justify-between">
                <span className="text-sm font-semibold text-ink">you</span>
                <span className="font-code text-xs text-accept">
                  21/21 · Accepted
                </span>
              </div>
              <div className="mt-3 h-2 overflow-hidden rounded-full bg-sunk">
                <div className="bar-you h-full w-full rounded-full bg-p1" />
              </div>
              <pre className="mt-3 overflow-hidden font-code text-[11px] leading-relaxed text-ink-dim">
{`for i in range(n):
    total += a[i] * 2`}
              </pre>
            </div>

            {/* Them: shape survives, detail does not. */}
            <div className="frosted relative mt-3 overflow-hidden rounded-2xl p-4">
              <div className="flex items-baseline justify-between">
                <span className="text-sm font-semibold text-ink">opponent</span>
                <span className="font-code text-xs text-ink-dim">
                  14/21 · Wrong answer
                </span>
              </div>
              <div className="mt-3 h-2 overflow-hidden rounded-full bg-sunk">
                <div
                  className="bar-opp h-full rounded-full bg-p2"
                  style={{ width: "66.6%" }}
                />
              </div>
              {/* Their code is present in the markup as shape only — blurred
                  past legibility and hidden from assistive tech, the same way
                  the server never sends it. */}
              <pre
                aria-hidden
                className="mt-3 select-none overflow-hidden font-code text-[11px] leading-relaxed text-ink-faint blur-[5px]"
              >
{`while left < right:
    mid = (left + right)`}
              </pre>
              <span className="pointer-events-none absolute bottom-4 right-4 rounded-full bg-card/80 px-2.5 py-1 font-code text-[10px] font-medium text-ink-dim">
                code hidden
              </span>
            </div>

            <p className="mt-5 text-xs leading-relaxed text-ink-faint">
              Illustrative. You always see how far they have got — never how
              they got there.
            </p>
          </div>
        </section>
      </main>

      <footer className="mx-auto w-full max-w-6xl px-6 py-8">
        <p className="text-xs leading-relaxed text-ink-faint">
          Problems from{" "}
          <a
            href="https://github.com/google-deepmind/code_contests"
            target="_blank"
            rel="noreferrer noopener"
            className="font-medium text-ink-dim underline decoration-line-strong underline-offset-2 transition-colors hover:text-accent"
          >
            DeepMind CodeContests
          </a>
          , sourced from Codeforces. Licensed CC BY 4.0.
        </p>
      </footer>
    </div>
  );
}
