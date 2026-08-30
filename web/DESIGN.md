# Versus — design system

Recorded from the built frontend in `web/`. Product truth lives in
`../PRODUCT.md`; this file only describes how it looks and behaves.

## Thesis

**Your opponent sits behind frosted glass.** You read their shape — bar, test
count, verdict — and never their code. The blur is the product's central rule
made visual, not a texture. Your own side is always perfectly sharp, and that
asymmetry is the design.

The consequence, which is also the rule for anything added later: **a surface
gets blur only when hiding something is the point.** Decorative blur is a bug
in this system.

## Colour

Defined as Tailwind v4 `@theme` tokens in `app/globals.css`.

| Token | Value | Use |
|---|---|---|
| `page` | `#f6f7fb` | Base, under the wash |
| `card` | `#ffffff` | Opaque surfaces — anything carrying code |
| `sunk` | `#eef0f7` | Track and inset fills |
| `line` / `line-strong` | `#e4e7f0` / `#ccd2e2` | The only two border weights |
| `ink` / `ink-dim` / `ink-faint` | `#14161f` / `#565d72` / `#767d92` | All ≥4.5:1 on `page` and on white glass |
| `accent` / `accent-deep` / `accent-wash` | `#4f46e5` / `#3f37c9` / `#eef0ff` | One accent carries the product |
| `p1` | `#4f46e5` | You. Always sharp |
| `p2` | `#f4704f` | Your opponent. Always frosted |
| `accept` / `reject` / `wait` | `#16a34a` / `#dc2626` / `#d97706` | Verdicts |

**Verdict colour never travels alone.** Every use is accompanied by the word
("Accepted", "Wrong answer"), because the verdict is the single most important
signal on the screen and must not depend on colour vision.

The **wash** lives on `html`, not on a child element — a fixed child with
`z-index: -1` paints behind `body`'s own background and is invisible. Four soft
radial fields (indigo, coral, sky, violet) give every frosted surface something
real to pick up. Without it the glass is just grey panels.

## Surfaces

Two classes, and only two:

- **`.glass`** — 72% white, `blur(20px) saturate(150%)`. A surface you read
  *through*. Headers, panels, the console, the outcome dialog.
- **`.frosted`** — 55% white, `blur(28px) saturate(140%)`. A surface you
  deliberately cannot resolve. The opponent, and nothing else.

Both degrade to near-opaque white under `@supports not (backdrop-filter)`.

Anything carrying code sits on solid `card`, never on glass — syntax colour on
a gradient is unreadable.

## Type

- **Montserrat** — headings only, applied via the `h1,h2,h3` rule. Tracked to
  `-0.025em`; it runs wide and falls apart at display size without it.
- **Poppins** — body and interface.
- **Geist Mono** — code, test counts, timings, durations. Neither pinned face
  has a mono companion.

Problem statements cap at 68ch. Codeforces ships statements as one plain-text
blob with bare `Input` / `Output` / `Examples` lines; `<Statement>` in
`app/duel/page.tsx` promotes exactly those lines to headings so a player can
find the input format without reading the whole problem.

## Motion

One authored arrival on the landing page: panels settle, and the two demo bars
run at the pace a duel actually resolves at, so the first thing a visitor sees
the product do is the mechanic. `expo.out` throughout — fast arrival, dead stop.

**The duel screen holds still.** The only movement during a duel is a bar
growing and a spinner on a real wait. Nothing decorative moves while someone is
trying to think.

## States

Every interactive element carries hover, disabled, loading and error. Fields
show focus as an accent border plus a 4px `accent-wash` ring, with the global
`:focus-visible` outline suppressed so it does not read as a third ring.

Empty states are explicit: "No submission" rather than `0/0`, because a zeroed
counter reads as broken rather than pending — the total is genuinely unknown
until the first verdict returns.

## Layout

Floating rounded panels over the wash, `rounded-2xl`/`3xl`, gap-3 gutters. The
duel is a two-pane grid (`32rem` statement / editor) that collapses to a
segmented tab switch below `lg`.

## Verification

`shots/capture.mjs` drives two Playwright browsers through a real duel — both
queue, match, submit, and receive a live Judge0 verdict — then captures desktop
(1440×900) and mobile (390×844), asserting no console errors and no horizontal
overflow. Run it with the dev server up: `node shots/capture.mjs`.
