import { confirmRegistrationEmail, loginUser, registerUser, resendRegistrationEmail } from "../auth";

jest.mock("../../config/env", () => ({
  config: { apiBaseUrl: "http://localhost:8080" }
}));

const email = "worker@example.com";
const confirmation = { email, code: "012345" };
const registration = { email, password: "password123", firstName: "A", lastName: "B", role: "WORKER" } as const;

function response(status: number, body?: unknown, retryAfter?: string): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: { get: (name: string) => name === "Retry-After" ? retryAfter ?? null : null },
    text: async () => body === undefined ? "" : JSON.stringify(body)
  } as Response;
}

describe("public registration email verification API", () => {
  const fetchMock = jest.fn();
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    fetchMock.mockReset();
    globalThis.fetch = fetchMock;
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
  });

  it("posts the public DTOs and parses generic 202 and empty 204 responses", async () => {
    const accepted = { message: "If verification is pending, check your email for a code." };
    fetchMock.mockResolvedValueOnce(response(202, accepted)).mockResolvedValueOnce(response(204));

    await expect(resendRegistrationEmail({ email })).resolves.toEqual(accepted);
    await expect(confirmRegistrationEmail(confirmation)).resolves.toBeUndefined();

    expect(fetchMock.mock.calls).toEqual([
      ["http://localhost:8080/api/v1/auth/email-verification/resend", {
        method: "POST",
        headers: { Accept: "application/json", "Content-Type": "application/json" },
        body: JSON.stringify({ email })
      }],
      ["http://localhost:8080/api/v1/auth/email-verification/confirm", {
        method: "POST",
        headers: { Accept: "application/json", "Content-Type": "application/json" },
        body: JSON.stringify(confirmation)
      }]
    ]);
  });

  it("requires the contracted success statuses before completing either operation", async () => {
    fetchMock.mockResolvedValueOnce(response(200)).mockResolvedValueOnce(response(204));

    await expect(confirmRegistrationEmail(confirmation)).rejects.toMatchObject({
      status: 200,
      message: "Unexpected response from the server. Please try again."
    });
    await expect(resendRegistrationEmail({ email })).rejects.toMatchObject({ status: 204 });
  });

  it("returns the registered user from 201 with no session data", async () => {
    const user = { email, id: 1, firstName: "A", lastName: "B", role: "WORKER", company: null };
    fetchMock.mockResolvedValueOnce(response(201, user));

    await expect(registerUser(registration)).resolves.toEqual(user);
  });

  it.each([
    [400, "EMAIL_VERIFICATION_CODE_INVALID", 2],
    [409, "EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED", 0],
    [410, "EMAIL_VERIFICATION_CODE_EXPIRED", undefined]
  ])("preserves HTTP %s, %s and the server attempt count", async (status, code, attemptsRemaining) => {
    fetchMock.mockResolvedValueOnce(response(status, { status, code, message: "Request failed", attemptsRemaining }));

    await expect(confirmRegistrationEmail(confirmation)).rejects.toMatchObject({
      status,
      retryAfterSeconds: undefined,
      details: attemptsRemaining === undefined ? { code } : { code, attemptsRemaining }
    });
  });

  it.each([
    ["EMAIL_VERIFICATION_RATE_LIMITED", () => resendRegistrationEmail({ email })],
    ["EMAIL_VERIFICATION_RATE_LIMITED", () => confirmRegistrationEmail(confirmation)],
    ["REGISTRATION_RATE_LIMITED", () => registerUser(registration)]
  ])("preserves %s and whole-second Retry-After", async (code, request) => {
    fetchMock.mockResolvedValueOnce(response(429, { status: 429, code, message: "Please try again later." }, "67"));

    await expect(request()).rejects.toMatchObject({ status: 429, retryAfterSeconds: 67, details: { code } });
  });

  it("preserves duplicate registration and unverified login machine-readable errors", async () => {
    fetchMock
      .mockResolvedValueOnce(response(409, { status: 409, code: "EMAIL_ALREADY_IN_USE", message: "Duplicate" }))
      .mockResolvedValueOnce(response(403, { status: 403, code: "EMAIL_NOT_VERIFIED", message: "Unverified" }))
      .mockResolvedValueOnce(response(401, { status: 401, message: "Invalid email or password" }));

    const credentials = { email, password: registration.password };
    await expect(registerUser(registration)).rejects.toMatchObject({ status: 409, details: { code: "EMAIL_ALREADY_IN_USE" } });
    await expect(loginUser(credentials)).rejects.toMatchObject({ status: 403, details: { code: "EMAIL_NOT_VERIFIED" } });
    await expect(loginUser(credentials)).rejects.toMatchObject({ status: 401, message: "Invalid email or password" });
  });
});
