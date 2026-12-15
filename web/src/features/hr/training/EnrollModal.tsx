"use client";

import { useEffect, useState } from "react";
import { Modal } from "@/components/Modal";
import { useStaffSession } from "@/components/SessionProvider";
import { useHrAccess } from "@/features/hr/HrAccessContext";
import { errorMessage } from "@/features/hr/ui";
import { getBranches, type BranchRecord } from "@/lib/apiClient";
import { getDepartments, listEmployees, type Department, type EmployeeSummary } from "@/lib/hrApi";
import { enroll, type EnrollResult } from "@/lib/trainingApi";

/** Assign employees to a course: individually, a whole department, or a whole branch. */
export function EnrollModal({ courseId, onClose, onDone }: { courseId: string; onClose: () => void; onDone: (r: EnrollResult) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const { access } = useHrAccess();
  const [mode, setMode] = useState<"employees" | "department" | "branch">("employees");
  const [employees, setEmployees] = useState<EmployeeSummary[]>([]);
  const [departments, setDepartments] = useState<Department[]>([]);
  const [branches, setBranches] = useState<BranchRecord[]>([]);
  const [search, setSearch] = useState("");
  const [picked, setPicked] = useState<Set<string>>(new Set());
  const [override, setOverride] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    authenticatedFetch((s) => getDepartments(s)).then(setDepartments).catch(() => setDepartments([]));
    authenticatedFetch((s) => getBranches(s)).then((list) => setBranches(list.filter((b) => b.active && (access?.allBranches || access?.branchIds.includes(b.id))))).catch(() => setBranches([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Search on the server, so large directories are not cut at one page.
  useEffect(() => {
    const timer = setTimeout(() => {
      authenticatedFetch((s) => listEmployees(s, { status: "ACTIVE", q: search || undefined, size: 100 }))
        .then((p) => setEmployees(p.items)).catch(() => setEmployees([]));
    }, 250);
    return () => clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [search]);

  function toggle(value: string) {
    setPicked((current) => {
      const next = new Set(current);
      if (next.has(value)) next.delete(value); else next.add(value);
      return next;
    });
  }

  async function submit() {
    if (picked.size === 0) { setError("Choose at least one"); return; }
    setBusy(true);
    setError("");
    const ids = [...picked];
    try {
      onDone(await authenticatedFetch((s) => enroll(s, courseId, {
        ...(mode === "employees" ? { employeeIds: ids } : mode === "department" ? { departmentIds: ids } : { branchIds: ids }),
        overridePrerequisite: override,
      })));
    } catch (err) {
      setError(errorMessage(err, "Could not assign the course"));
    } finally {
      setBusy(false);
    }
  }

  const list: { id: string; label: string; meta?: string | null }[] = mode === "employees"
    ? employees.map((e) => ({ id: e.id, label: e.fullName, meta: [e.departmentName, e.primaryBranchName].filter(Boolean).join(" · ") }))
    : mode === "department" ? departments.filter((d) => d.active).map((d) => ({ id: d.id, label: d.name }))
    : branches.map((b) => ({ id: b.id, label: b.name }));

  return (
    <Modal open title="Assign employees" onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Cancel</button>
          <button type="button" className="btn btn-primary btn-md" disabled={busy || picked.size === 0} onClick={submit}>Assign {picked.size > 0 ? picked.size : ""}</button>
        </div>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <div className="segmented" role="tablist">
          {(["employees", "department", "branch"] as const).map((m) => (
            <button key={m} type="button" role="tab" aria-selected={mode === m} onClick={() => { setMode(m); setPicked(new Set()); }}>
              {m === "employees" ? "Employees" : m === "department" ? "By department" : "By branch"}
            </button>
          ))}
        </div>
        <p className="text-xs text-ink-muted">Active staff in branches you manage are given a place. Anyone already on the course, or over the course&apos;s limit, is skipped and listed.</p>
        {mode === "employees" ? <input className="input" placeholder="Search employees" value={search} onChange={(e) => setSearch(e.target.value)} /> : null}
        <ul className="grid max-h-72 gap-1 overflow-y-auto">
          {list.map((item) => (
            <li key={item.id}>
              <label className="flex items-center gap-2 rounded-md px-2 py-1.5 text-sm hover:bg-sunken">
                <input type="checkbox" checked={picked.has(item.id)} onChange={() => toggle(item.id)} />
                <span>{item.label}{item.meta ? <span className="ml-1 text-xs text-ink-muted">{item.meta}</span> : null}</span>
              </label>
            </li>
          ))}
          {list.length === 0 ? <li className="text-sm text-ink-soft">Nothing to choose.</li> : null}
        </ul>
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={override} onChange={(e) => setOverride(e.target.checked)} /> Assign even if the required course has not been completed</label>
      </div>
    </Modal>
  );
}
