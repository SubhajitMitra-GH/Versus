import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  // Emit a plain folder of HTML/CSS/JS. Every page here is a client component,
  // so there is nothing to render on a server — and a static bundle costs the
  // 2 GB app box no memory, which four JVMs and Postgres have already spent.
  output: "export",

  // Directory-per-route, so /signin becomes /signin/index.html. nginx can then
  // serve it with a plain try_files rule and no rewrite gymnastics.
  trailingSlash: true,

  // next/image's optimiser needs a running server; there is none in an export.
  images: { unoptimized: true },
};

export default nextConfig;
