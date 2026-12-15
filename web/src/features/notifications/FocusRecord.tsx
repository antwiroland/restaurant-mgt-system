"use client";

import { usePathname, useSearchParams } from "next/navigation";
import { useEffect } from "react";

const WAIT_MS = 10_000;

export function findRecord(id: string, root: ParentNode = document): HTMLElement | null {
  const escaped = typeof CSS !== "undefined" && CSS.escape ? CSS.escape(id) : id.replace(/"/g, '\\"');
  return root.querySelector<HTMLElement>(`[data-record-id="${escaped}"]`);
}

/**
 * Links from notifications carry {@code ?focus=<record id>}. Once the page has rendered that record (an element with
 * {@code data-record-id}), it is scrolled into view and outlined. Pages load their data after mounting, so this
 * waits for the element to appear, for up to ten seconds. A record the person may not see never renders, and the
 * page's own access check is what they get.
 */
export function FocusRecord() {
  const params = useSearchParams();
  const pathname = usePathname();
  const focus = params.get("focus");

  useEffect(() => {
    if (!focus) return;
    let done = false;
    const highlight = (el: HTMLElement) => {
      done = true;
      el.scrollIntoView({ block: "center", behavior: "smooth" });
      el.classList.remove("record-focus");
      void el.offsetWidth; // restart the animation when the same record is focused again
      el.classList.add("record-focus");
      if (el.tagName === "DETAILS") (el as HTMLDetailsElement).open = true;
    };
    const now = findRecord(focus);
    if (now) {
      highlight(now);
      return;
    }
    const observer = new MutationObserver(() => {
      if (done) return;
      const el = findRecord(focus);
      if (el) {
        observer.disconnect();
        highlight(el);
      }
    });
    observer.observe(document.body, { childList: true, subtree: true });
    const stop = window.setTimeout(() => observer.disconnect(), WAIT_MS);
    return () => {
      observer.disconnect();
      window.clearTimeout(stop);
    };
  }, [focus, pathname]);

  return null;
}
