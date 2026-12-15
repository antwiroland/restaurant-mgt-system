import type { Metadata } from "next";
import { ReserveClient } from "../ReserveClient";

export const metadata: Metadata = {
  title: "Manage your reservation",
  description: "View or cancel a reservation with your reservation code.",
  robots: { index: false },
};

/** Linked from the booking SMS: opens straight on "Manage booking". */
export default function ManageReservationPage() {
  return (
    <div className="site pb-24 pt-10 md:pt-14">
      <header className="max-w-2xl">
        <p className="eyebrow">Reservations</p>
        <h1 className="heading-serif mt-3 text-5xl md:text-6xl">Manage your booking</h1>
        <p className="mt-4 text-lg text-ink-soft">Enter your reservation code to view the details or cancel.</p>
      </header>
      <div className="mt-10">
        <ReserveClient initialTab="manage" />
      </div>
    </div>
  );
}
