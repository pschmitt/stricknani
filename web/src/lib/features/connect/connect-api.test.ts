import { beforeEach, describe, expect, it, vi } from "vitest";

const api = vi.hoisted(() => ({ apiRequest: vi.fn() }));
vi.mock("#lib/api.ts", () => ({
  apiRequest: api.apiRequest,
  ApiError: class extends Error {},
}));

import { answerConsent, getConsent } from "./connect-api.ts";

const search = new URLSearchParams({ client_id: "dcr.x", state: "a b&c" });

describe("connect API", () => {
  beforeEach(() => api.apiRequest.mockReset());

  it("passes the request on unchanged and reads who is asking", async () => {
    const info = {
      client_name: "Knit Bot",
      client_host: null,
      redirect_host: "127.0.0.1",
      local: true,
    };
    api.apiRequest.mockResolvedValueOnce({ data: info });
    await expect(getConsent(search)).resolves.toEqual(info);
    expect(api.apiRequest.mock.calls[0]?.[0]).toBe(
      "/api/v2/account/mcp-authorization?client_id=dcr.x&state=a+b%26c",
    );
  });

  it("sends the answer with the CSRF token", async () => {
    api.apiRequest.mockResolvedValueOnce({
      data: { redirect_to: "http://127.0.0.1:1/cb?code=x" },
    });
    await expect(answerConsent(search, true, "csrf")).resolves.toBe(
      "http://127.0.0.1:1/cb?code=x",
    );
    expect(api.apiRequest).toHaveBeenCalledWith(
      "/api/v2/account/mcp-authorization",
      {
        method: "POST",
        csrfToken: "csrf",
        body: {
          request: { client_id: "dcr.x", state: "a b&c" },
          approve: true,
        },
      },
    );
  });

  it("never follows an address that is not a web page", async () => {
    api.apiRequest.mockResolvedValueOnce({
      data: { redirect_to: "javascript:alert(1)" },
    });
    await expect(answerConsent(search, true, "csrf")).rejects.toThrow();
  });
});
