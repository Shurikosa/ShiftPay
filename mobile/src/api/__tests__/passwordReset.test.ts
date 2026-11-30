import { confirmPasswordReset, requestPasswordReset } from "../auth";

jest.mock("../../config/env", () => ({
  config: { apiBaseUrl: "http://localhost:8080" }
}));

function response(status: number, body?: unknown, retryAfter?: string): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: { get: (name: string) => name === "Retry-After" ? retryAfter ?? null : null },
    text: async () => body === undefined ? "" : JSON.stringify(body)
  } as Response;
}

describe("public password reset API", () => {
  const fetchMock = jest.fn();

  beforeEach(() => {
    fetchMock.mockReset();
    globalThis.fetch = fetchMock;
  });

  it("uses public request and confirm DTOs without authorization or a session response", async () => {
    const accepted = {
      requestId: "reset-1",
      message: "If this address can be recovered, check your email for a code."
    };
    fetchMock.mockResolvedValueOnce(response(202, accepted)).mockResolvedValueOnce(response(204));

    await expect(requestPasswordReset({ email: "worker@example.com" })).resolves.toEqual(accepted);
    await expect(confirmPasswordReset({ requestId: "reset-1", code: "483921", newPassword: "new-password" })).resolves.toBeUndefined();

    expect(fetchMock.mock.calls.map(([url, options]) => [url, options.method, options.body])).toEqual([
      ["http://localhost:8080/api/v1/auth/password-reset/request", "POST", JSON.stringify({ email: "worker@example.com" })],
      ["http://localhost:8080/api/v1/auth/password-reset/confirm", "POST", JSON.stringify({ requestId: "reset-1", code: "483921", newPassword: "new-password" })]
    ]);
    for (const [, options] of fetchMock.mock.calls) {
      expect(options.headers.Authorization).toBeUndefined();
    }
  });

  it("preserves Retry-After and machine-readable attempt and terminal codes", async () => {
    fetchMock
      .mockResolvedValueOnce(response(429, { status: 429, error: "Too Many Requests", message: "Please try again later.", code: "PASSWORD_RESET_RATE_LIMITED" }, "61"))
      .mockResolvedValueOnce(response(400, { status: 400, error: "Bad Request", message: "Invalid code", code: "PASSWORD_RESET_CODE_INVALID", attemptsRemaining: 4 }))
      .mockResolvedValueOnce(response(409, { status: 409, error: "Conflict", message: "Exhausted", code: "PASSWORD_RESET_ATTEMPTS_EXHAUSTED", attemptsRemaining: 0 }));

    await expect(requestPasswordReset({ email: "worker@example.com" })).rejects.toMatchObject({ status: 429, retryAfterSeconds: 61, details: { code: "PASSWORD_RESET_RATE_LIMITED" } });
    await expect(confirmPasswordReset({ requestId: "r", code: "000000", newPassword: "new-password" })).rejects.toMatchObject({ status: 400, details: { attemptsRemaining: 4 } });
    await expect(confirmPasswordReset({ requestId: "r", code: "000000", newPassword: "new-password" })).rejects.toMatchObject({ status: 409, retryAfterSeconds: undefined, details: { attemptsRemaining: 0 } });
  });
});
