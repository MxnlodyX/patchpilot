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

export async function postAuthenticated(path: `/api/${string}`, signal: AbortSignal, body?: object) {
  const csrfResponse = await fetchAuthenticated("/api/auth/csrf", { signal });
  if (!csrfResponse) return null;
  if (!csrfResponse.ok) throw new Error("Could not prepare the request. Please try again.");

  const { headerName, token } = await csrfResponse.json() as { headerName: string; token: string };
  const headers = new Headers({ [headerName]: token });
  if (body !== undefined) headers.set("Content-Type", "application/json");
  return fetchAuthenticated(path, {
    method: "POST",
    headers,
    signal,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}
