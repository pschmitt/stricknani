import { ApiError, apiRequest } from "#lib/api.ts";

/** The app asking for access, as the server checked it. */
export interface ConsentInfo {
  client_name: string;
  /** The website vouching for the name; null when nobody does. */
  client_host: string | null;
  redirect_host: string;
  /** The answer goes to an app on this person's own computer. */
  local: boolean;
}

const PATH = "/api/v2/account/mcp-authorization";

function data(value: unknown): Record<string, unknown> {
  const inner =
    typeof value === "object" && value !== null && "data" in value
      ? value.data
      : null;
  if (typeof inner !== "object" || inner === null) throw invalid();
  return inner as Record<string, unknown>;
}

function invalid(): ApiError {
  return new ApiError(
    "The server returned an unexpected response.",
    0,
    "invalid_response",
  );
}

export async function getConsent(
  search: URLSearchParams,
  signal?: AbortSignal,
): Promise<ConsentInfo> {
  const info = data(await apiRequest(`${PATH}?${search}`, { signal }));
  const { client_name, client_host, redirect_host, local } = info;
  if (
    typeof client_name !== "string" ||
    !(client_host === null || typeof client_host === "string") ||
    typeof redirect_host !== "string" ||
    typeof local !== "boolean"
  )
    throw invalid();
  return { client_name, client_host, redirect_host, local };
}

/** Send the answer; resolves to the address that hands it to the app. */
export async function answerConsent(
  search: URLSearchParams,
  approve: boolean,
  csrfToken: string,
): Promise<string> {
  const { redirect_to } = data(
    await apiRequest(PATH, {
      method: "POST",
      csrfToken,
      body: { request: Object.fromEntries(search), approve },
    }),
  );
  if (typeof redirect_to !== "string" || !/^https?:\/\//.test(redirect_to))
    throw invalid();
  return redirect_to;
}
