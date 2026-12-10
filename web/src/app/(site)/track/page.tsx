import type { Metadata } from "next";
import { TrackClient } from "./TrackClient";

export const metadata: Metadata = {
  title: "Track your order",
  description: "Follow your pickup or delivery order with its tracking code.",
  robots: { index: false },
};

export default function TrackPage() {
  return (
    <div className="site pb-24 pt-10 md:pt-14">
      <header className="max-w-2xl">
        <p className="eyebrow">Orders</p>
        <h1 className="heading-serif mt-3 text-5xl md:text-6xl">Track your order</h1>
        <p className="mt-4 text-lg text-ink-soft">Enter the tracking code from your order confirmation. No account needed.</p>
      </header>
      <div className="mt-10">
        <TrackClient />
      </div>
    </div>
  );
}
