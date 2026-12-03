"use client";

import { useCallback, useEffect, useRef, useState } from "react";

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

export async function api<T = unknown>(path: string, init?: { method?: string; body?: unknown }): Promise<T> {
  const res = await fetch(`/api${path}`, {
    method: init?.method ?? (init?.body !== undefined ? "POST" : "GET"),
    headers: init?.body !== undefined ? { "content-type": "application/json" } : undefined,
    body: init?.body !== undefined ? JSON.stringify(init.body) : undefined,
    cache: "no-store",
  });
  if (res.status === 401 || (res.status === 403 && res.headers.get("x-zentra-auth") && !(await isSignedIn()))) {
    window.location.href = "/?expired=1";
    throw new ApiError(401, "Your session ended. Sign in again.");
  }
  const text = await res.text();
  const data = text ? safeJson(text) : null;
  if (!res.ok) {
    const msg = (data && (data.detail || data.message)) || `Request failed (${res.status})`;
    throw new ApiError(res.status, msg);
  }
  return data as T;
}

async function isSignedIn() {
  const s = await fetch("/api/session").then((r) => r.json()).catch(() => null);
  return !!s?.role;
}

function safeJson(t: string) {
  try {
    return JSON.parse(t);
  } catch {
    return { detail: t.slice(0, 200) };
  }
}

/** Small data hook: loads on mount and when the path changes, exposes reload for after mutations. */
export function useApi<T>(path: string | null) {
  const [data, setData] = useState<T | undefined>();
  const [error, setError] = useState<string | undefined>();
  const [loading, setLoading] = useState<boolean>(!!path);
  const seq = useRef(0);

  const load = useCallback(async () => {
    if (!path) return;
    const n = ++seq.current;
    setLoading(true);
    setError(undefined);
    try {
      const d = await api<T>(path);
      if (n === seq.current) setData(d);
    } catch (e) {
      if (n === seq.current) setError((e as Error).message);
    } finally {
      if (n === seq.current) setLoading(false);
    }
  }, [path]);

  useEffect(() => {
    load();
  }, [load]);

  return { data, error, loading, reload: load, setData };
}

export type Session = { role: "HR_ADMIN" | "MANAGER" | "EMPLOYEE" | null; name?: string; employeeId?: number | null };

export function useSession() {
  const [s, setS] = useState<Session | null>(null);
  useEffect(() => {
    fetch("/api/session", { cache: "no-store" })
      .then((r) => r.json())
      .then(setS)
      .catch(() => setS({ role: null }));
  }, []);
  return s;
}

export async function signInAs(role: "HR_ADMIN" | "MANAGER" | "EMPLOYEE") {
  const res = await fetch(`/api/session/demo/${role}`, { method: "POST" });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) throw new ApiError(res.status, body.detail || "Could not sign in.");
  return body as { role: string; name: string };
}

export function homeFor(role: string | null | undefined) {
  return role === "HR_ADMIN" ? "/dashboard" : role === "MANAGER" ? "/team" : "/me";
}

/** Asks the navigation to reload its counts after something was approved, sent or read. */
export function refreshInbox() {
  if (typeof window !== "undefined") window.dispatchEvent(new Event("zentra:inbox"));
}
