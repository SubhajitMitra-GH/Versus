"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { wsURL } from "./api";

/* The exact protocol duel-service speaks. Kept in one place so a server-side
   rename breaks the build here rather than silently doing nothing at runtime. */

export type Verdict =
  | "ACCEPTED"
  | "WRONG_ANSWER"
  | "COMPILE_ERROR"
  | "RUNTIME_ERROR"
  | "TIME_LIMIT_EXCEEDED";

export type Language = "PYTHON" | "JAVA" | "CPP";

export type Problem = {
  title: string;
  description: string;
  rating: number;
  tags: string[];
  timeLimitSeconds: number;
  memoryLimitKb: number;
  sourceUrl?: string;
  sourceOrigin?: string;
};

export type Example = { input: string; expectedOutput: string };

export type Attempt = {
  verdict: Verdict;
  testsPassed: number;
  testsTotal: number;
  failureMessage?: string | null;
  judgedInMs?: number;
};

export type Phase = "idle" | "connecting" | "lobby" | "queued" | "dueling" | "over";

export type Outcome = {
  won: boolean;
  winner: string;
  reason: string;
  durationMs: number;
};

export type LogLine = { side: "you" | "them" | "system"; text: string; at: number };

export type DuelState = {
  phase: Phase;
  you: string;
  rated: boolean;
  waiting: number;
  opponent: string;
  duelId: number | null;
  problem: Problem | null;
  examples: Example[];
  yourAttempt: Attempt | null;
  theirAttempt: Attempt | null;
  judging: boolean;
  outcome: Outcome | null;
  error: string;
  log: LogLine[];
};

const EMPTY: DuelState = {
  phase: "idle",
  you: "",
  rated: false,
  waiting: 0,
  opponent: "",
  duelId: null,
  problem: null,
  examples: [],
  yourAttempt: null,
  theirAttempt: null,
  judging: false,
  outcome: null,
  error: "",
  log: [],
};

type Identity = { token: string } | { guest: string };

export function useDuel() {
  const [state, setState] = useState<DuelState>(EMPTY);
  const socket = useRef<WebSocket | null>(null);
  const heartbeat = useRef<ReturnType<typeof setInterval> | null>(null);

  const push = useCallback((side: LogLine["side"], text: string) => {
    setState((s) => ({
      ...s,
      log: [...s.log.slice(-40), { side, text, at: Date.now() }],
    }));
  }, []);

  const connect = useCallback(
    (id: Identity) => {
      socket.current?.close();

      const query =
        "token" in id
          ? `?token=${encodeURIComponent(id.token)}`
          : `?player=${encodeURIComponent(id.guest)}`;

      setState({ ...EMPTY, phase: "connecting" });

      const ws = new WebSocket(wsURL(`/ws/duel${query}`));
      socket.current = ws;

      ws.onopen = () => {
        // A ping every 25s. Idle WebSockets get culled by proxies and load
        // balancers long before a slow player finishes reading a statement.
        heartbeat.current = setInterval(() => {
          if (ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ type: "PING" }));
          }
        }, 25_000);
      };

      ws.onmessage = (event) => {
        const m = JSON.parse(event.data as string);

        switch (m.type) {
          case "CONNECTED":
            setState((s) => ({
              ...s,
              phase: "lobby",
              you: m.player,
              rated: m.rated,
            }));
            break;

          case "QUEUED":
            setState((s) => ({ ...s, phase: "queued", waiting: m.waiting }));
            break;

          case "MATCH_FOUND":
            setState((s) => ({
              ...s,
              phase: "dueling",
              duelId: m.duelId,
              opponent: m.opponent,
              problem: m.problem,
              examples: m.examples ?? [],
              yourAttempt: null,
              theirAttempt: null,
              outcome: null,
              log: [
                {
                  side: "system",
                  text: `matched with ${m.opponent}`,
                  at: Date.now(),
                },
              ],
            }));
            break;

          case "JUDGING":
            setState((s) => ({ ...s, judging: true }));
            break;

          case "RESULT":
            setState((s) => ({
              ...s,
              judging: false,
              yourAttempt: {
                verdict: m.verdict,
                testsPassed: m.testsPassed,
                testsTotal: m.testsTotal,
                failureMessage: m.failureMessage,
                judgedInMs: m.judgedInMs,
              },
              log: [
                ...s.log.slice(-40),
                {
                  side: "you",
                  text: `${m.verdict} — ${m.testsPassed}/${m.testsTotal} tests`,
                  at: Date.now(),
                },
              ],
            }));
            break;

          case "OPPONENT_PROGRESS":
            setState((s) => ({
              ...s,
              theirAttempt: {
                verdict: m.verdict,
                testsPassed: m.testsPassed,
                testsTotal: m.testsTotal,
              },
              log: [
                ...s.log.slice(-40),
                {
                  side: "them",
                  text: `${m.verdict} — ${m.testsPassed}/${m.testsTotal} tests`,
                  at: Date.now(),
                },
              ],
            }));
            break;

          case "MATCH_OVER":
            setState((s) => ({
              ...s,
              phase: "over",
              judging: false,
              outcome: {
                won: m.won,
                winner: m.winner,
                reason: m.reason,
                durationMs: m.durationMs,
              },
            }));
            break;

          case "ERROR":
            setState((s) => ({ ...s, error: m.message, judging: false }));
            break;

          case "PONG":
            break;
        }
      };

      ws.onerror = () => {
        setState((s) => ({
          ...s,
          error: "Lost the connection to the duel server.",
        }));
      };

      ws.onclose = () => {
        if (heartbeat.current) clearInterval(heartbeat.current);
        setState((s) =>
          s.phase === "over" || s.phase === "idle"
            ? s
            : { ...s, phase: "idle", error: s.error || "Disconnected." },
        );
      };
    },
    [],
  );

  const join = useCallback(() => {
    socket.current?.send(JSON.stringify({ type: "JOIN" }));
  }, []);

  const submit = useCallback(
    (language: Language, sourceCode: string) => {
      socket.current?.send(
        JSON.stringify({ type: "SUBMIT", language, sourceCode }),
      );
    },
    [],
  );

  const disconnect = useCallback(() => {
    socket.current?.close();
    socket.current = null;
  }, []);

  useEffect(
    () => () => {
      if (heartbeat.current) clearInterval(heartbeat.current);
      socket.current?.close();
    },
    [],
  );

  return { state, connect, join, submit, disconnect, push };
}
