import "server-only";

import { cookies } from "next/headers";
import { cache } from "react";
import { publicApiBaseUrl } from "../api/base-url";

export type AccountProfile = { name: string | null; username: string | null; avatarUrl: string | null };

type Session = { status: "authenticated"; profile: AccountProfile } | { status: "unauthenticated" | "unavailable" };

export const getSession = cache(async (): Promise<Session> => {
  const session = (await cookies()).get("PATCHPILOT_USER_SESSION");
  if (!session?.value) return { status: "unauthenticated" };

  const apiBaseUrl = process.env.API_BASE_URL?.replace(/\/+$/, "") || publicApiBaseUrl;
  const response = await fetch(`${apiBaseUrl}/api/auth/me`, {
    headers: { Cookie: `${session.name}=${encodeURIComponent(session.value)}` },
    cache: "no-store",
    redirect: "error",
    signal: AbortSignal.timeout(10_000),
  }).catch(() => undefined);

  if (response?.ok) {
    const profile: Partial<AccountProfile> | null = await response.json().catch(() => null);
    return {
      status: "authenticated",
      profile: {
        name: typeof profile?.name === "string" ? profile.name.trim() || null : null,
        username: typeof profile?.username === "string" ? profile.username.trim() || null : null,
        avatarUrl: typeof profile?.avatarUrl === "string" && profile.avatarUrl.startsWith("https://avatars.githubusercontent.com/")
          ? profile.avatarUrl : null,
      },
    };
  }
  return { status: response?.status === 401 ? "unauthenticated" : "unavailable" };
});
