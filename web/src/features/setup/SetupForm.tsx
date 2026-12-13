"use client";

import { useState } from "react";
import { Icon } from "@/components/Icon";
import { Spinner } from "@/components/Spinner";
import type { SetupPayload, SetupStatus } from "@/lib/apiClient";

export type SetupFields = {
  token: string;
  name: string;
  phone: string;
  email: string;
  password: string;
  confirm: string;
  restaurantName: string;
  restaurantAddress: string;
  restaurantPhone: string;
  currency: string;
  branchCode: string;
  branchName: string;
};

export const EMPTY_SETUP: SetupFields = {
  token: "", name: "", phone: "", email: "", password: "", confirm: "",
  restaurantName: "", restaurantAddress: "", restaurantPhone: "", currency: "GHS", branchCode: "", branchName: "",
};

/** Same password rule as the server: 10+ characters with letters and numbers. */
export function validateSetup(f: SetupFields, mode: SetupStatus["mode"]): Partial<Record<keyof SetupFields, string>> {
  const e: Partial<Record<keyof SetupFields, string>> = {};
  if (!f.token.trim()) e.token = "Enter the setup token";
  if (!f.name.trim()) e.name = "Enter the administrator's name";
  if (!/^\+?[0-9 ]{9,16}$/.test(f.phone.trim())) e.phone = "Enter a phone number, e.g. +233 20 000 0000";
  if (f.email.trim() && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(f.email.trim())) e.email = "Enter a valid email address";
  if (!/^(?=.*[A-Za-z])(?=.*\d).{10,128}$/.test(f.password)) e.password = "At least 10 characters, with letters and numbers";
  if (f.confirm !== f.password) e.confirm = "The passwords do not match";
  if (mode === "INITIAL" && !f.restaurantName.trim()) e.restaurantName = "Enter the restaurant's name";
  const branchStarted = f.branchCode.trim() || f.branchName.trim();
  if (branchStarted && !/^[A-Za-z0-9_-]{1,30}$/.test(f.branchCode.trim())) e.branchCode = "Letters, numbers, - and _ only";
  if (branchStarted && !f.branchName.trim()) e.branchName = "Enter the branch name";
  return e;
}

export function toSetupPayload(f: SetupFields): SetupPayload {
  const blank = (v: string) => (v.trim() ? v.trim() : undefined);
  return {
    admin: { name: f.name.trim(), phone: f.phone.replace(/\s+/g, ""), email: blank(f.email), password: f.password },
    restaurant: f.restaurantName.trim()
      ? { name: f.restaurantName.trim(), address: blank(f.restaurantAddress), phone: blank(f.restaurantPhone), currency: blank(f.currency) }
      : undefined,
    branch: f.branchCode.trim() ? { code: f.branchCode.trim().toUpperCase(), name: f.branchName.trim() } : undefined,
  };
}

type Props = {
  status: SetupStatus;
  onSubmit: (token: string, payload: SetupPayload) => Promise<void>;
};

export function SetupForm({ status, onSubmit }: Props) {
  const [fields, setFields] = useState<SetupFields>(EMPTY_SETUP);
  const [errors, setErrors] = useState<Partial<Record<keyof SetupFields, string>>>({});
  const [error, setError] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const recovery = status.mode === "RECOVERY";

  function set<K extends keyof SetupFields>(key: K, value: string) {
    setFields((current) => ({ ...current, [key]: value }));
  }

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const found = validateSetup(fields, status.mode);
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    setSubmitting(true);
    setError("");
    try {
      await onSubmit(fields.token.trim(), toSetupPayload(fields));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Setup failed");
    } finally {
      setSubmitting(false);
    }
  }

  function field(key: keyof SetupFields, label: string, props: React.InputHTMLAttributes<HTMLInputElement> = {}) {
    const id = `setup-${key}`;
    return (
      <label className="field" htmlFor={id}>
        <span className="field-label">{label}</span>
        <input
          id={id}
          className="input"
          value={fields[key]}
          onChange={(event) => set(key, event.target.value)}
          aria-invalid={errors[key] ? true : undefined}
          aria-describedby={errors[key] ? `${id}-error` : undefined}
          {...props}
        />
        {errors[key] ? <span id={`${id}-error`} className="field-error" role="alert">{errors[key]}</span> : null}
      </label>
    );
  }

  return (
    <form className="grid gap-6" onSubmit={handleSubmit} noValidate>
      <fieldset className="grid gap-4">
        <legend className="heading-md mb-1">Setup token</legend>
        <p className="text-sm text-ink-soft">
          {status.tokenConfigured
            ? "Use the SETUP_TOKEN value configured on the server."
            : "Copy the one-time token printed in the server log when the backend started."}
        </p>
        {field("token", "Setup token", { autoComplete: "off", spellCheck: false })}
      </fieldset>

      <fieldset className="grid gap-4">
        <legend className="heading-md mb-1">Administrator</legend>
        {field("name", "Full name", { autoComplete: "name" })}
        <div className="grid gap-4 sm:grid-cols-2">
          {field("phone", "Phone number (used to sign in)", { inputMode: "tel", autoComplete: "tel", placeholder: "+233 20 000 0000" })}
          {field("email", "Email (optional)", { type: "email", autoComplete: "email" })}
        </div>
        <div className="grid gap-4 sm:grid-cols-2">
          {field("password", "Password", { type: "password", autoComplete: "new-password" })}
          {field("confirm", "Confirm password", { type: "password", autoComplete: "new-password" })}
        </div>
      </fieldset>

      {!recovery ? (
        <fieldset className="grid gap-4">
          <legend className="heading-md mb-1">Restaurant</legend>
          {field("restaurantName", "Restaurant name")}
          <div className="grid gap-4 sm:grid-cols-[1fr_1fr_120px]">
            {field("restaurantAddress", "Address (optional)")}
            {field("restaurantPhone", "Phone (optional)", { inputMode: "tel" })}
            {field("currency", "Currency")}
          </div>
          <p className="text-sm text-ink-soft">First branch (optional, you can add branches later)</p>
          <div className="grid gap-4 sm:grid-cols-[160px_1fr]">
            {field("branchCode", "Branch code", { placeholder: "OSU" })}
            {field("branchName", "Branch name", { placeholder: "Osu" })}
          </div>
        </fieldset>
      ) : null}

      {error ? (
        <p className="alert alert-danger" role="alert">
          <Icon name="alert" size={18} className="mt-0.5 shrink-0" />
          {error}
        </p>
      ) : null}

      <button className="btn btn-primary btn-lg btn-block" disabled={submitting}>
        {submitting ? <Spinner className="text-current" /> : null}
        {submitting ? "Creating administrator…" : recovery ? "Create recovery administrator" : "Create administrator"}
      </button>
    </form>
  );
}
