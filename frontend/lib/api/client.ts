import "client-only";

import { publicApiBaseUrl } from "./base-url";

export async function fetchAuthenticated(
  path: `/api/${string}`,
  options?: RequestInit,
): Promise<Response | null> {
  const response = await fetch(`${publicApiBaseUrl}${path}`, {
    cache: "no-store",
    ...options,
    credentials: "include",
  });

  if (response.status === 401) {
    if (!options?.signal?.aborted) window.location.replace("/");
    return null;
  }

  return response;
}
