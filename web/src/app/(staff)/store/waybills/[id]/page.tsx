"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { ErrorState } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { ClassBadge, Field, SignaturePad, StoreBadge, TableSkeleton, errorMessage, formatDate, formatDateTime } from "@/features/store/ui";
import { formatMoney } from "@/lib/brand";
import { saveDownloadedFile } from "@/lib/apiClient";
import {
  acknowledgeWaybill, downloadSignature, downloadWaybillPdf, getWaybill, qty, recordWaybillPrint, reverseWaybill, type WaybillDocument,
} from "@/lib/storeApi";

/**
 * The waybill as a printable document. Printing records a copy number first (so reprints are marked), and
 * never moves stock. The recipient signs here: on their own login, or on the storekeeper's screen with their PIN.
 */
export default function WaybillPage() {
  const { id } = useParams<{ id: string }>();
  const { authenticatedFetch } = useStaffSession();
  const [doc, setDoc] = useState<WaybillDocument | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState("");
  const [signing, setSigning] = useState(false);
  const [reversing, setReversing] = useState(false);
  const [signatureUrl, setSignatureUrl] = useState<string | null>(null);

  const load = useCallback(async () => {
    setError("");
    try {
      setDoc(await authenticatedFetch((s) => getWaybill(s, id)));
    } catch (err) {
      setError(errorMessage(err, "Could not load the waybill"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  useEffect(() => { void load(); }, [load]);

  const canSeeSignature = !!doc && doc.status === "ACKNOWLEDGED" && doc.actions.viewSignature;
  useEffect(() => {
    if (!canSeeSignature) return;
    let url: string | null = null;
    void authenticatedFetch((s) => downloadSignature(s, id)).then((file) => {
      url = URL.createObjectURL(file.blob);
      setSignatureUrl(url);
    }).catch(() => setSignatureUrl(null));
    return () => { if (url) URL.revokeObjectURL(url); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [canSeeSignature, id]);

  async function print() {
    setBusy(true);
    setActionError("");
    try {
      setDoc(await authenticatedFetch((s) => recordWaybillPrint(s, id)));
      setTimeout(() => window.print(), 50);
    } catch (err) {
      setActionError(errorMessage(err, "Could not prepare the print"));
    } finally {
      setBusy(false);
    }
  }

  async function pdf() {
    if (!doc) return;
    setBusy(true);
    setActionError("");
    try {
      saveDownloadedFile(await authenticatedFetch((s) => downloadWaybillPdf(s, id, doc.number)));
      await load();
    } catch (err) {
      setActionError(errorMessage(err, "Could not download the PDF"));
    } finally {
      setBusy(false);
    }
  }

  if (error) return <ErrorState message={error} onRetry={load} />;
  if (!doc) return <TableSkeleton />;
  const copyLabel = doc.printCount <= 1 ? "Original" : `Reprint · copy ${doc.printCount}`;

  return (
    <div className="grid gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3 print:hidden">
        <Link href="/store/waybills" className="btn btn-ghost btn-sm"><Icon name="arrowLeft" size={16} /> Waybills</Link>
        <div className="flex flex-wrap gap-2">
          {doc.actions.acknowledge || doc.actions.acknowledgeWithPin ? (
            <button type="button" className="btn btn-primary btn-md" onClick={() => setSigning(true)}><Icon name="edit" size={16} /> {doc.actions.acknowledge ? "Sign to acknowledge" : "Capture recipient signature"}</button>
          ) : null}
          <button type="button" className="btn btn-secondary btn-md" onClick={() => void print()} disabled={busy}><Icon name="print" size={16} /> Print</button>
          <button type="button" className="btn btn-secondary btn-md" onClick={() => void pdf()} disabled={busy}><Icon name="download" size={16} /> PDF</button>
          {doc.actions.reverse ? <button type="button" className="btn btn-ghost btn-md text-danger-on" onClick={() => setReversing(true)}>Reverse</button> : null}
        </div>
      </div>
      {actionError ? <p className="alert alert-danger print:hidden" role="alert">{actionError}</p> : null}
      {doc.status === "PENDING_ACKNOWLEDGEMENT" ? (
        <p className="alert alert-warning print:hidden">Waiting for {doc.recipientName} to sign. Returns can only be recorded once the waybill is signed.</p>
      ) : null}

      <article className="panel relative mx-auto w-full max-w-4xl overflow-hidden p-0 print:max-w-none print:border-0 print:shadow-none">
        {doc.status === "REVERSED" ? (
          <div className="pointer-events-none absolute inset-0 grid place-items-center" aria-hidden="true">
            <span className="-rotate-[30deg] text-7xl font-black tracking-widest text-danger-on/20">REVERSED</span>
          </div>
        ) : null}
        <header className="flex items-start justify-between gap-4 bg-espresso px-6 py-5 text-espresso-ink">
          <div>
            <p className="text-[11px] font-bold uppercase tracking-[0.18em] text-espresso-soft">{doc.product}</p>
            <p className="font-serif text-2xl font-semibold">{doc.venueName}</p>
          </div>
          <div className="text-right">
            <p className="text-lg font-bold">STOCK ISSUE WAYBILL</p>
            <p className="tabular text-accent">{doc.number}</p>
            <p className="text-xs text-espresso-soft">{copyLabel}</p>
          </div>
        </header>

        <div className="grid gap-6 p-6">
          <div className="flex flex-wrap items-center gap-2"><StoreBadge status={doc.status} /><span className="text-xs text-ink-muted">Requisition <Link href={`/store/requisitions/${doc.requisitionId}`} className="tabular hover:text-brand print:no-underline">{doc.requisitionNo}</Link></span></div>
          <div className="grid gap-4 sm:grid-cols-3">
            <Block title="Document" rows={[["Date", formatDate(doc.issuedAt)], ["Branch", doc.branchName], ["Issuing store", `${doc.storeName} (${doc.storeCode})`], ["Destination", doc.departmentName], ["Purpose", doc.purpose]]} />
            <Block title="Issued by" rows={[["Name", doc.issuedByName], ["Staff ID", doc.issuedByStaffNo], ["Date & time", formatDateTime(doc.issuedAt)]]} />
            <Block title="Received by" rows={[["Name", doc.recipientName], ["Staff ID", doc.recipientStaffNo], ["Department", doc.departmentName], ["Acknowledged", doc.acknowledgedAt ? formatDateTime(doc.acknowledgedAt) : "Not yet"]]} />
          </div>

          <div className="overflow-x-auto">
            <table className="data-table text-sm">
              <thead><tr><th>Code</th><th>Item</th><th>Category</th><th className="text-right">Requested</th><th className="text-right">Approved</th><th className="text-right">Issued</th><th>Unit</th><th>Type</th><th>Return by</th><th className="text-right">Returned</th><th className="text-right">Outstanding</th></tr></thead>
              <tbody>
                {doc.lines.map((l) => (
                  <tr key={l.lineNo} className={l.classification === "RETURNABLE" ? "bg-warning-subtle/40" : ""}>
                    <td className="tabular">{l.itemCode}</td>
                    <td className="font-semibold">{l.itemName}</td>
                    <td>{l.categoryName}</td>
                    <td className="text-right tabular">{qty(l.qtyRequested)}</td>
                    <td className="text-right tabular">{qty(l.qtyApproved)}</td>
                    <td className="text-right tabular font-semibold">{qty(l.qtyIssued)}</td>
                    <td>{l.unitCode}</td>
                    <td><ClassBadge value={l.classification} /></td>
                    <td>{l.classification === "RETURNABLE" ? formatDate(l.expectedReturnDate) : "—"}</td>
                    <td className="text-right tabular">{l.classification === "RETURNABLE" ? qty(l.qtyReturned) : "—"}</td>
                    <td className="text-right tabular">{l.classification === "RETURNABLE" ? qty(l.qtyOutstanding) : "—"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="text-xs text-ink-soft">
            {doc.returnableLines} returnable · {doc.nonReturnableLines} non-returnable{doc.valueIssued > 0 ? ` · value issued at cost ${formatMoney(doc.valueIssued)}` : ""}
          </p>
          <div className="grid gap-1 text-xs">
            <p className="text-warning-on">{doc.returnableNote}</p>
            <p className="text-ink-soft">{doc.nonReturnableNote}</p>
          </div>

          <section className="grid gap-4 rounded-lg border border-line bg-ivory/60 p-4 sm:grid-cols-[1fr_1fr]">
            <div className="grid gap-2">
              <p className="text-xs font-bold uppercase tracking-wide text-ink-muted">Recipient acknowledgement</p>
              <p className="text-sm">{doc.acknowledgementText}</p>
              <div className="mt-2 grid h-24 place-items-center rounded-md border border-dashed border-line-strong bg-white">
                {signatureUrl ? (
                  // a private blob URL fetched with the session token; next/image cannot load it
                  // eslint-disable-next-line @next/next/no-img-element
                  <img src={signatureUrl} alt={`Signature of ${doc.signedByName}`} className="max-h-20" />
                ) :
                  doc.status === "ACKNOWLEDGED" ? <span className="text-xs text-ink-muted">Signed (signature visible to authorised staff)</span> :
                    <span className="text-xs text-warning-on">Awaiting the recipient&apos;s signature</span>}
              </div>
            </div>
            <dl className="grid content-start gap-2 text-sm">
              <Row label="Signed by" value={doc.signedByName} />
              <Row label="Date & time" value={doc.signedAt ? formatDateTime(doc.signedAt) : null} />
              <Row label="Method" value={doc.acknowledgementMethod === "OWN_SESSION" ? "Recipient's own login" : doc.acknowledgementMethod === "RECIPIENT_PIN" ? "Store terminal, recipient PIN" : null} />
              {doc.contentHash ? <Row label="Document seal" value={<span className="break-all font-mono text-[10px]">{doc.contentHash}</span>} /> : null}
            </dl>
          </section>
          {doc.status === "REVERSED" ? <p className="alert alert-danger">Reversed {formatDateTime(doc.reversedAt)} by {doc.reversedByName}: {doc.reversalReason}</p> : null}
          {doc.notes ? <p className="text-sm text-ink-soft">Notes: {doc.notes}</p> : null}
        </div>
      </article>

      {doc.kitchenSupplies.length > 0 ? (
        <section className="panel mx-auto grid w-full max-w-4xl gap-2 print:hidden" aria-label="Added to kitchen stock">
          <h2 className="heading-sm">Added to kitchen stock</h2>
          <p className="text-sm text-ink-soft">When this waybill was signed, these consumables were added to the branch&apos;s kitchen stock at the store&apos;s cost.</p>
          <ul className="grid gap-1 text-sm">
            {doc.kitchenSupplies.map((k) => (
              <li key={k.ingredientId}>
                {qty(k.quantity)} {k.unit} {k.ingredientName}
                {k.unitCost !== null ? <span className="text-ink-muted"> · {formatMoney(k.unitCost)} per {k.unit}</span> : null}
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      {signing ? <SignModal doc={doc} onClose={() => setSigning(false)} onSigned={(d) => { setSigning(false); setDoc(d); }} /> : null}
      {reversing ? <ReverseModal doc={doc} onClose={() => setReversing(false)} onDone={(d) => { setReversing(false); setDoc(d); }} /> : null}
    </div>
  );
}

function Block({ title, rows }: { title: string; rows: [string, string | null | undefined][] }) {
  return (
    <div className="grid content-start gap-1.5">
      <p className="text-xs font-bold uppercase tracking-wide text-brand">{title}</p>
      {rows.map(([label, value]) => (
        <div key={label} className="grid grid-cols-[6.5rem_1fr] gap-2 text-sm"><span className="text-ink-muted">{label}</span><span className="font-medium">{value || "—"}</span></div>
      ))}
    </div>
  );
}

function Row({ label, value }: { label: string; value: React.ReactNode }) {
  return <div className="grid grid-cols-[7rem_1fr] gap-2"><dt className="text-ink-muted">{label}</dt><dd className="font-medium">{value ?? "—"}</dd></div>;
}

function SignModal({ doc, onClose, onSigned }: { doc: WaybillDocument; onClose: () => void; onSigned: (d: WaybillDocument) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [signature, setSignature] = useState<string | null>(null);
  const [pin, setPin] = useState("");
  const [agreed, setAgreed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const onTerminal = !doc.actions.acknowledge;

  async function sign() {
    if (!signature) return;
    setBusy(true);
    setError("");
    try {
      onSigned(await authenticatedFetch((s) => acknowledgeWaybill(s, doc.id, { signature, recipientPin: onTerminal ? pin : undefined, version: doc.version })));
    } catch (err) {
      setError(errorMessage(err, "Could not record the signature"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={`Acknowledge ${doc.number}`} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-sm" onClick={() => void sign()} disabled={busy || !signature || !agreed || (onTerminal && pin.length < 4)}>
            {busy ? "Saving…" : "Sign and confirm receipt"}
          </button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        {onTerminal ? (
          <p className="alert alert-info">Hand the device to <strong>{doc.recipientName}</strong>. They sign below and enter their own staff PIN; the storekeeper cannot sign for them.</p>
        ) : null}
        <p className="text-sm">{doc.lines.length} line(s), {doc.returnableLines} returnable. {doc.acknowledgementText}</p>
        <SignaturePad onChange={setSignature} disabled={busy} />
        {onTerminal ? (
          <Field label={`${doc.recipientName}'s PIN`}>
            <input className="input" type="password" inputMode="numeric" autoComplete="off" maxLength={12} value={pin} onChange={(e) => setPin(e.target.value.replace(/\D/g, ""))} />
          </Field>
        ) : null}
        <label className="flex items-start gap-2 text-sm">
          <input type="checkbox" className="mt-1" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} />
          <span>I, {doc.recipientName}, have received these items and accept responsibility for returning the returnable ones.</span>
        </label>
      </div>
    </Modal>
  );
}

function ReverseModal({ doc, onClose, onDone }: { doc: WaybillDocument; onClose: () => void; onDone: (d: WaybillDocument) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function reverse() {
    setBusy(true);
    setError("");
    try {
      onDone(await authenticatedFetch((s) => reverseWaybill(s, doc.id, reason)));
    } catch (err) {
      setError(errorMessage(err, "Could not reverse the waybill"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={`Reverse ${doc.number}?`} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Keep it</button>
          <button type="button" className="btn btn-danger btn-sm" onClick={() => void reverse()} disabled={busy || !reason.trim()}>{busy ? "Reversing…" : "Reverse issue"}</button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="text-sm text-ink-soft">All items go back into the store and the requisition lines reopen. The waybill stays on record marked reversed. Only unsigned waybills can be reversed.</p>
        <Field label="Reason"><textarea className="input" rows={3} value={reason} onChange={(e) => setReason(e.target.value)} maxLength={500} /></Field>
      </div>
    </Modal>
  );
}
