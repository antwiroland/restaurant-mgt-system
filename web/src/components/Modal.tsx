"use client";

import { useEffect, useRef } from "react";
import { createPortal } from "react-dom";
import { Icon } from "@/components/Icon";

type ModalProps = {
  open: boolean;
  title?: string;
  onClose: () => void;
  children: React.ReactNode;
  footer?: React.ReactNode;
  /** "wide" for dialogs with two columns (e.g. editing an order); defaults to the narrow dialog. */
  size?: "default" | "wide";
};

function focusableElements(container: HTMLElement): HTMLElement[] {
  return Array.from(
    container.querySelectorAll<HTMLElement>(
      "button, [href], input, select, textarea, [tabindex]:not([tabindex='-1'])",
    ),
  ).filter((el) => !el.hasAttribute("disabled") && !el.getAttribute("aria-hidden"));
}

export function Modal({ open, title, onClose, children, footer, size = "default" }: ModalProps) {
  const panelRef = useRef<HTMLDivElement>(null);
  // Latest onClose without re-running the open effect: callers often pass an inline function, and re-running would
  // move focus back to the first control on every re-render (e.g. while typing in the dialog).
  const onCloseRef = useRef(onClose);
  useEffect(() => { onCloseRef.current = onClose; }, [onClose]);

  useEffect(() => {
    if (!open) return;

    const previouslyFocused = document.activeElement as HTMLElement | null;
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";

    const firstFocusable = panelRef.current ? focusableElements(panelRef.current)[0] : null;
    firstFocusable?.focus();

    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") {
        onCloseRef.current();
        return;
      }
      if (event.key !== "Tab" || !panelRef.current) return;

      const focusables = focusableElements(panelRef.current);
      if (focusables.length === 0) return;

      const first = focusables[0];
      const last = focusables[focusables.length - 1];
      const active = document.activeElement as HTMLElement | null;

      if (event.shiftKey && active === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && active === last) {
        event.preventDefault();
        first.focus();
      }
    }

    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.body.style.overflow = previousOverflow;
      // Return focus to the control that opened the dialog.
      if (previouslyFocused && document.contains(previouslyFocused)) previouslyFocused.focus();
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  if (!open || typeof document === "undefined") return null;

  return createPortal(
    <div className="fixed inset-0 z-[var(--z-modal)] flex items-end justify-center sm:items-center">
      <button
        aria-label="Close modal"
        className="absolute inset-0 bg-overlay backdrop-blur-[3px]"
        onClick={onClose}
      />
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        className={`relative z-10 grid grid-cols-[minmax(0,1fr)] w-full max-h-[100dvh] gap-4 overflow-y-auto overflow-x-hidden rounded-t-[var(--radius-modal)] border border-line bg-surface p-5 shadow-xl
                   animate-[modalIn_var(--duration-base)_var(--ease-out)] sm:max-h-[85dvh] ${size === "wide" ? "sm:max-w-[880px]" : "sm:max-w-[520px]"} sm:rounded-[var(--radius-modal)] sm:p-6`}
      >
        {title ? (
          <div className="flex items-start justify-between gap-3">
            <h2 className="font-display text-xl font-bold text-ink">{title}</h2>
            <button type="button" className="btn btn-ghost btn-icon btn-sm -mr-2 -mt-1" onClick={onClose} aria-label="Close">
              <Icon name="close" />
            </button>
          </div>
        ) : null}
        <div>{children}</div>
        {footer ? <div className="-mx-5 -mb-5 flex flex-wrap justify-end gap-2 border-t border-line-subtle bg-ivory/70 px-5 py-4 sm:-mx-6 sm:-mb-6 sm:px-6">{footer}</div> : null}
      </div>
    </div>,
    document.body,
  );
}
