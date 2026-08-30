"use client";

import type { Attempt } from "@/lib/useDuel";

/**
 * The scoreboard.
 *
 * Both players read as rows in one table rather than two opposed panels: at a
 * glance the comparison is vertical, which is how you actually read a lead.
 * Verdict colour never travels alone — the word is always beside it.
 */

const VERDICT_LABEL: Record<string, string> = {
  ACCEPTED: "Accepted",
  WRONG_ANSWER: "Wrong answer",
  COMPILE_ERROR: "Compile error",
  RUNTIME_ERROR: "Runtime error",
  TIME_LIMIT_EXCEEDED: "Time limit exceeded",
};

function Row({
  name,
  attempt,
  ink,
  judging,
  you,
}: {
  name: string;
  attempt: Attempt | null;
  ink: string;
  judging?: boolean;
  you?: boolean;
}) {
  /* You are a clear surface; your opponent is a frosted one. The asymmetry is
     the point, so it is expressed in the material and not only in colour. */
  const filled =
    attempt && attempt.testsTotal
      ? Math.min(100, (attempt.testsPassed / attempt.testsTotal) * 100)
      : 0;
  const accepted = attempt?.verdict === "ACCEPTED";

  return (
    <div className={`min-w-0 flex-1 rounded-2xl px-4 py-3 ${you ? "bg-card border border-line" : "frosted"}`}>
      <div className="flex items-baseline justify-between gap-3">
        <span className="flex min-w-0 items-baseline gap-2">
          <span className="truncate text-sm font-semibold text-ink">{name || "—"}</span>
          {you && <span className="font-code text-[11px] text-ink-faint">you</span>}
        </span>

        <span className="flex shrink-0 items-baseline gap-2 font-code text-[11px]">
          {attempt && (
            <span className="tabular-nums text-ink-dim">
              {attempt.testsPassed}/{attempt.testsTotal}
            </span>
          )}
          <span
            className={
              judging
                ? "text-wait"
                : accepted
                  ? "text-accept"
                  : attempt
                    ? "text-reject"
                    : "text-ink-faint"
            }
          >
            {judging
              ? "Judging…"
              : attempt
                ? (VERDICT_LABEL[attempt.verdict] ?? attempt.verdict)
                : "No submission"}
          </span>
        </span>
      </div>

      {/* The rule, stated where it applies: their progress is public, their
          source never is. */}
      {!you && (
        <span className="mt-1 inline-flex items-center gap-1.5 font-code text-[10px] text-ink-faint">
          <svg viewBox="0 0 16 16" aria-hidden className="h-3 w-3" fill="none">
            <rect x="3.25" y="7" width="9.5" height="6.25" rx="1.5" stroke="currentColor" strokeWidth="1.3" />
            <path d="M5.75 7V5.25a2.25 2.25 0 0 1 4.5 0V7" stroke="currentColor" strokeWidth="1.3" />
          </svg>
          code hidden
        </span>
      )}
      <div
        className={`h-2 w-full overflow-hidden rounded-full bg-sunk ${you ? "mt-2.5" : "mt-1.5"}`}
        role="progressbar"
        aria-valuemin={0}
        aria-valuemax={attempt?.testsTotal ?? 0}
        aria-valuenow={attempt?.testsPassed ?? 0}
        aria-label={`${name} tests passed`}
      >
        <div
          className={`h-full rounded-full ${ink} transition-[width] duration-500 ease-out`}
          style={{ width: `${filled}%` }}
        />
      </div>
    </div>
  );
}

export default function VersusBar({
  you,
  opponent,
  yourAttempt,
  theirAttempt,
  judging,
  centre,
}: {
  you: string;
  opponent: string;
  yourAttempt: Attempt | null;
  theirAttempt: Attempt | null;
  judging: boolean;
  centre?: string;
}) {
  return (
    <div className="px-3 pb-3 pt-3">
      <div className="mx-auto flex max-w-[58rem] items-stretch gap-3 sm:gap-4">
        <Row name={you} attempt={yourAttempt} ink="bg-p1" judging={judging} you />
        <span className="shrink-0 self-center font-display text-xs font-bold uppercase tracking-widest text-ink-faint">
          vs
        </span>
        <Row name={opponent} attempt={theirAttempt} ink="bg-p2" />
      </div>
    </div>
  );
}
