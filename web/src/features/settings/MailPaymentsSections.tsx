"use client";

import { useState } from "react";
import { Spinner } from "@/components/Spinner";
import { useStaffSession } from "@/components/SessionProvider";
import {
  PAYSTACK_CHANNELS,
  getMailSettings,
  getPaymentSettings,
  saveMailSettings,
  savePaymentSettings,
  secretOrNull,
  sendTestEmail,
  testMailConnection,
  type MailRequest,
  type MailView,
  type Outcome,
  type PaymentsView,
} from "@/lib/settingsApi";
import { NumberField, OutcomeNote, Panel, SecretField, SelectField, SettingsForm, TextField, Toggle } from "./SettingsForm";

// ============================================================================================== mail

type MailDraft = Omit<MailRequest, "version" | "password" | "clearPassword" | "host" | "username" | "fromAddress" | "fromName" | "replyTo"> & {
  host: string; username: string; password: string; clearPassword: boolean; fromAddress: string; fromName: string; replyTo: string;
};

const mailDraft = (v: MailView): MailDraft => ({
  enabled: v.enabled, host: v.host ?? "", port: v.port, username: v.username ?? "", password: "", clearPassword: false, auth: v.auth,
  security: v.security, fromAddress: v.fromAddress ?? "", fromName: v.fromName ?? "", replyTo: v.replyTo ?? "",
});

const mailRequest = (d: MailDraft, v: MailView): MailRequest => ({
  enabled: d.enabled, host: d.host.trim() || null, port: d.port, username: d.username.trim() || null, password: secretOrNull(d.password),
  clearPassword: d.clearPassword, auth: d.auth, security: d.security, fromAddress: d.fromAddress.trim(), fromName: d.fromName.trim() || null,
  replyTo: d.replyTo.trim() || null, version: v.meta.version,
});

export function MailSection({ canManage }: { canManage: boolean }) {
  const { authenticatedFetch, session } = useStaffSession();
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  const [testing, setTesting] = useState<"" | "connection" | "email">("");
  const [testTo, setTestTo] = useState("");

  async function runTest(kind: "connection" | "email", d: MailDraft, v: MailView) {
    setTesting(kind);
    setOutcome(null);
    try {
      const request = mailRequest(d, v);
      setOutcome(await authenticatedFetch((s) => kind === "connection" ? testMailConnection(s, request) : sendTestEmail(s, testTo.trim(), request)));
    } catch (err) {
      setOutcome({ ok: false, message: err instanceof Error ? err.message : "The test could not run" });
    } finally {
      setTesting("");
    }
  }

  return (
    <SettingsForm<MailView, MailDraft>
      load={getMailSettings}
      toDraft={mailDraft}
      save={(s, d, v) => saveMailSettings(s, mailRequest(d, v))}
      canManage={canManage}
      validate={(d, v) => {
        if (d.enabled && !d.host.trim()) return "Enter the mail server (host) before turning email on.";
        if (d.auth && d.enabled && !d.username.trim()) return "Sign-in is on: enter the username.";
        if (d.auth && d.enabled && !v.passwordSet && !d.password.trim()) return "Sign-in is on: enter the password.";
        if (!d.fromAddress.trim()) return "Enter the address emails are sent from.";
        return null;
      }}
      confirm={(d, v) => {
        if (v.enabled && !d.enabled) return { title: "Turn email off?", message: "No email will be sent (receipts, reservations, password resets, payslips) until it is turned back on.", danger: true };
        if (d.password.trim() || d.clearPassword || d.host.trim() !== (v.host ?? "")) {
          return { title: "Change the mail server?", message: "Every email the system sends will use the new server and sign-in from now on. Test the connection first if you have not." };
        }
        return null;
      }}
      extraActions={(d, v) => canManage ? (
        <button type="button" className="btn btn-secondary btn-md" disabled={testing !== "" || !d.host.trim()} onClick={() => void runTest("connection", d, v)}>
          {testing === "connection" ? <Spinner /> : null} Test connection
        </button>
      ) : null}
    >
      {(d, set, { view, disabled }) => (
        <>
          <Panel title="Outgoing mail (SMTP)" description="The server the system uses to send email. Nothing is emailed while this is off: messages are written to the server log instead.">
            <Toggle label="Send email" checked={d.enabled} disabled={disabled} onChange={(enabled) => set({ enabled })}
              hint="Receipts, reservation messages, password resets and payslip notices." />
            <div className="grid gap-4 sm:grid-cols-[1fr_120px_160px]">
              <TextField label="Mail server (host)" value={d.host} disabled={disabled} maxLength={255} placeholder="smtp.example.com" onChange={(host) => set({ host })} />
              <NumberField label="Port" value={d.port} min={1} max={65535} disabled={disabled} onChange={(port) => set({ port: port ?? 587 })} />
              <SelectField label="Security" value={d.security} disabled={disabled} onChange={(security) => set({ security })}
                options={[{ value: "STARTTLS", label: "STARTTLS (587)" }, { value: "SSL", label: "SSL/TLS (465)" }, { value: "NONE", label: "None" }]} />
            </div>
            <Toggle label="The server needs a sign-in" checked={d.auth} disabled={disabled} onChange={(auth) => set({ auth })} />
            {d.auth ? (
              <div className="grid gap-4 sm:grid-cols-2">
                <TextField label="Username" value={d.username} disabled={disabled} maxLength={255} onChange={(username) => set({ username })} />
                <SecretField label="Password" isSet={view.passwordSet} value={d.password} clear={d.clearPassword} disabled={disabled}
                  onChange={(password) => set({ password })} onClear={(clearPassword) => set({ clearPassword })}
                  hint="Stored encrypted. It is never shown again." />
              </div>
            ) : null}
          </Panel>
          <Panel title="Sender" description="How the emails appear in the recipient's inbox.">
            <div className="grid gap-4 sm:grid-cols-3">
              <TextField label="From address" type="email" required value={d.fromAddress} disabled={disabled} maxLength={255} onChange={(fromAddress) => set({ fromAddress })} />
              <TextField label="From name" value={d.fromName} disabled={disabled} maxLength={120} placeholder="Restaurant name" onChange={(fromName) => set({ fromName })} />
              <TextField label="Reply-to address" type="email" value={d.replyTo} disabled={disabled} maxLength={255} onChange={(replyTo) => set({ replyTo })} />
            </div>
          </Panel>
          {canManage ? (
            <Panel title="Send a test email" description="Uses the values on this form, saved or not.">
              <div className="flex flex-wrap items-end gap-3">
                <TextField label="Send to" type="email" value={testTo} placeholder={session?.user.name ? "you@example.com" : ""} onChange={setTestTo} />
                <button type="button" className="btn btn-secondary btn-md" disabled={testing !== "" || !testTo.trim() || !d.host.trim()}
                  onClick={() => void runTest("email", d, view)}>
                  {testing === "email" ? <Spinner /> : null} Send test email
                </button>
              </div>
            </Panel>
          ) : null}
          <OutcomeNote outcome={outcome} />
        </>
      )}
    </SettingsForm>
  );
}

// ============================================================================================== payments

type PaymentsDraft = {
  gateway: PaymentsView["gateway"]; paystackEnvironment: PaymentsView["paystackEnvironment"]; paystackPublicKey: string;
  paystackSecretKey: string; clearPaystackSecretKey: boolean; callbackUrl: string; cashEnabled: boolean; mobileMoneyEnabled: boolean;
  cardEnabled: boolean; onlineChannels: string[]; requireOpenShiftForCash: boolean; pendingCheckAfterMinutes: number | null;
};

const paymentsDraft = (v: PaymentsView): PaymentsDraft => ({
  gateway: v.gateway, paystackEnvironment: v.paystackEnvironment, paystackPublicKey: v.paystackPublicKey ?? "", paystackSecretKey: "",
  clearPaystackSecretKey: false, callbackUrl: v.callbackUrl ?? "", cashEnabled: v.cashEnabled, mobileMoneyEnabled: v.mobileMoneyEnabled,
  cardEnabled: v.cardEnabled, onlineChannels: v.onlineChannels, requireOpenShiftForCash: v.requireOpenShiftForCash,
  pendingCheckAfterMinutes: v.pendingCheckAfterMinutes,
});

const CHANNEL_LABELS: Record<string, string> = {
  mobile_money: "Mobile Money", card: "Card", bank: "Bank account", ussd: "USSD", bank_transfer: "Bank transfer", qr: "QR",
};

export function PaymentsSection({ canManage }: { canManage: boolean }) {
  return (
    <SettingsForm<PaymentsView, PaymentsDraft>
      load={getPaymentSettings}
      toDraft={paymentsDraft}
      save={(s, d, v) => savePaymentSettings(s, {
        gateway: d.gateway, paystackEnvironment: d.paystackEnvironment, paystackPublicKey: d.paystackPublicKey.trim() || null,
        paystackSecretKey: secretOrNull(d.paystackSecretKey), clearPaystackSecretKey: d.clearPaystackSecretKey,
        callbackUrl: d.callbackUrl.trim() || null, cashEnabled: d.cashEnabled, mobileMoneyEnabled: d.mobileMoneyEnabled, cardEnabled: d.cardEnabled,
        onlineChannels: d.onlineChannels, requireOpenShiftForCash: d.requireOpenShiftForCash,
        pendingCheckAfterMinutes: d.pendingCheckAfterMinutes ?? 15, version: v.meta.version,
      })}
      canManage={canManage}
      validate={(d, v) => {
        if (!d.cashEnabled && !d.mobileMoneyEnabled && !d.cardEnabled) return "Keep at least one payment method on.";
        if (d.gateway === "PAYSTACK") {
          const hasKey = (v.paystackSecretKeySet && !d.clearPaystackSecretKey) || d.paystackSecretKey.trim() !== "";
          if (!hasKey) return "Paystack needs its secret key.";
          const prefix = d.paystackEnvironment === "LIVE" ? "sk_live_" : "sk_test_";
          if (d.paystackSecretKey.trim() && !d.paystackSecretKey.trim().startsWith(prefix)) return `A ${d.paystackEnvironment.toLowerCase()} secret key starts with ${prefix}.`;
          if ((d.mobileMoneyEnabled || d.cardEnabled) && d.onlineChannels.length === 0) return "Choose at least one Paystack channel.";
        }
        return null;
      }}
      confirm={(d, v) => {
        if (d.gateway !== v.gateway) {
          return d.gateway === "PAYSTACK"
            ? { title: "Take real payments through Paystack?", message: `Mobile Money and card payments will go to Paystack (${d.paystackEnvironment === "LIVE" ? "LIVE: real money" : "test mode"}) from now on.`, danger: d.paystackEnvironment === "LIVE" }
            : { title: "Stop using Paystack?", message: "Mobile Money and card payments will be simulated: they are approved without any money moving. Use this only for training and testing.", danger: true };
        }
        if (d.paystackEnvironment !== v.paystackEnvironment) {
          return { title: `Switch Paystack to ${d.paystackEnvironment === "LIVE" ? "live" : "test"} mode?`, message: d.paystackEnvironment === "LIVE" ? "Customers will be charged real money." : "Payments will stop moving real money.", danger: true };
        }
        if (d.paystackSecretKey.trim() || d.clearPaystackSecretKey) {
          return { title: "Replace the Paystack secret key?", message: "All online payments, refunds and payroll payouts will use the new key at once. Webhooks signed with the old key will be refused.", danger: true };
        }
        const off = [!d.cashEnabled && v.cashEnabled && "cash", !d.mobileMoneyEnabled && v.mobileMoneyEnabled && "Mobile Money", !d.cardEnabled && v.cardEnabled && "card"].filter(Boolean);
        if (off.length) return { title: "Switch off a payment method?", message: `Customers and staff will no longer be able to pay by ${off.join(", ")}.` };
        return null;
      }}
    >
      {(d, set, { view, disabled }) => (
        <>
          <Panel title="Payment methods" description={`What customers and staff can pay with. Amounts are in ${view.currency} (Settings > General).`}>
            <Toggle label="Cash" checked={d.cashEnabled} disabled={disabled} onChange={(cashEnabled) => set({ cashEnabled })} />
            <Toggle label="Mobile Money" checked={d.mobileMoneyEnabled} disabled={disabled} onChange={(mobileMoneyEnabled) => set({ mobileMoneyEnabled })} />
            <Toggle label="Card" checked={d.cardEnabled} disabled={disabled} onChange={(cardEnabled) => set({ cardEnabled })} />
            <Toggle label="Cash needs an open cash shift" checked={d.requireOpenShiftForCash} disabled={disabled}
              onChange={(requireOpenShiftForCash) => set({ requireOpenShiftForCash })}
              hint="Staff must open a shift before taking or refunding cash, so every cedi lands in a drawer count." />
          </Panel>

          <Panel title="Online payment gateway" description="Where Mobile Money and card payments are processed.">
            <SelectField label="Gateway" value={d.gateway} disabled={disabled} onChange={(gateway) => set({ gateway })}
              options={[{ value: "SIMULATED", label: "Simulated (training: no money moves)" }, { value: "PAYSTACK", label: "Paystack" }]} />
            {d.gateway === "PAYSTACK" ? (
              <>
                <SelectField label="Mode" value={d.paystackEnvironment} disabled={disabled} onChange={(paystackEnvironment) => set({ paystackEnvironment })}
                  options={[{ value: "TEST", label: "Test (sk_test_ keys)" }, { value: "LIVE", label: "Live (sk_live_ keys: real money)" }]} />
                <div className="grid gap-4 sm:grid-cols-2">
                  <TextField label="Public key" value={d.paystackPublicKey} disabled={disabled} maxLength={255} placeholder="pk_test_…"
                    onChange={(paystackPublicKey) => set({ paystackPublicKey })} />
                  <SecretField label="Secret key" isSet={view.paystackSecretKeySet} value={d.paystackSecretKey} clear={d.clearPaystackSecretKey}
                    disabled={disabled} onChange={(paystackSecretKey) => set({ paystackSecretKey })}
                    onClear={(clearPaystackSecretKey) => set({ clearPaystackSecretKey })}
                    hint="From the Paystack dashboard (Settings > API keys). Stored encrypted; also used for payroll payouts." />
                </div>
                <fieldset className="grid gap-2">
                  <legend className="field-label">Channels offered at checkout</legend>
                  <div className="flex flex-wrap gap-4">
                    {PAYSTACK_CHANNELS.map((channel) => (
                      <label key={channel} className="flex items-center gap-2">
                        <input type="checkbox" disabled={disabled} checked={d.onlineChannels.includes(channel)}
                          onChange={(e) => set({ onlineChannels: e.target.checked ? [...d.onlineChannels, channel] : d.onlineChannels.filter((c) => c !== channel) })} />
                        {CHANNEL_LABELS[channel]}
                      </label>
                    ))}
                  </div>
                </fieldset>
                <TextField label="Return page after payment (optional)" type="url" value={d.callbackUrl} disabled={disabled} maxLength={500}
                  placeholder="https://…" onChange={(callbackUrl) => set({ callbackUrl })} />
                <div className="field">
                  <span className="field-label">Webhook URL</span>
                  <code className="input select-all">{view.webhookUrl}</code>
                  <span className="field-hint">Paste this into Paystack (Settings &gt; API keys &amp; webhooks) so payments are confirmed even if the customer closes the page.</span>
                </div>
              </>
            ) : null}
            <NumberField label="Re-check unconfirmed payments after" suffix="minutes" value={d.pendingCheckAfterMinutes} min={1} max={1440}
              disabled={disabled} onChange={(pendingCheckAfterMinutes) => set({ pendingCheckAfterMinutes })}
              hint="Payments still waiting this long are verified with the gateway: never charged again." />
          </Panel>
        </>
      )}
    </SettingsForm>
  );
}
