import type { Metadata } from "next";
import { Poppins, Montserrat, Geist_Mono } from "next/font/google";
import "./globals.css";

const poppins = Poppins({
  variable: "--font-poppins",
  subsets: ["latin"],
  weight: ["300", "400", "500", "600", "700"],
});

const montserrat = Montserrat({
  variable: "--font-montserrat",
  subsets: ["latin"],
});

// Neither pinned face has a monospace companion, and code, test counts and
// timings all need one. Geist Mono stays for those only.
const geistMono = Geist_Mono({
  variable: "--font-geist-mono",
  subsets: ["latin"],
});

export const metadata: Metadata = {
  title: "Versus — 1v1 coding duels",
  description:
    "Two players, one problem, same instant. First correct solution wins.",
};

export default function RootLayout({
  children,
}: Readonly<{ children: React.ReactNode }>) {
  return (
    // The font variables must live on <html>, not <body>: @theme declares
    // --font-display: var(--font-shoulders) on :root, and a var() inside a
    // custom property resolves where it is DECLARED. On <body> they are out of
    // scope there, the declaration collapses, and every face silently falls
    // back to the browser default serif.
    <html
      lang="en"
      className={`${poppins.variable} ${montserrat.variable} ${geistMono.variable}`}
    >
      <body>
        {/* Design notes, emitted as a real HTML comment so they survive the
            production build and can be audited from the served page. */}
        <div
          hidden
          dangerouslySetInnerHTML={{
            __html: `<!--
  VERSUS - design notes

  THESIS: Your opponent sits behind frosted glass. You read their shape - bar,
    test count, verdict - and never their code. The blur is the product's core
    rule made visual, not a texture. Your own side is always perfectly sharp,
    and that asymmetry is the whole design.

  PALETTE: Near-white ground (#f6f7fb) under a fixed three-field colour wash
    (indigo / coral / sky at low opacity) that exists so glass has something
    real to pick up. You are indigo #4f46e5 and sharp; your opponent is coral
    #f4704f and frosted. Verdicts #16a34a / #dc2626 / #d97706 always carry
    their word beside them.

  SURFACES: two only. .glass is a surface you read through. .frosted is one you
    deliberately cannot resolve. A panel gets blur only when hiding something
    is the point; decorative blur is a bug here.

  TYPE: Montserrat for headings (tracked tight, it runs wide at display size),
    Poppins for body and interface, Geist Mono for code, counts and timings.

  MOTION: One authored arrival - panels settle and the demo bars run at the
    pace a real duel does. The duel screen itself holds still.

  LIGHT: chosen because the brief pinned white, and the glass reads only
    against a light wash.
-->`,
          }}
        />
        {children}
      </body>
    </html>
  );
}
