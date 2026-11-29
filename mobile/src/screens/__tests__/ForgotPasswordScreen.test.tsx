import type { ComponentProps } from "react";
import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { AccessibilityInfo, ScrollView, TextInput } from "react-native";
import { confirmPasswordReset, requestPasswordReset } from "../../api/auth";
import { ApiError } from "../../api/errors";
import { Button } from "../../components/Button";
import { FormField } from "../../components/FormField";
import { Screen } from "../../components/Screen";
import { ScreenHeader } from "../../components/ScreenHeader";
import { StateMessage } from "../../components/StateMessage";
import { ForgotPasswordScreen } from "../ForgotPasswordScreen";

jest.mock("@expo/vector-icons/Ionicons", () => {
  const React = jest.requireActual<typeof import("react")>("react");
  const { Text } = jest.requireActual<typeof import("react-native")>("react-native");
  return { __esModule: true, default: (props: Record<string, unknown>) => React.createElement(Text, props) };
});
jest.mock("../../api/auth", () => ({ requestPasswordReset: jest.fn(), confirmPasswordReset: jest.fn() }));

const request = jest.mocked(requestPasswordReset);
const confirm = jest.mocked(confirmPasswordReset);
const conditional = "If this address can be recovered, check your email for a code.";

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((res, rej) => { resolve = res; reject = rej; });
  return { promise, resolve, reject };
}

const popToTop = jest.fn();
const reset = jest.fn();
const navigation = {
  addListener: jest.fn(() => () => {}),
  popToTop,
  reset
};

function field(view: ReactTestRenderer, label: string) {
  return view.root.findAllByType(FormField).find((node) => node.props.label === label)!;
}
function button(view: ReactTestRenderer, label: string) {
  return view.root.findAllByType(Button).find((node) => node.props.label === label)!;
}
async function renderScreen() {
  let view!: ReactTestRenderer;
  await act(async () => {
    view = create(<ForgotPasswordScreen {...({ navigation, route: { key: "reset", name: "ForgotPassword" } } as unknown as ComponentProps<typeof ForgotPasswordScreen>)} />);
  });
  return view;
}
async function enter(view: ReactTestRenderer, label: string, value: string) {
  await act(async () => field(view, label).props.onChangeText(value));
}
async function press(view: ReactTestRenderer, label: string) {
  await act(async () => {
    button(view, label).props.onPress();
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
  });
}
async function accepted(view: ReactTestRenderer, email = "worker@example.com", id = "id-1") {
  request.mockResolvedValueOnce({ requestId: id, message: conditional });
  await enter(view, "Email", email);
  await press(view, "Request code");
}
function apiError(status: number, code: string, attemptsRemaining?: number, retryAfterSeconds?: number) {
  return new ApiError("Generic error", status, { status, error: "Error", message: "Generic error", code, attemptsRemaining }, retryAfterSeconds);
}

describe("Forgot password screen", () => {
  beforeEach(() => {
    jest.useRealTimers();
    request.mockReset();
    confirm.mockReset();
    popToTop.mockReset();
    reset.mockReset();
    jest.spyOn(AccessibilityInfo, "announceForAccessibility").mockImplementation(() => {});
  });
  afterEach(() => jest.restoreAllMocks());

  it.each(["worker@example.com", "foreman@example.com"])("requests conditionally for %s with no role or session", async (email) => {
    const view = await renderScreen();
    expect(view.root.findByType(Screen).props.scroll).toBeUndefined();
    expect(view.root.findByType(ScrollView)).toBeTruthy();
    expect(view.root.findByType(ScreenHeader).props.backAction.label).toBe("Back to Login");
    await press(view, "Request code");
    expect(field(view, "Email").props.error).toContain("valid email");
    await accepted(view, email);
    expect(request).toHaveBeenCalledWith({ email });
    expect(view.root.findByType(StateMessage).props).toMatchObject({ title: conditional, message: "" });
    expect(JSON.stringify(view.toJSON())).not.toContain("A code was sent");
    expect(reset).not.toHaveBeenCalled();
    expect(confirm).not.toHaveBeenCalled();
    expect(field(view, "Recovery code").props.value).toBe("");
    expect(field(view, "New password").props.value).toBe("");
    act(() => view.unmount());
  });

  it("keeps the old request after a 429 resend, then replaces ownership on the next 202", async () => {
    jest.useFakeTimers().setSystemTime(new Date("2026-11-05T10:00:00Z"));
    const view = await renderScreen();
    await accepted(view);
    await enter(view, "Recovery code", "483921");
    await enter(view, "New password", "password-new");
    expect(button(view, "Resend code").props.disabled).toBe(true);
    act(() => jest.advanceTimersByTime(60_000));
    request.mockRejectedValueOnce(apiError(429, "PASSWORD_RESET_RATE_LIMITED", undefined, 42));
    await press(view, "Resend code");
    expect(view.root.findByType(StateMessage).props.message).toContain("42 seconds");
    expect(field(view, "Recovery code").props.value).toBe("483921");
    expect(field(view, "New password").props.value).toBe("password-new");
    act(() => jest.advanceTimersByTime(42_000));
    request.mockResolvedValueOnce({ requestId: "id-2", message: conditional });
    await press(view, "Resend code");
    expect(request).toHaveBeenLastCalledWith({ email: "worker@example.com" });
    expect(field(view, "Recovery code").props.value).toBe("");
    expect(field(view, "New password").props.value).toBe("");
    await enter(view, "Recovery code", "123456");
    await enter(view, "New password", "password-next");
    confirm.mockResolvedValueOnce(undefined);
    await press(view, "Reset password");
    expect(confirm).toHaveBeenCalledWith({ requestId: "id-2", code: "123456", newPassword: "password-next" });
    act(() => view.unmount());
    jest.useRealTimers();
  });

  it("clears secrets on invalid code, terminal fifth attempt, expiry, and new request", async () => {
    const view = await renderScreen();
    await accepted(view);
    await enter(view, "Recovery code", "000000");
    await enter(view, "New password", "password-new");
    confirm.mockRejectedValueOnce(apiError(400, "PASSWORD_RESET_CODE_INVALID", 4));
    await press(view, "Reset password");
    expect(field(view, "Recovery code").props.error).toContain("4 attempts remaining");
    expect(field(view, "Recovery code").props.value).toBe("");
    expect(field(view, "New password").props.value).toBe("");
    await enter(view, "Recovery code", "000000");
    await enter(view, "New password", "password-new");
    confirm.mockRejectedValueOnce(apiError(409, "PASSWORD_RESET_ATTEMPTS_EXHAUSTED", 0));
    await press(view, "Reset password");
    expect(view.root.findByType(StateMessage).props.message).toContain("Request a new code");
    expect(button(view, "Request a new code")).toBeTruthy();
    expect(JSON.stringify(view.toJSON())).not.toContain("seconds");
    await press(view, "Request a new code");
    expect(field(view, "Email").props.value).toBe("worker@example.com");
    request.mockResolvedValueOnce({ requestId: "id-2", message: conditional });
    await press(view, "Request code");
    await enter(view, "Recovery code", "000000");
    await enter(view, "New password", "password-new");
    confirm.mockRejectedValueOnce(apiError(410, "PASSWORD_RESET_REQUEST_EXPIRED"));
    await press(view, "Reset password");
    expect(button(view, "Request a new code")).toBeTruthy();
    expect(view.root.findAllByType(FormField).some((node) => node.props.label === "Recovery code")).toBe(false);
    act(() => view.unmount());
  });

  it("validates password, handles PASSWORD_UNCHANGED, and treats confirm timeout as uncertain", async () => {
    const view = await renderScreen();
    await accepted(view);
    await enter(view, "Recovery code", "123");
    await enter(view, "New password", "short");
    await press(view, "Reset password");
    expect(confirm).not.toHaveBeenCalled();
    expect(field(view, "Recovery code").props.error).toContain("six-digit");
    await enter(view, "Recovery code", "123456");
    await enter(view, "New password", "password-new");
    confirm.mockRejectedValueOnce(apiError(400, "PASSWORD_UNCHANGED"));
    await press(view, "Reset password");
    expect(field(view, "New password").props.error).toContain("different");
    expect(field(view, "New password").props.value).toBe("");
    await enter(view, "Recovery code", "123456");
    await enter(view, "New password", "other-password");
    confirm.mockRejectedValueOnce(new ApiError("Network error", 0));
    await press(view, "Reset password");
    expect(view.root.findByType(StateMessage).props.message).toContain("result is uncertain");
    expect(field(view, "Recovery code").props.value).toBe("");
    expect(field(view, "New password").props.value).toBe("");
    expect(button(view, "Reset password").props.disabled).toBe(true);
    expect(button(view, "Try logging in")).toBeTruthy();
    act(() => view.unmount());
  });

  it("blocks duplicate submit and ignores late results after Back", async () => {
    const pending = deferred<{ requestId: string; message: string }>();
    request.mockReturnValueOnce(pending.promise);
    const view = await renderScreen();
    await enter(view, "Email", "worker@example.com");
    await act(async () => {
      button(view, "Request code").props.onPress();
      button(view, "Request code").props.onPress();
      await Promise.resolve();
    });
    expect(request).toHaveBeenCalledTimes(1);
    expect(button(view, "Request code").props.loading).toBe(true);
    await act(async () => view.root.findByType(ScreenHeader).props.backAction.onPress());
    expect(popToTop).toHaveBeenCalledTimes(1);
    await act(async () => { pending.resolve({ requestId: "late", message: conditional }); await Promise.resolve(); });
    expect(confirm).not.toHaveBeenCalled();
    expect(reset).not.toHaveBeenCalled();
    act(() => view.unmount());
  });

  it("ignores a late confirm success after Back and never returns a success notice", async () => {
    const pending = deferred<void>();
    const view = await renderScreen();
    await accepted(view);
    await enter(view, "Recovery code", "483921");
    await enter(view, "New password", "new-password");
    confirm.mockReturnValueOnce(pending.promise);
    await press(view, "Reset password");
    expect(button(view, "Reset password").props.loading).toBe(true);
    await act(async () => view.root.findByType(ScreenHeader).props.backAction.onPress());
    expect(popToTop).toHaveBeenCalledTimes(1);
    await act(async () => { pending.resolve(); await Promise.resolve(); });
    expect(reset).not.toHaveBeenCalled();
    act(() => view.unmount());
  });

  it("shows network ambiguity on the email request and never claims delivery", async () => {
    request.mockRejectedValueOnce(new ApiError("Network error", 0));
    const view = await renderScreen();
    await enter(view, "Email", "worker@example.com");
    await press(view, "Request code");
    expect(view.root.findByType(StateMessage).props.message).toContain("may have reached");
    expect(field(view, "Email").props.value).toBe("worker@example.com");
    expect(view.root.findAllByType(TextInput)).toHaveLength(1);
    act(() => view.unmount());
  });
});
