"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Icon } from "@/components/Icon";

/** The QR token in a scanned table code: a link to /scan/{token}, or the bare token. */
export function tableTokenFromQr(value: string): string | null {
  const text = value.trim();
  if (!text) return null;
  if (!text.includes("://")) return /^[A-Za-z0-9_-]{6,120}$/.test(text) ? text : null;
  try {
    const url = new URL(text);
    const parts = url.pathname.split("/").filter(Boolean);
    const at = parts.indexOf("scan");
    if (at >= 0 && parts[at + 1]) return decodeURIComponent(parts[at + 1]);
    return url.searchParams.get("token") ?? url.searchParams.get("tableToken");
  } catch {
    return null;
  }
}

type Detector = { detect: (source: HTMLVideoElement) => Promise<Array<{ rawValue: string }>> };
type DetectorConstructor = new (options: { formats: string[] }) => Detector;

/**
 * Scans another table's QR code with the phone's camera (browsers with the BarcodeDetector API) and opens that table.
 * Where the browser cannot scan, it says how to scan with the phone's own camera app instead.
 */
export function TableQrScanner({ onClose }: { onClose: () => void }) {
  const router = useRouter();
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [problem, setProblem] = useState("");
  const [supported] = useState(() => typeof window !== "undefined" && "BarcodeDetector" in window && !!navigator.mediaDevices?.getUserMedia);

  useEffect(() => {
    if (!supported) return;
    let stream: MediaStream | null = null;
    let timer: number | undefined;
    let stopped = false;
    const Ctor = (window as unknown as { BarcodeDetector: DetectorConstructor }).BarcodeDetector;
    const detector = new Ctor({ formats: ["qr_code"] });

    navigator.mediaDevices
      .getUserMedia({ video: { facingMode: "environment" }, audio: false })
      .then(async (media) => {
        if (stopped) {
          media.getTracks().forEach((t) => t.stop());
          return;
        }
        stream = media;
        const video = videoRef.current;
        if (!video) return;
        video.srcObject = media;
        await video.play().catch(() => undefined);
        const tick = async () => {
          if (stopped) return;
          try {
            const codes = await detector.detect(video);
            const token = codes.map((c) => tableTokenFromQr(c.rawValue)).find(Boolean);
            if (token) {
              stopped = true;
              router.push(`/scan/${encodeURIComponent(token)}`);
              return;
            }
            if (codes.length > 0) setProblem("That is not a table QR code. Point the camera at the code on the table.");
          } catch {
            // frame not ready yet
          }
          timer = window.setTimeout(tick, 300);
        };
        void tick();
      })
      .catch(() => setProblem("We could not open the camera. Allow camera access, or scan the code with your phone's camera app."));

    return () => {
      stopped = true;
      if (timer) window.clearTimeout(timer);
      stream?.getTracks().forEach((t) => t.stop());
    };
  }, [router, supported]);

  return (
    <section className="grid gap-3 rounded-2xl border border-line bg-surface p-4 shadow-sm" aria-labelledby="scan-another-title">
      <div className="flex items-center justify-between gap-3">
        <h2 id="scan-another-title" className="font-display font-bold">Scan another table</h2>
        <button type="button" className="btn btn-ghost btn-sm" onClick={onClose}>
          <Icon name="close" size={16} /> Close
        </button>
      </div>
      {supported ? (
        <>
          <video ref={videoRef} className="aspect-square w-full rounded-xl bg-espresso object-cover" muted playsInline aria-label="Camera view" />
          <p className="text-sm text-ink-soft">Point the camera at the QR code on your table.</p>
        </>
      ) : (
        <p className="text-sm text-ink-soft">
          Open your phone&apos;s camera app and point it at the QR code on another table, then tap the link that appears.
        </p>
      )}
      {problem ? <p className="alert alert-warning" role="status"><Icon name="info" size={18} className="mt-0.5 shrink-0" />{problem}</p> : null}
    </section>
  );
}
