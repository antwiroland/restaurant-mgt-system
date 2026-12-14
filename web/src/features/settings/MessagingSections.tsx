"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { ConfirmModal } from "@/components/ConfirmModal";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { Spinner } from "@/components/Spinner";
import { ErrorState } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { getUsers, type UserRecord } from "@/lib/apiClient";
import {
  getEmailSettings,
  getNotificationSettings,
  getSettingsAccess,
  previewEmailTemplate,
  resetEmailTemplate,
  saveEmailSettings,
  saveEmailTemplate,
  saveNotificationSettings,
  secretOrNull,
  sendTestSms,
  setSettingsAccess,
  type EmailView,
  type GrantsView,
  type NotificationsView,
  type Outcome,
  type TemplateView,
} from "@/lib/settingsApi";
import { OutcomeNote, Panel, SecretField, SelectField, SettingsForm, TextField, Toggle } from "./SettingsForm";

// ============================================================================================== email

export function EmailSection({ canManage }: { canManage: boolean }) {
  const [templates, setTemplates] = useState<TemplateView[] | null>(null);
  const [delivering, setDelivering] = useState(true);
  return (
    <div className="grid gap-5">
      <SettingsForm<EmailView, { enabled: boolean; staffCopyAddress: string }>
        load={getEmailSettings}
        toDraft={(v) => ({ enabled: v.enabled, staffCopyAddress: v.staffCopyAddress ?? "" })}
        save={(s, d, v) => saveEmailSettings(s, { enabled: d.enabled, staffCopyAddress: d.staffCopyAddress.trim() || null, version: v.meta.version })}
        onLoaded={(v) => { setTemplates(v.templates); setDelivering(v.mailDelivering); }}
        canManage={canManage}
        confirm={(d, v) => v.enabled && !d.enabled
          ? { title: "Stop notification emails?", message: "Order, payment, refund, reservation and payslip emails will not be sent. Password reset emails still go out." }
          : null}
      >
        {(d, set, { disabled }) => (
          <Panel title="Notification emails" description="Emails sent to customers and staff when things happen. Each one can be switched off or reworded below.">
            {!delivering ? (
              <p className="alert alert-warning"><Icon name="alert" size={18} className="mt-0.5 shrink-0" />
                <span>Email is not being delivered yet: set up the mail server in <Link className="font-semibold underline" href="/settings/mail">Settings &gt; Mail</Link>.</span>
              </p>
            ) : null}
            <Toggle label="Send notification emails" checked={d.enabled} disabled={disabled} onChange={(enabled) => set({ enabled })} />
            <TextField label="Copy reservation emails to" type="email" value={d.staffCopyAddress} disabled={disabled} maxLength={255}
              placeholder="bookings@yourrestaurant.com" onChange={(staffCopyAddress) => set({ staffCopyAddress })}
              hint="Optional. The guest's private reservation code is left out of the copy." />
          </Panel>
        )}
      </SettingsForm>
      {templates ? templates.map((t) => (
        <TemplateEditor key={t.type} template={t} canManage={canManage} onChanged={(v) => setTemplates(v.templates)} />
      )) : null}
    </div>
  );
}

function TemplateEditor({ template, canManage, onChanged }: { template: TemplateView; canManage: boolean; onChanged: (view: EmailView) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [draft, setDraft] = useState({ enabled: template.enabled, subject: template.subject, body: template.body });
  const [busy, setBusy] = useState<"" | "save" | "reset" | "preview">("");
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const [preview, setPreview] = useState<{ subject: string; body: string } | null>(null);
  const [confirmReset, setConfirmReset] = useState(false);

  useEffect(() => {
    setDraft({ enabled: template.enabled, subject: template.subject, body: template.body });
  }, [template]);

  const dirty = draft.enabled !== template.enabled || draft.subject !== template.subject || draft.body !== template.body;
  const unknown = [...`${draft.subject} ${draft.body}`.matchAll(/\{\{\s*([a-zA-Z]+)\s*\}\}/g)].map((m) => m[1]).filter((p) => !template.placeholders.includes(p));

  async function run(kind: "save" | "reset" | "preview") {
    setBusy(kind);
    setError("");
    setSaved(false);
    try {
      if (kind === "preview") setPreview(await authenticatedFetch((s) => previewEmailTemplate(s, template.type, draft)));
      else {
        const view = await authenticatedFetch((s) => kind === "save" ? saveEmailTemplate(s, template.type, draft) : resetEmailTemplate(s, template.type));
        onChanged(view);
        setSaved(true);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not do that");
    } finally {
      setBusy("");
      setConfirmReset(false);
    }
  }

  return (
    <section className="panel grid gap-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="heading-md">{template.label} <span className="text-sm font-normal text-ink-muted">to {template.audience.toLowerCase()}</span></h3>
        {template.customised ? <span className="badge badge-neutral">Customised</span> : <span className="badge badge-neutral">Default wording</span>}
      </div>
      <Toggle label="Send this email" checked={draft.enabled} disabled={!canManage} onChange={(enabled) => setDraft({ ...draft, enabled })} />
      <TextField label="Subject" value={draft.subject} disabled={!canManage} maxLength={200} onChange={(subject) => setDraft({ ...draft, subject })} />
      <label className="field">
        <span className="field-label">Message</span>
        <textarea className="textarea font-mono text-sm" rows={6} maxLength={10000} disabled={!canManage} value={draft.body}
          onChange={(e) => setDraft({ ...draft, body: e.target.value })} />
        <span className="field-hint">You can use: {template.placeholders.map((p) => `{{${p}}}`).join(" ")}</span>
      </label>
      {unknown.length ? <p className="alert alert-danger" role="alert"><Icon name="alert" size={18} className="mt-0.5 shrink-0" />Unknown placeholder: {unknown.map((p) => `{{${p}}}`).join(", ")}</p> : null}
      {error ? <p className="alert alert-danger" role="alert"><Icon name="alert" size={18} className="mt-0.5 shrink-0" />{error}</p> : null}
      {preview ? (
        <div className="rounded-lg border border-line p-3 text-sm">
          <p className="font-semibold">{preview.subject}</p>
          <pre className="mt-2 whitespace-pre-wrap font-sans">{preview.body}</pre>
          <p className="field-hint mt-2">Preview with sample values.</p>
        </div>
      ) : null}
      <div className="flex flex-wrap items-center justify-end gap-2">
        {saved && !dirty ? <span className="flex items-center gap-1.5 text-sm font-semibold text-success-on" role="status"><Icon name="checkCircle" size={18} /> Saved</span> : null}
        <button type="button" className="btn btn-secondary btn-sm" disabled={busy !== "" || unknown.length > 0} onClick={() => void run("preview")}>
          {busy === "preview" ? <Spinner /> : null} Preview
        </button>
        {canManage ? (
          <>
            {template.customised ? <button type="button" className="btn btn-secondary btn-sm" disabled={busy !== ""} onClick={() => setConfirmReset(true)}>Use default wording</button> : null}
            <button type="button" className="btn btn-secondary btn-sm" disabled={!dirty || busy !== ""} onClick={() => { setDraft({ enabled: template.enabled, subject: template.subject, body: template.body }); setPreview(null); }}>Reset</button>
            <button type="button" className="btn btn-primary btn-sm" disabled={!dirty || busy !== "" || unknown.length > 0} onClick={() => void run("save")}>
              {busy === "save" ? <Spinner /> : null} Save
            </button>
          </>
        ) : null}
      </div>
      <ConfirmModal open={confirmReset} title="Go back to the default wording?" message="Your custom subject and message for this email will be removed."
        confirmLabel="Use default" busy={busy === "reset"} onConfirm={() => void run("reset")} onClose={() => setConfirmReset(false)} />
    </section>
  );
}

// ============================================================================================== notifications

type NotificationsDraft = Omit<NotificationsView, "expoAccessTokenSet" | "hubtelClientSecretSet" | "arkeselApiKeySet" | "whatsappAccessTokenSet" | "meta"
  | "hubtelClientId" | "whatsappPhoneNumberId" | "whatsappTemplateName" | "whatsappTemplateLanguage"> & {
  hubtelClientId: string; whatsappPhoneNumberId: string; whatsappTemplateName: string; whatsappTemplateLanguage: string;
  expoAccessToken: string; clearExpoAccessToken: boolean; hubtelClientSecret: string; clearHubtelClientSecret: boolean;
  arkeselApiKey: string; clearArkeselApiKey: boolean; whatsappAccessToken: string; clearWhatsappAccessToken: boolean;
};

const notificationsDraft = (v: NotificationsView): NotificationsDraft => ({
  pushProvider: v.pushProvider, smsProvider: v.smsProvider, smsSenderId: v.smsSenderId, hubtelClientId: v.hubtelClientId ?? "",
  whatsappProvider: v.whatsappProvider, whatsappPhoneNumberId: v.whatsappPhoneNumberId ?? "", whatsappTemplateName: v.whatsappTemplateName ?? "",
  whatsappTemplateLanguage: v.whatsappTemplateLanguage ?? "en", defaultCountryCode: v.defaultCountryCode, ordersPush: v.ordersPush,
  reservationsPush: v.reservationsPush, reservationMessages: v.reservationMessages, paymentsPush: v.paymentsPush, inventoryAlerts: v.inventoryAlerts,
  hrPush: v.hrPush, payrollPush: v.payrollPush, expoAccessToken: "", clearExpoAccessToken: false, hubtelClientSecret: "",
  clearHubtelClientSecret: false, arkeselApiKey: "", clearArkeselApiKey: false, whatsappAccessToken: "", clearWhatsappAccessToken: false,
});

export function NotificationsSection({ canManage }: { canManage: boolean }) {
  const { authenticatedFetch } = useStaffSession();
  const [phone, setPhone] = useState("");
  const [testing, setTesting] = useState(false);
  const [outcome, setOutcome] = useState<Outcome | null>(null);

  async function testSms() {
    setTesting(true);
    setOutcome(null);
    try {
      setOutcome(await authenticatedFetch((s) => sendTestSms(s, phone.trim())));
    } catch (err) {
      setOutcome({ ok: false, message: err instanceof Error ? err.message : "Could not send" });
    } finally {
      setTesting(false);
    }
  }

  return (
    <SettingsForm<NotificationsView, NotificationsDraft>
      load={getNotificationSettings}
      toDraft={notificationsDraft}
      save={(s, d, v) => saveNotificationSettings(s, {
        ...d, hubtelClientId: d.hubtelClientId.trim() || null, whatsappPhoneNumberId: d.whatsappPhoneNumberId.trim() || null,
        whatsappTemplateName: d.whatsappTemplateName.trim() || null, whatsappTemplateLanguage: d.whatsappTemplateLanguage.trim() || "en",
        expoAccessToken: secretOrNull(d.expoAccessToken), hubtelClientSecret: secretOrNull(d.hubtelClientSecret),
        arkeselApiKey: secretOrNull(d.arkeselApiKey), whatsappAccessToken: secretOrNull(d.whatsappAccessToken), version: v.meta.version,
      })}
      canManage={canManage}
      confirm={(d, v) => {
        const changed = [d.smsProvider !== v.smsProvider && "SMS provider", d.whatsappProvider !== v.whatsappProvider && "WhatsApp provider",
          d.pushProvider !== v.pushProvider && "push provider",
          (d.hubtelClientSecret.trim() || d.clearHubtelClientSecret || d.arkeselApiKey.trim() || d.clearArkeselApiKey
            || d.whatsappAccessToken.trim() || d.clearWhatsappAccessToken || d.expoAccessToken.trim() || d.clearExpoAccessToken) && "provider credentials"].filter(Boolean);
        return changed.length
          ? { title: "Change how messages are sent?", message: `You are changing the ${changed.join(", ")}. Sign-in codes, reservation messages and alerts will go through the new settings at once. Send a test SMS after saving.` }
          : null;
      }}
      extraActions={() => canManage ? (
        <span className="flex items-center gap-2">
          <input className="input w-44" type="tel" placeholder="+233…" aria-label="Phone for a test SMS" value={phone} onChange={(e) => setPhone(e.target.value)} />
          <button type="button" className="btn btn-secondary btn-md" disabled={testing || phone.trim().length < 7} onClick={() => void testSms()}>
            {testing ? <Spinner /> : null} Send test SMS
          </button>
        </span>
      ) : null}
    >
      {(d, set, { view, disabled }) => (
        <>
          <OutcomeNote outcome={outcome} />
          <Panel title="SMS" description="Sign-in codes, password resets and reservation messages. The test SMS uses the saved settings.">
            <div className="grid gap-4 sm:grid-cols-3">
              <SelectField label="Provider" value={d.smsProvider} disabled={disabled} onChange={(smsProvider) => set({ smsProvider })}
                options={[{ value: "LOG", label: "Log only (not delivered)" }, { value: "HUBTEL", label: "Hubtel" }, { value: "ARKESEL", label: "Arkesel" }]} />
              <TextField label="Sender ID" value={d.smsSenderId} disabled={disabled} maxLength={11} onChange={(smsSenderId) => set({ smsSenderId })}
                hint="Up to 11 letters or digits, as registered with the provider." />
              <TextField label="Default country code" value={d.defaultCountryCode} disabled={disabled} maxLength={4}
                onChange={(defaultCountryCode) => set({ defaultCountryCode: defaultCountryCode.replace(/\D/g, "") })} hint="Added to local numbers, e.g. 233." />
            </div>
            {d.smsProvider === "HUBTEL" ? (
              <div className="grid gap-4 sm:grid-cols-2">
                <TextField label="Hubtel client ID" value={d.hubtelClientId} disabled={disabled} maxLength={255} onChange={(hubtelClientId) => set({ hubtelClientId })} />
                <SecretField label="Hubtel client secret" isSet={view.hubtelClientSecretSet} value={d.hubtelClientSecret} clear={d.clearHubtelClientSecret}
                  disabled={disabled} onChange={(hubtelClientSecret) => set({ hubtelClientSecret })} onClear={(clearHubtelClientSecret) => set({ clearHubtelClientSecret })} />
              </div>
            ) : null}
            {d.smsProvider === "ARKESEL" ? (
              <SecretField label="Arkesel API key" isSet={view.arkeselApiKeySet} value={d.arkeselApiKey} clear={d.clearArkeselApiKey}
                disabled={disabled} onChange={(arkeselApiKey) => set({ arkeselApiKey })} onClear={(clearArkeselApiKey) => set({ clearArkeselApiKey })} />
            ) : null}
          </Panel>

          <Panel title="WhatsApp" description="Order and reservation updates through the WhatsApp Business (Meta Cloud) API.">
            <SelectField label="Provider" value={d.whatsappProvider} disabled={disabled} onChange={(whatsappProvider) => set({ whatsappProvider })}
              options={[{ value: "LOG", label: "Log only (not delivered)" }, { value: "META", label: "Meta WhatsApp Cloud API" }]} />
            {d.whatsappProvider === "META" ? (
              <>
                <div className="grid gap-4 sm:grid-cols-2">
                  <TextField label="Phone number ID" value={d.whatsappPhoneNumberId} disabled={disabled} maxLength={64}
                    onChange={(whatsappPhoneNumberId) => set({ whatsappPhoneNumberId })} />
                  <SecretField label="Access token" isSet={view.whatsappAccessTokenSet} value={d.whatsappAccessToken} clear={d.clearWhatsappAccessToken}
                    disabled={disabled} onChange={(whatsappAccessToken) => set({ whatsappAccessToken })} onClear={(clearWhatsappAccessToken) => set({ clearWhatsappAccessToken })} />
                </div>
                <div className="grid gap-4 sm:grid-cols-2">
                  <TextField label="Approved template name (optional)" value={d.whatsappTemplateName} disabled={disabled} maxLength={120}
                    onChange={(whatsappTemplateName) => set({ whatsappTemplateName })} hint="Needed to message customers who have not written in the last 24 hours." />
                  <TextField label="Template language" value={d.whatsappTemplateLanguage} disabled={disabled} maxLength={10}
                    onChange={(whatsappTemplateLanguage) => set({ whatsappTemplateLanguage })} />
                </div>
              </>
            ) : null}
          </Panel>

          <Panel title="Push notifications" description="To the customer and staff apps.">
            <SelectField label="Provider" value={d.pushProvider} disabled={disabled} onChange={(pushProvider) => set({ pushProvider })}
              options={[{ value: "LOG", label: "Log only (not delivered)" }, { value: "EXPO", label: "Expo push service" }]} />
            {d.pushProvider === "EXPO" ? (
              <SecretField label="Expo access token (optional)" isSet={view.expoAccessTokenSet} value={d.expoAccessToken} clear={d.clearExpoAccessToken}
                disabled={disabled} onChange={(expoAccessToken) => set({ expoAccessToken })} onClear={(clearExpoAccessToken) => set({ clearExpoAccessToken })}
                hint="Only if enhanced push security is on for the Expo project." />
            ) : null}
          </Panel>

          <Panel title="What to send" description="Switch whole kinds of notification on or off.">
            <Toggle label="Order updates" hint="Order status to customers, new deliveries to riders." checked={d.ordersPush} disabled={disabled} onChange={(ordersPush) => set({ ordersPush })} />
            <Toggle label="Reservation updates (push)" checked={d.reservationsPush} disabled={disabled} onChange={(reservationsPush) => set({ reservationsPush })} />
            <Toggle label="Reservation SMS and WhatsApp" hint="Confirmations, cancellations and deposit messages. Messages carrying the guest's reservation code are always sent."
              checked={d.reservationMessages} disabled={disabled} onChange={(reservationMessages) => set({ reservationMessages })} />
            <Toggle label="Payment updates" checked={d.paymentsPush} disabled={disabled} onChange={(paymentsPush) => set({ paymentsPush })} />
            <Toggle label="Low-stock alerts on staff screens" checked={d.inventoryAlerts} disabled={disabled} onChange={(inventoryAlerts) => set({ inventoryAlerts })} />
            <Toggle label="HR notices" hint="Leave, rota, reviews, training and recruitment." checked={d.hrPush} disabled={disabled} onChange={(hrPush) => set({ hrPush })} />
            <Toggle label="Payroll notices" hint="Payslips and payout results." checked={d.payrollPush} disabled={disabled} onChange={(payrollPush) => set({ payrollPush })} />
          </Panel>
        </>
      )}
    </SettingsForm>
  );
}

// ============================================================================================== access

/** Admins grant individual staff view or change rights on a settings section. */
export function AccessSection() {
  const { authenticatedFetch } = useStaffSession();
  const [grants, setGrants] = useState<GrantsView | null>(null);
  const [staff, setStaff] = useState<UserRecord[]>([]);
  const [error, setError] = useState("");
  const [userId, setUserId] = useState("");
  const [selected, setSelected] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [saved, setSaved] = useState("");

  async function load() {
    setError("");
    try {
      const [g, users] = await Promise.all([authenticatedFetch(getSettingsAccess), authenticatedFetch(getUsers)]);
      setGrants(g);
      setStaff(users.filter((u) => u.role !== "ADMIN" && u.role !== "CUSTOMER"));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load access");
    }
  }

  useEffect(() => {
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    setSelected(grants?.users.find((u) => u.userId === userId)?.permissions ?? []);
    setSaved("");
  }, [userId, grants]);

  if (error) return <ErrorState message={error} onRetry={() => void load()} />;
  if (!grants) return <Skeleton className="h-48" />;

  const sections = [...new Set(grants.grantable.map((p) => p.split(".")[1]))];
  const level = (section: string) => selected.includes(`settings.${section}.manage`) ? "manage" : selected.includes(`settings.${section}.view`) ? "view" : "none";
  const setLevel = (section: string, value: string) => {
    const rest = selected.filter((p) => p.split(".")[1] !== section);
    setSelected(value === "none" ? rest : [...rest, `settings.${section}.${value}`]);
    setSaved("");
  };

  async function save() {
    setBusy(true);
    try {
      const result = await authenticatedFetch((s) => setSettingsAccess(s, userId, selected));
      setGrants((g) => g ? { ...g, users: [...g.users.filter((u) => u.userId !== userId), result].filter((u) => u.permissions.length > 0) } : g);
      setSaved(`Saved for ${result.name}.`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="grid gap-5">
      <Panel title="Who can change settings" description="Administrators can see and change everything. Managers can view General, Orders, Tables, Loyalty and Inventory. Give other staff exactly the sections they need here.">
        {grants.users.length ? (
          <ul className="grid gap-1 text-sm">
            {grants.users.map((u) => (
              <li key={u.userId}><span className="font-semibold">{u.name}</span> ({u.role.toLowerCase()}): {u.permissions.map((p) => p.replace("settings.", "")).join(", ")}</li>
            ))}
          </ul>
        ) : <p className="text-sm text-ink-muted">No extra access has been granted.</p>}
      </Panel>
      <Panel title="Change access">
        <div className="max-w-sm">
          <SelectField label="Staff member" value={userId} onChange={setUserId}
            options={[{ value: "", label: "Choose…" }, ...staff.map((u) => ({ value: u.id, label: `${u.name} (${u.role.toLowerCase()})` }))]} />
        </div>
        {userId ? (
          <>
            <div className="grid gap-3 sm:grid-cols-2">
              {sections.map((section) => (
                <SelectField key={section} label={section.charAt(0).toUpperCase() + section.slice(1)} value={level(section)}
                  onChange={(value) => setLevel(section, value)}
                  options={[{ value: "none", label: "No access" }, { value: "view", label: "View" }, { value: "manage", label: "View and change" }]} />
              ))}
            </div>
            <div className="flex items-center justify-end gap-3">
              {saved ? <span className="text-sm font-semibold text-success-on" role="status">{saved}</span> : null}
              <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={() => void save()}>{busy ? <Spinner /> : null} Save access</button>
            </div>
          </>
        ) : null}
      </Panel>
    </div>
  );
}
