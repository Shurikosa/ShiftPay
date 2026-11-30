import { createContext, useContext, useEffect, useRef, useState, type ReactNode } from "react";

type RetryKey = "register" | "confirm" | "resend" | `resend:${string}`;
type RequestKey = "register" | `verify:${string}`;
type RequestAction = "register" | "confirm" | "resend";
type PublicAuthRequests = {
  retrySeconds: (key: RetryKey) => number;
  startCooldown: (key: RetryKey, seconds: number) => void;
  pendingAction: (key: RequestKey) => RequestAction | null;
  beginRequest: (key: RequestKey, action: RequestAction) => boolean;
  finishRequest: (key: RequestKey) => void;
};

const PublicAuthRequestsContext = createContext<PublicAuthRequests | null>(null);

export const resendCooldownSeconds = 60;

export function resendCooldownKey(email: string): RetryKey {
  return `resend:${email.toLowerCase()}`;
}

export function verificationRequestKey(email: string): RequestKey {
  return `verify:${email.toLowerCase()}`;
}

export function PublicAuthRequestsProvider({ children }: { children: ReactNode }) {
  const [deadlines, setDeadlines] = useState(() => new Map<RetryKey, number>());
  const [now, setNow] = useState(Date.now);
  const [pending, setPending] = useState(() => new Map<RequestKey, RequestAction>());
  const pendingRef = useRef(pending);
  const running = [...deadlines.values()].some((deadline) => deadline > now);

  useEffect(() => {
    if (!running) return;

    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [running]);

  const retrySeconds = (key: RetryKey) =>
    Math.max(0, Math.ceil(((deadlines.get(key) ?? 0) - now) / 1000));

  const startCooldown = (key: RetryKey, seconds: number) => {
    if (seconds <= 0) return;

    const startedAt = Date.now();
    setNow(startedAt);
    setDeadlines((previous) => {
      const next = new Map([...previous].filter(([, deadline]) => deadline > startedAt));
      next.set(key, Math.max(next.get(key) ?? 0, startedAt + seconds * 1000));
      return next;
    });
  };

  const beginRequest = (key: RequestKey, action: RequestAction) => {
    if (pendingRef.current.has(key)) return false;

    const next = new Map(pendingRef.current).set(key, action);
    pendingRef.current = next;
    setPending(next);
    return true;
  };

  const finishRequest = (key: RequestKey) => {
    const next = new Map(pendingRef.current);
    next.delete(key);
    pendingRef.current = next;
    setPending(next);
  };

  const pendingAction = (key: RequestKey) => pending.get(key) ?? null;

  return (
    <PublicAuthRequestsContext.Provider value={{ retrySeconds, startCooldown, pendingAction, beginRequest, finishRequest }}>
      {children}
    </PublicAuthRequestsContext.Provider>
  );
}

export function usePublicAuthRequests(): PublicAuthRequests {
  const requests = useContext(PublicAuthRequestsContext);
  if (requests === null) throw new Error("PublicAuthRequestsProvider is required.");
  return requests;
}
