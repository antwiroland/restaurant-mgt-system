"use client";

import { Client } from "@stomp/stompjs";
import Link from "next/link";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useParams } from "next/navigation";
import { DiningCoursesPanel } from "@/components/DiningCoursesPanel";
import { GuestOrderActions } from "@/components/GuestOrderActions";
import { SEND_NOW, effectiveCourseId, groupByCourse, hasCourseLines, orderedCourses } from "@/features/dining/dining";
import { GuestRatePrompt } from "@/components/GuestRatePrompt";
import { rememberOrder } from "@/features/orders/guestOrders";
import { Skeleton } from "@/components/Skeleton";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { BrandMark } from "@/components/NavSidebar";
import { FoodImage } from "@/components/site/FoodImage";
import { formatMoney } from "@/lib/brand";
import { useBrand } from "@/components/BrandProvider";
import { TableServiceButtons } from "@/components/TableServiceButtons";
import { Spinner } from "@/components/Spinner";
import { isValidGuestPhone, loadGuestContact, saveGuestContact, type GuestContact } from "@/features/orders/guestContact";
import { clearTableAccess, loadTableAccess, tableAccessErrorMessage } from "@/features/tables/tableAccess";
import { TableAccessGate } from "@/components/TableAccessGate";
import {
  createPublicDineInOrder,
  getMenuItemModifiers,
  getPublicMenuItems,
  getPublicTableTracking,
  getTableScan,
  type MenuItemRecord,
  type MenuModifierGroupRecord,
  type PublicOrderTrackingRecord,
  type TableScanRecord,
  linkTableSession,
  submitPublicDining,
  verifyTableAccess,
  type DiningCourseRecord,
  type PublicDiningRecord,
} from "@/lib/apiClient";

type CartLine = {
  key: string;
  item: MenuItemRecord;
  quantity: number;
  unitPrice: number;
  modifierOptionIds: string[];
  modifierSummary: string[];
  /** Course dining: the course this dish waits for; empty sends it to the kitchen now. */
  courseId?: string;
};

type SelectionByGroup = Record<string, string[]>;


function toCurrencyValue(value: string): number {
  const parsed = Number.parseFloat(value);
  return Number.isFinite(parsed) ? parsed : 0;
}

function buildInitialSelection(groups: MenuModifierGroupRecord[]): SelectionByGroup {
  const initial: SelectionByGroup = {};
  for (const group of groups) {
    if (group.required && group.options.length > 0) {
      if (group.selectionType === "SINGLE") {
        initial[group.id] = [group.options[0].id];
      } else {
        const min = Math.max(group.minSelect ?? 1, 1);
        initial[group.id] = group.options.slice(0, min).map((option) => option.id);
      }
    } else {
      initial[group.id] = [];
    }
  }
  return initial;
}

/** A 403 within this long of obtaining access means the server refused a fresh token, not that the visit ended. */
const FRESH_ACCESS_MS = 15_000;

export default function GuestScanMenuPage() {
  const brand = useBrand();
  const params = useParams<{ token: string }>();
  const [token, setToken] = useState("");
  const [table, setTable] = useState<TableScanRecord | null>(null);
  const [menu, setMenu] = useState<MenuItemRecord[]>([]);
  const [activeCategory, setActiveCategory] = useState("ALL");
  const [modifiersByItemId, setModifiersByItemId] = useState<Record<string, MenuModifierGroupRecord[]>>({});
  const [selectionByItemId, setSelectionByItemId] = useState<Record<string, SelectionByGroup>>({});
  const [cart, setCart] = useState<CartLine[]>([]);
  const [trackedOrders, setTrackedOrders] = useState<PublicOrderTrackingRecord[]>([]);
  const [guest, setGuest] = useState<GuestContact | null>(null);
  const [guestChecked, setGuestChecked] = useState(false);
  const [editingGuest, setEditingGuest] = useState(false);
  const [guestNameInput, setGuestNameInput] = useState("");
  const [guestPhoneInput, setGuestPhoneInput] = useState("");
  const [guestPhoneError, setGuestPhoneError] = useState("");
  const [notes, setNotes] = useState("");
  const [loading, setLoading] = useState(true);
  const [placing, setPlacing] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [realtimeConnected, setRealtimeConnected] = useState(false);
  const [liveTick, setLiveTick] = useState(0);
  const checkoutRef = useRef<HTMLDivElement | null>(null);
  const [sheetItemId, setSheetItemId] = useState<string | null>(null);
  const [cartOpen, setCartOpen] = useState(false);
  const [justAdded, setJustAdded] = useState(0);
  const [courses, setCourses] = useState<DiningCourseRecord[]>([]);
  const [diningRefresh, setDiningRefresh] = useState(0);
  const [sessionRef, setSessionRef] = useState<string | undefined>(undefined);
  /**
   * Whether this device may see the table: "checking" until known; "verify" when another party is at the table and
   * the guest must enter the phone number on its orders; "denied" after a number that does not match; "open" once
   * the server has issued an access token (or the table is free and the guest is about to enter their number).
   */
  const [gate, setGate] = useState<"checking" | "verify" | "denied" | "open">("checking");
  const [gateCheck, setGateCheck] = useState(0);
  const [guestSubmitting, setGuestSubmitting] = useState(false);
  const guestSubmitRef = useRef(false);
  /**
   * Verification without a click (a returning guest at a free table) happens at most once per page: if the server
   * turns the fresh access down, the guest is asked again instead of the page verifying in a loop.
   */
  const autoVerifyUsed = useRef(false);
  /** When this page last obtained an access token; a 403 right after it is not "access lost". */
  const lastVerifiedAt = useRef(0);
  const recheckInFlight = useRef(false);
  const [accessProblem, setAccessProblem] = useState("");

  // A returning guest on this device skips the phone step.
  useEffect(() => {
    const saved = loadGuestContact();
    setGuest(saved);
    if (saved) {
      setGuestNameInput(saved.name);
      setGuestPhoneInput(saved.phone);
    }
    setGuestChecked(true);
  }, []);

  async function submitGuest(event: React.FormEvent) {
    event.preventDefault();
    // One submission at a time: a double click or Enter pressed twice must not send a second check.
    if (guestSubmitRef.current) return;
    if (!isValidGuestPhone(guestPhoneInput)) {
      setGuestPhoneError("Enter your phone number, e.g. 024 123 4567");
      return;
    }
    const contact = { name: guestNameInput.trim(), phone: guestPhoneInput.trim() };
    if (contact.phone !== guest?.phone || !loadTableAccess(token)) {
      // The server checks the number against the table (and starts a new session if the table is free).
      guestSubmitRef.current = true;
      setGuestSubmitting(true);
      try {
        await verifyTableAccess(token, contact.phone);
        lastVerifiedAt.current = Date.now();
      } catch (err) {
        const status = (err as { status?: number }).status;
        if (status === 403 && guest && editingGuest) {
          setGuestPhoneError("Order with the phone number you entered for this table.");
        } else if (status === 403) {
          setGate("denied");
        } else {
          // the number stays in the field; the guest retries when they choose to
          setGuestPhoneError(tableAccessErrorMessage(err));
        }
        return;
      } finally {
        guestSubmitRef.current = false;
        setGuestSubmitting(false);
      }
    }
    saveGuestContact(contact);
    setGuest(contact);
    setGuestPhoneError("");
    setEditingGuest(false);
    setGateCheck((value) => value + 1); // load the table now that this device has access
  }

  useEffect(() => {
    if (!params?.token) {
      setError("Invalid table QR link");
      return;
    }
    setToken(params.token);
  }, [params]);

  useEffect(() => {
    if (!token) return;
    // Register this browser as an ordering session at the table (best effort).
    let sessionId = window.localStorage.getItem("rm-table-session-id");
    if (!sessionId) {
      sessionId = window.crypto?.randomUUID?.() ?? `web-${Date.now()}-${Math.random().toString(36).slice(2)}`;
      window.localStorage.setItem("rm-table-session-id", sessionId);
    }
    setSessionRef(sessionId);
    void linkTableSession(token, sessionId).catch(() => undefined);
  }, [token]);

  useEffect(() => {
    if (!token) return;
    setLoading(true);
    Promise.all([getTableScan(token), getPublicMenuItems()])
      .then(async ([tableResponse, menuResponse]) => {
        const availableMenu = menuResponse.filter((item) => item.available);
        setTable(tableResponse);
        setMenu(availableMenu);

        const modifierEntries = await Promise.all(
          availableMenu.map(async (item) => {
            const groups = await getMenuItemModifiers(item.id);
            return [item.id, groups] as const;
          }),
        );

        const modifierMap = Object.fromEntries(modifierEntries);
        setModifiersByItemId(modifierMap);
        setSelectionByItemId((previous) => {
          const next: Record<string, SelectionByGroup> = { ...previous };
          for (const [itemId, groups] of modifierEntries) {
            if (!next[itemId]) {
              next[itemId] = buildInitialSelection(groups);
            }
          }
          return next;
        });
      })
      .catch((err) => setError(err instanceof Error ? err.message : "Could not load table menu"))
      .finally(() => setLoading(false));
  }, [token]);

  // Decide whether this device may see the table before anything about its orders is loaded.
  useEffect(() => {
    if (!token || !table || !guestChecked || gate !== "checking") return;
    let cancelled = false;
    void (async () => {
      if (loadTableAccess(token)) {
        try {
          await getPublicTableTracking(token); // the server still accepts this device's access
          if (!cancelled) setGate("open");
          return;
        } catch (err) {
          if ((err as { status?: number }).status !== 403) {
            if (!cancelled) setGate("open");
            return;
          }
          clearTableAccess(token); // ended or expired: check again
        }
      }
      if (table.requiresVerification) {
        if (!cancelled) setGate("verify");
        return;
      }
      // A free table: the guest's phone number starts a new session (asked for below if not known yet).
      if (guest) {
        if (autoVerifyUsed.current) {
          // Already tried once without a click on this page: let the guest press Continue themselves.
          if (!cancelled) setGate("verify");
          return;
        }
        autoVerifyUsed.current = true;
        try {
          await verifyTableAccess(token, guest.phone);
          lastVerifiedAt.current = Date.now();
        } catch (err) {
          if (cancelled) return;
          const status = (err as { status?: number }).status;
          if (status === 403) {
            setGate("verify"); // someone sat down in the meantime
            return;
          }
          // Network trouble or too many attempts: ask the guest instead of checking again by ourselves.
          setAccessProblem(tableAccessErrorMessage(err));
          setGate("verify");
          return;
        }
      }
      if (!cancelled) setGate("open");
    })();
    return () => {
      cancelled = true;
    };
  }, [token, table, guestChecked, guest, gate]);

  // Access lost while the page is open (the session ended and another party sat down): scan the table again.
  const recheckAccess = useCallback(() => {
    if (!token || recheckInFlight.current) return;
    if (Date.now() - lastVerifiedAt.current < FRESH_ACCESS_MS) {
      // The server refused a token it issued moments ago: checking again would only repeat that. Stop and say so.
      setAccessProblem("We couldn't open this table. Check your connection, then tap Continue to try again.");
      clearTableAccess(token);
      setGate("verify");
      return;
    }
    recheckInFlight.current = true;
    clearTableAccess(token);
    getTableScan(token)
      .then((next) => {
        setTrackedOrders([]);
        setTable(next);
        setGate("checking");
        setGateCheck((value) => value + 1);
      })
      .catch(() => {})
      .finally(() => {
        recheckInFlight.current = false;
      });
  }, [token]);

  const refreshTracking = useCallback(() => {
    if (!token || !loadTableAccess(token)) return; // nothing to show until the guest has entered their number
    getPublicTableTracking(token)
      .then(setTrackedOrders)
      .catch((err) => {
        if ((err as { status?: number }).status === 403) recheckAccess();
      });
  }, [token, recheckAccess]);

  useEffect(() => {
    if (gate !== "open") return;
    refreshTracking();
  }, [gate, refreshTracking, gateCheck]);

  useEffect(() => {
    if (!token || gate !== "open") return;
    const wsUrl = process.env.NEXT_PUBLIC_BACKEND_WS_URL ?? "ws://localhost:8080/ws";
    const client = new Client({
      brokerURL: wsUrl,
      reconnectDelay: 5000,
      onConnect: () => {
        setRealtimeConnected(true);
        client.subscribe(`/topic/public.tables.${token}.orders`, () => {
          refreshTracking();
          setLiveTick((tick) => tick + 1);
        });
      },
      onWebSocketClose: () => setRealtimeConnected(false),
      onStompError: () => setRealtimeConnected(false),
    });
    client.activate();
    return () => {
      setRealtimeConnected(false);
      client.deactivate();
    };
  }, [token, gate, refreshTracking]);

  const categories = useMemo(() => {
    const names = Array.from(new Set(menu.map((item) => item.categoryName))).sort((a, b) => a.localeCompare(b));
    return ["ALL", ...names];
  }, [menu]);

  useEffect(() => {
    if (!categories.includes(activeCategory)) {
      setActiveCategory(categories[0] ?? "ALL");
    }
  }, [categories, activeCategory]);

  const filteredMenu = useMemo(() => {
    if (activeCategory === "ALL") return menu;
    return menu.filter((item) => item.categoryName === activeCategory);
  }, [menu, activeCategory]);

  const total = useMemo(
    () => cart.reduce((sum, line) => sum + line.unitPrice * line.quantity, 0),
    [cart],
  );

  const cartItemsCount = useMemo(
    () => cart.reduce((sum, line) => sum + line.quantity, 0),
    [cart],
  );

  function setSingleSelection(itemId: string, groupId: string, optionId: string) {
    setSelectionByItemId((previous) => ({
      ...previous,
      [itemId]: {
        ...(previous[itemId] ?? {}),
        [groupId]: optionId ? [optionId] : [],
      },
    }));
  }

  function toggleMultiSelection(itemId: string, group: MenuModifierGroupRecord, optionId: string) {
    setSelectionByItemId((previous) => {
      const selected = previous[itemId]?.[group.id] ?? [];
      const exists = selected.includes(optionId);
      const nextSelected = exists ? selected.filter((id) => id !== optionId) : [...selected, optionId];
      if (!exists && group.maxSelect != null && nextSelected.length > group.maxSelect) {
        setError(`Only ${group.maxSelect} option(s) allowed for ${group.name}.`);
        return previous;
      }

      return {
        ...previous,
        [itemId]: {
          ...(previous[itemId] ?? {}),
          [group.id]: nextSelected,
        },
      };
    });
  }

  function resolveSelection(item: MenuItemRecord): {
    key: string;
    modifierOptionIds: string[];
    modifierSummary: string[];
    unitPrice: number;
  } {
    const groups = modifiersByItemId[item.id] ?? [];
    const selectedByGroup = selectionByItemId[item.id] ?? {};

    const optionIds: string[] = [];
    const summary: string[] = [];
    let modifierDelta = 0;

    for (const group of groups) {
      const selectedIds = selectedByGroup[group.id] ?? [];
      const min = group.minSelect ?? (group.required ? 1 : 0);
      const max = group.maxSelect;

      if (group.required && selectedIds.length === 0) {
        throw new Error(`Please choose ${group.name}.`);
      }
      if (selectedIds.length < min) {
        throw new Error(`Choose at least ${min} option(s) for ${group.name}.`);
      }
      if (max != null && selectedIds.length > max) {
        throw new Error(`Choose at most ${max} option(s) for ${group.name}.`);
      }
      if (group.selectionType === "SINGLE" && selectedIds.length > 1) {
        throw new Error(`Only one option is allowed for ${group.name}.`);
      }

      for (const optionId of selectedIds) {
        const option = group.options.find((candidate) => candidate.id === optionId);
        if (!option) continue;
        optionIds.push(option.id);
        summary.push(`${group.name}: ${option.name}`);
        modifierDelta += toCurrencyValue(option.priceDelta);
      }
    }

    const sortedOptionIds = [...optionIds].sort();
    const key = `${item.id}:${sortedOptionIds.join(",") || "base"}`;

    return {
      key,
      modifierOptionIds: sortedOptionIds,
      modifierSummary: summary,
      unitPrice: toCurrencyValue(item.price) + modifierDelta,
    };
  }

  function addConfiguredItem(item: MenuItemRecord): boolean {
    try {
      setError("");
      const resolved = resolveSelection(item);
      setCart((previous) => {
        const existing = previous.find((line) => line.key === resolved.key);
        if (existing) {
          return previous.map((line) => (line.key === resolved.key ? { ...line, quantity: line.quantity + 1 } : line));
        }
        return [...previous, {
          key: resolved.key,
          item,
          quantity: 1,
          unitPrice: resolved.unitPrice,
          modifierOptionIds: resolved.modifierOptionIds,
          modifierSummary: resolved.modifierSummary,
        }];
      });
      setJustAdded((value) => value + 1);
      return true;
    } catch (err) {
      setError(err instanceof Error ? err.message : "Modifier selection is invalid");
      return false;
    }
  }

  const onDiningLoaded = useCallback((dining: PublicDiningRecord) => setCourses(orderedCourses(dining.courses)), []);
  const usesCourses = hasCourseLines(cart.map((line) => ({ courseId: line.courseId, beverage: line.item.beverage })));

  function setLineCourse(lineKey: string, courseId: string) {
    setCart((previous) => previous.map((line) => (line.key === lineKey ? { ...line, courseId: courseId || undefined } : line)));
  }

  function updateQuantity(lineKey: string, delta: number) {
    setCart((previous) => {
      const existing = previous.find((line) => line.key === lineKey);
      if (!existing) return previous;
      const nextQty = existing.quantity + delta;
      if (nextQty <= 0) return previous.filter((line) => line.key !== lineKey);
      return previous.map((line) => (line.key === lineKey ? { ...line, quantity: nextQty } : line));
    });
  }

  async function placeOrder() {
    if (cart.length === 0 || !token) return;
    if (!guest) {
      setCartOpen(false);
      setEditingGuest(true);
      return;
    }
    setPlacing(true);
    setError("");
    try {
      if (usesCourses) {
        // Course dining: dishes for now go to the kitchen straight away, the rest wait for their course.
        await submitPublicDining(token, {
          notes: notes.trim() || undefined,
          guestName: guest.name || undefined,
          guestPhone: guest.phone,
          sessionRef,
          items: cart.map((line) => ({
            menuItemId: line.item.id,
            quantity: line.quantity,
            modifierOptionIds: line.modifierOptionIds.length > 0 ? line.modifierOptionIds : undefined,
            courseId: effectiveCourseId(line.courseId, line.item.beverage),
          })),
        });
        setCart([]);
        setNotes("");
        setMessage("Your order is in. Anything for now is on its way; tap “Request next course” when you're ready for the next one.");
        setCartOpen(false);
        setDiningRefresh((value) => value + 1);
        window.scrollTo({ top: 0, behavior: "smooth" });
        refreshTracking();
        return;
      }
      const order = await createPublicDineInOrder({
        tableToken: token,
        notes: notes.trim() || undefined,
        guestName: guest.name || undefined,
        guestPhone: guest.phone,
        items: cart.map((line) => ({
          menuItemId: line.item.id,
          quantity: line.quantity,
          modifierOptionIds: line.modifierOptionIds.length > 0 ? line.modifierOptionIds : undefined,
        })),
      });
      rememberOrder(token, order.id); // lets this phone (only) rate it later, after the table has moved on
      setCart([]);
      setNotes("");
      setMessage(`Order #${order.id.slice(0, 8).toUpperCase()} is on its way to the kitchen.`);
      setCartOpen(false);
      window.scrollTo({ top: 0, behavior: "smooth" });
      refreshTracking();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not place order");
    } finally {
      setPlacing(false);
    }
  }

  const STEPS: Array<{ label: string; statuses: PublicOrderTrackingRecord["status"][] }> = [
    { label: "Received", statuses: ["PENDING"] },
    { label: "Accepted", statuses: ["CONFIRMED"] },
    { label: "Cooking", statuses: ["PREPARING"] },
    { label: "Ready", statuses: ["READY", "OUT_FOR_DELIVERY"] },
    { label: "Served", statuses: ["COMPLETED", "DELIVERED"] },
  ];
  const stepIndex = (status: PublicOrderTrackingRecord["status"]) => STEPS.findIndex((step) => step.statuses.includes(status));
  const sheetItem = sheetItemId ? menu.find((item) => item.id === sheetItemId) ?? null : null;
  const qtyByItem = cart.reduce<Record<string, number>>((acc, line) => ({ ...acc, [line.item.id]: (acc[line.item.id] ?? 0) + line.quantity }), {});
  const recentOrders = trackedOrders.slice().sort((a, b) => b.createdAt.localeCompare(a.createdAt)).slice(0, 4);

  function quickAdd(item: MenuItemRecord) {
    if ((modifiersByItemId[item.id] ?? []).length > 0) {
      setError("");
      setSheetItemId(item.id);
      return;
    }
    addConfiguredItem(item);
  }

  if (token && table && (gate === "verify" || gate === "denied")) {
    return (
      <TableAccessGate
        tableToken={token}
        tableNumber={table.tableNumber}
        occupied={table.requiresVerification !== false}
        initialError={accessProblem}
        initiallyDenied={gate === "denied"}
        initialPhone={gate === "denied" ? "" : guest?.phone ?? ""}
        onVerified={(phone) => {
          lastVerifiedAt.current = Date.now();
          setAccessProblem("");
          const contact = { name: guest?.name ?? "", phone };
          saveGuestContact(contact);
          setGuest(contact);
          setGuestPhoneInput(phone);
          setEditingGuest(false);
          setGate("open");
          setGateCheck((value) => value + 1);
        }}
      />
    );
  }
  const opened = gate === "open";
  // the table's live panels need the access token, which a free table issues once the guest gives their number
  const tableShown = opened && !!guest;

  return (
    <main className="min-h-dvh bg-ivory pb-32">
      {/* Header */}
      <header className="bg-espresso text-espresso-ink">
        <div className="mx-auto flex max-w-3xl items-center justify-between gap-3 px-4 pb-6 pt-5">
          <div className="flex items-center gap-3">
            <BrandMark size={40} />
            <div>
              <p className="font-serif text-lg font-semibold leading-tight">{brand.name}</p>
              <p className="text-xs text-espresso-soft">Order from your table</p>
            </div>
          </div>
          <div className="rounded-xl bg-espresso-raised px-3.5 py-2 text-center">
            <p className="text-[10px] font-bold uppercase tracking-[0.16em] text-espresso-soft">Table</p>
            <p className="font-display text-2xl font-extrabold leading-none text-gold">{table?.tableNumber ?? "–"}</p>
          </div>
        </div>
      </header>

      <div className="mx-auto max-w-3xl px-4">
        {/* Status messages + live orders */}
        <div className="-mt-3 grid gap-3">
          {token && table && tableShown ? <TableServiceButtons token={token} /> : null}
          {error ? (
            <p className="alert alert-danger shadow-sm" role="alert"><Icon name="alert" size={18} className="mt-0.5 shrink-0" />{error}</p>
          ) : null}
          {message ? (
            <p className="alert alert-success shadow-sm" role="status"><Icon name="checkCircle" size={18} className="mt-0.5 shrink-0" />{message}</p>
          ) : null}

          {token && table && tableShown ? <DiningCoursesPanel token={token} refreshKey={diningRefresh + liveTick} sessionRef={sessionRef} onLoaded={onDiningLoaded} /> : null}
          {token && tableShown ? <GuestRatePrompt tableToken={token} shownOrderIds={trackedOrders.map((o) => o.orderId)} refreshKey={liveTick} /> : null}

          {recentOrders.length > 0 ? (
            <section className="rounded-2xl border border-line bg-surface p-4 shadow-sm" aria-labelledby="your-orders">
              <div className="flex items-center justify-between gap-3">
                <h2 id="your-orders" className="font-display font-bold">Your table&apos;s orders</h2>
                <span className="flex items-center gap-1.5 text-xs font-semibold text-ink-soft">
                  <span className={`h-2 w-2 rounded-full ${realtimeConnected ? "bg-success" : "animate-pulse bg-warning"}`} aria-hidden="true" />
                  {realtimeConnected ? "Live" : "Reconnecting"}
                </span>
              </div>
              <ul className="mt-3 grid gap-4">
                {recentOrders.map((order) => {
                  const current = stepIndex(order.status);
                  const cancelled = order.status === "CANCELLED" || order.status === "VOIDED";
                  return (
                    <li key={order.orderId}>
                      <div className="flex items-center justify-between text-sm">
                        <span className="font-mono font-semibold">#{order.orderId.slice(0, 8).toUpperCase()}</span>
                        <span className="text-xs text-ink-muted">
                          {cancelled ? "Cancelled" : STEPS[current]?.label ?? order.status} · {new Date(order.updatedAt).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}
                        </span>
                      </div>
                      {cancelled ? (
                        <p className="mt-1 text-xs text-danger-on">{order.cancelReason ?? "This order was cancelled. Please ask our team."}</p>
                      ) : (
                        <ol className="mt-2 grid grid-cols-5 gap-1" aria-label={`Order progress: ${STEPS[current]?.label ?? order.status}`}>
                          {STEPS.map((step, index) => (
                            <li key={step.label} className="grid gap-1">
                              <span className={`h-1.5 rounded-full ${index <= current ? "bg-brand" : "bg-muted"} ${index === current ? "animate-pulse" : ""}`} />
                              <span className={`text-[10px] font-semibold ${index <= current ? "text-ink" : "text-ink-muted"}`}>{step.label}</span>
                            </li>
                          ))}
                        </ol>
                      )}
                      <GuestOrderActions tableToken={token} order={order} refreshKey={liveTick} guestPhone={guest?.phone} />
                    </li>
                  );
                })}
              </ul>
              <Link className="btn btn-secondary btn-sm mt-4 w-full" href={`/bill/${token}`}>
                <Icon name="receipt" size={16} /> View running bill
              </Link>
            </section>
          ) : null}
        </div>

        {!opened ? (
          <div className="mt-6 grid gap-3" aria-busy="true">
            <Skeleton className="h-10 w-full" />
            <Skeleton className="h-28 w-full" />
          </div>
        ) : null}

        {opened && guestChecked && (!guest || editingGuest) ? (
          <form className="mt-5 grid gap-4 rounded-2xl border border-line bg-surface p-5 shadow-sm" onSubmit={submitGuest} aria-labelledby="guest-title">
            <div>
              <h1 id="guest-title" className="font-display text-xl font-extrabold">{guest ? "Your details" : `Welcome${table ? ` to table ${table.tableNumber}` : ""}`}</h1>
              <p className="mt-1 text-sm text-ink-soft">
                Enter your phone number to see the menu and order. No app or account needed. We use it to reach you about
                your order and as your Mobile Money number when you pay.
              </p>
            </div>
            <label className="field">
              <span className="field-label">Phone number</span>
              <input className="input" type="tel" inputMode="tel" autoComplete="tel" required placeholder="024 123 4567"
                value={guestPhoneInput} aria-invalid={guestPhoneError ? true : undefined} aria-describedby={guestPhoneError ? "guest-phone-error" : undefined}
                onChange={(e) => { setGuestPhoneInput(e.target.value); setGuestPhoneError(""); }} />
              {guestPhoneError ? <span id="guest-phone-error" className="field-error" role="alert">{guestPhoneError}</span> : null}
            </label>
            <label className="field">
              <span className="field-label">Name <span className="font-normal text-ink-muted">(optional)</span></span>
              <input className="input" autoComplete="given-name" value={guestNameInput} onChange={(e) => setGuestNameInput(e.target.value)} />
            </label>
            <div className="flex gap-2">
              {guest ? <button type="button" className="btn btn-secondary btn-lg" disabled={guestSubmitting} onClick={() => setEditingGuest(false)}>Cancel</button> : null}
              <button type="submit" className="btn btn-primary btn-lg flex-1" disabled={guestSubmitting} aria-busy={guestSubmitting || undefined}>
                {guestSubmitting ? <Spinner size={18} /> : <Icon name="arrowRight" size={18} />} {guest ? "Save" : "See the menu"}
              </button>
            </div>
          </form>
        ) : null}

        {opened && guest && !editingGuest ? (
          <p className="mt-4 flex items-center justify-between gap-2 text-sm text-ink-soft">
            <span>Ordering as <span className="font-semibold text-ink">{guest.name || guest.phone}</span>{guest.name ? ` · ${guest.phone}` : ""}</span>
            <button type="button" className="font-semibold text-brand underline-offset-2 hover:underline" onClick={() => setEditingGuest(true)}>Change</button>
          </p>
        ) : null}

        {!opened || !guest || editingGuest ? null : loading ? (
          <div className="mt-6 grid gap-3">
            <Skeleton className="h-10 w-full" />
            {Array.from({ length: 6 }).map((_, index) => <Skeleton key={index} className="h-28 w-full" />)}
          </div>
        ) : (
          <>
            {/* Category bar */}
            <div className="sticky top-0 z-[var(--z-sticky)] -mx-4 mt-5 border-b border-line bg-ivory/95 px-4 py-3 backdrop-blur">
              <div className="flex gap-2 overflow-x-auto [scrollbar-width:none]" role="group" aria-label="Categories">
                {categories.map((category) => (
                  <button key={category} type="button" className="chip shrink-0" aria-pressed={activeCategory === category} onClick={() => setActiveCategory(category)}>
                    {category === "ALL" ? "Everything" : category}
                  </button>
                ))}
              </div>
            </div>

            {filteredMenu.length === 0 ? (
              <p className="mt-10 text-center text-ink-soft">Nothing available in this section right now.</p>
            ) : (
              <ul className="mt-4 grid gap-3">
                {filteredMenu.map((item) => {
                  const hasOptions = (modifiersByItemId[item.id] ?? []).length > 0;
                  const qty = qtyByItem[item.id] ?? 0;
                  return (
                    <li key={item.id}>
                      <article className={`flex gap-3 rounded-2xl border bg-surface p-3 transition-colors ${qty > 0 ? "border-brand-soft" : "border-line"}`}>
                        <button type="button" className="shrink-0" onClick={() => setSheetItemId(item.id)} aria-label={`View ${item.name}`}>
                          <FoodImage src={item.imageUrl} alt={item.name} ratio="aspect-square" className="w-24 rounded-xl" />
                        </button>
                        <div className="flex min-w-0 flex-1 flex-col">
                          <button type="button" className="text-left" onClick={() => setSheetItemId(item.id)}>
                            <h3 className="font-display text-[15px] font-bold leading-snug text-ink">{item.name}</h3>
                            {item.description ? <p className="mt-0.5 line-clamp-2 text-[13px] leading-snug text-ink-soft">{item.description}</p> : null}
                          </button>
                          <div className="mt-auto flex items-center justify-between gap-2 pt-2">
                            <span className="money text-[15px] text-ink">{formatMoney(item.price)}</span>
                            <button
                              type="button"
                              onClick={() => quickAdd(item)}
                              className={`flex h-10 min-w-10 items-center justify-center gap-1.5 rounded-full px-3 text-sm font-bold transition-colors ${qty > 0 ? "bg-brand text-white" : "border border-line-strong bg-surface text-ink hover:border-brand hover:text-brand"}`}
                              aria-label={`Add ${item.name}${hasOptions ? " (choose options)" : ""}`}
                            >
                              {qty > 0 ? <span key={qty} className="animate-pop tabular">{qty}</span> : null}
                              <Icon name="plus" size={18} strokeWidth={2.25} />
                              {hasOptions && qty === 0 ? <span className="text-xs font-semibold">Options</span> : null}
                            </button>
                          </div>
                        </div>
                      </article>
                    </li>
                  );
                })}
              </ul>
            )}

            {trackedOrders.length === 0 ? (
              <p className="mt-8 text-center text-xs text-ink-muted">
                Orders go straight to our kitchen. Pay by Mobile Money from your order, or with our team.
              </p>
            ) : null}
          </>
        )}
      </div>

      {/* Floating cart bar */}
      {cartItemsCount > 0 && guest && !editingGuest ? (
        <div className="fixed inset-x-0 bottom-0 z-[var(--z-sticky)] px-3 pb-[max(env(safe-area-inset-bottom),12px)] pt-3">
          <button
            type="button"
            onClick={() => setCartOpen(true)}
            className="mx-auto flex h-16 w-full max-w-3xl items-center justify-between gap-3 rounded-2xl bg-espresso px-5 text-espresso-ink shadow-xl transition-transform active:scale-[0.99]"
          >
            <span className="flex items-center gap-3">
              <span key={justAdded} className="grid h-9 min-w-9 animate-pop place-items-center rounded-full bg-brand px-2 font-display font-extrabold text-white">{cartItemsCount}</span>
              <span className="font-semibold">View order</span>
            </span>
            <span className="money text-lg">{formatMoney(total)}</span>
          </button>
        </div>
      ) : null}

      {/* Dish sheet */}
      {sheetItem ? (
        <Modal open title={sheetItem.name} onClose={() => setSheetItemId(null)}
          footer={
            <button
              type="button"
              className="btn btn-primary btn-lg btn-block"
              onClick={() => { if (addConfiguredItem(sheetItem)) setSheetItemId(null); }}
            >
              Add to order · {(() => { try { return formatMoney(resolveSelection(sheetItem).unitPrice); } catch { return formatMoney(sheetItem.price); } })()}
            </button>
          }
        >
          <div className="grid gap-4">
            <FoodImage src={sheetItem.imageUrl} alt={sheetItem.name} ratio="aspect-[16/10]" className="-mx-5 -mt-2 sm:mx-0 sm:rounded-xl" />
            {sheetItem.description ? <p className="text-ink-soft">{sheetItem.description}</p> : null}
            <p className="money text-xl text-brand">{formatMoney(sheetItem.price)}</p>
            {(modifiersByItemId[sheetItem.id] ?? []).map((group) => {
              const selected = selectionByItemId[sheetItem.id]?.[group.id] ?? [];
              return (
                <fieldset key={group.id} className="grid gap-2">
                  <legend className="mb-1 flex w-full items-center justify-between">
                    <span className="font-display font-bold">{group.name}</span>
                    <span className={`badge ${group.required ? "badge-warning" : "badge-neutral"}`}>
                      {group.required ? "Required" : "Optional"}{group.selectionType === "MULTIPLE" && group.maxSelect ? ` · up to ${group.maxSelect}` : ""}
                    </span>
                  </legend>
                  {group.options.map((option) => {
                    const on = selected.includes(option.id);
                    return (
                      <button
                        key={option.id}
                        type="button"
                        role={group.selectionType === "SINGLE" ? "radio" : "checkbox"}
                        aria-checked={on}
                        onClick={() => {
                          if (group.selectionType === "SINGLE") setSingleSelection(sheetItem.id, group.id, !group.required && on ? "" : option.id);
                          else toggleMultiSelection(sheetItem.id, group, option.id);
                        }}
                        className={`flex min-h-[52px] items-center justify-between gap-3 rounded-xl border px-4 text-left transition-colors ${on ? "border-brand bg-brand-subtle" : "border-line hover:border-line-strong"}`}
                      >
                        <span className="flex items-center gap-3 font-semibold text-ink">
                          <span className={`grid h-5 w-5 place-items-center border ${group.selectionType === "SINGLE" ? "rounded-full" : "rounded-md"} ${on ? "border-brand bg-brand text-white" : "border-line-strong bg-surface"}`}>
                            {on ? <Icon name="check" size={13} strokeWidth={3} /> : null}
                          </span>
                          {option.name}
                        </span>
                        <span className="money text-sm text-ink-soft">{toCurrencyValue(option.priceDelta) > 0 ? `+${formatMoney(option.priceDelta)}` : ""}</span>
                      </button>
                    );
                  })}
                </fieldset>
              );
            })}
            {error ? <p className="field-error" role="alert">{error}</p> : null}
          </div>
        </Modal>
      ) : null}

      {/* Cart / checkout sheet */}
      <Modal open={cartOpen} title={`Your order · Table ${table?.tableNumber ?? ""}`} onClose={() => setCartOpen(false)}
        footer={
          <button type="button" disabled={placing || cart.length === 0} onClick={() => void placeOrder()} className="btn btn-primary btn-lg btn-block justify-between">
            <span className="flex items-center gap-2">{placing ? <Spinner className="text-current" /> : <Icon name="chef" size={20} />}{placing ? "Sending…" : usesCourses ? "Place order" : "Send to kitchen"}</span>
            <span className="money">{formatMoney(total)}</span>
          </button>
        }
      >
        <div ref={checkoutRef} className="grid gap-4">
          {cart.length === 0 ? (
            <p className="text-ink-soft">Your order is empty.</p>
          ) : (
            <div className="grid gap-2">
              {groupByCourse(cart.map((line) => ({ ...line, beverage: line.item.beverage })), courses).map((group) => (
                <section key={group.courseId ?? "now"} aria-label={group.title}>
                  {usesCourses ? <h3 className="text-xs font-bold uppercase tracking-wide text-ink-muted">{group.title}</h3> : null}
                  <ul className="divide-y divide-line-subtle">
                    {group.lines.map((line) => (
                        <li key={line.key} className="flex items-center gap-3 py-3">
                          <div className="min-w-0 flex-1">
                            <p className="font-semibold text-ink">{line.item.name}</p>
                            {line.modifierSummary.length > 0 ? <p className="text-xs text-ink-soft">{line.modifierSummary.map((m) => m.split(": ")[1] ?? m).join(" · ")}</p> : null}
                            <p className="money mt-0.5 text-sm text-ink-soft">{formatMoney(line.unitPrice * line.quantity)}</p>
                            {courses.length > 0 && !line.item.beverage ? (
                              <label className="mt-1 flex items-center gap-2 text-xs text-ink-soft">
                                <span>Serve</span>
                                <select className="select h-8 min-w-0 py-0 text-xs" value={line.courseId ?? SEND_NOW}
                                  aria-label={`When to serve ${line.item.name}`} onChange={(e) => setLineCourse(line.key, e.target.value)}>
                                  <option value={SEND_NOW}>Now</option>
                                  {courses.map((course) => <option key={course.id} value={course.id}>As {course.name.toLowerCase()}</option>)}
                                </select>
                              </label>
                            ) : null}
                          </div>
                          <div className="flex items-center rounded-full border border-line">
                            <button className="grid h-10 w-10 place-items-center" onClick={() => updateQuantity(line.key, -1)} aria-label={`Remove one ${line.item.name}`}>
                              <Icon name={line.quantity === 1 ? "trash" : "minus"} size={16} />
                            </button>
                            <span className="w-6 text-center font-bold tabular">{line.quantity}</span>
                            <button className="grid h-10 w-10 place-items-center" onClick={() => updateQuantity(line.key, 1)} aria-label={`Add one ${line.item.name}`}>
                              <Icon name="plus" size={16} />
                            </button>
                          </div>
                        </li>
                    ))}
                  </ul>
                </section>
              ))}
            </div>
          )}
          <div className="grid gap-3 rounded-xl bg-ivory p-3">
            <label className="field">
              <span className="field-label">Note for the kitchen <span className="font-normal text-ink-muted">(optional)</span></span>
              <textarea className="textarea min-h-[72px]" placeholder="Allergies, no onions, extra spicy…" value={notes} onChange={(e) => setNotes(e.target.value)} />
            </label>
          </div>
          {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
          {courses.length > 0 ? (
            <p className="text-xs text-ink-muted">Ordering a full meal? Choose when each dish is served: later courses wait until you tap &ldquo;Request next course&rdquo;. Drinks always come straight away.</p>
          ) : null}
          <p className="text-xs text-ink-muted">Prices include any options you chose. Pay by Mobile Money from your order once it is sent, or pay our team.</p>
        </div>
      </Modal>
    </main>
  );
}
