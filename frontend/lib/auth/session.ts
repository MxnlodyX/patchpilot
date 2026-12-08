import "server-only";

import { cookies } from "next/headers";
import { cache } from "react";
import { publicApiBaseUrl } from "../api/base-url";

type SessionStatus = "authenticated" | "unauthenticated" | "unavailable";

export const getSessionStatus = cache(async (): Promise<SessionStatus> => {
  const session = (await cookies()).get("PATCHPILOT_USER_SESSION");
  if (!session?.value) return "unauthenticated";

  const apiBaseUrl = process.env.API_BASE_URL?.replace(/\/+$/, "") || publicApiBaseUrl;
  const response = await fetch(`${apiBaseUrl}/api/auth/me`, {
    headers: { Cookie: `${session.name}=${encodeURIComponent(session.value)}` },
    cache: "no-store",
    redirect: "error",
    signal: AbortSignal.timeout(10_000),
  }).catch(() => undefined);

  if (response?.status === 200) return "authenticated";
  if (response?.status === 401) return "unauthenticated";
  return "unavailable";
});
