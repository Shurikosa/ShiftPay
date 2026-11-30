import { createNavigationContainerRef } from "@react-navigation/native";
import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { confirmRegistrationEmail, loginUser, registerUser, resendRegistrationEmail } from "../../api/auth";
import { ApiError } from "../../api/errors";
import { Button } from "../../components/Button";
import { Feedback } from "../../components/Feedback";
import { FormField } from "../../components/FormField";
import { ScreenHeader } from "../../components/ScreenHeader";
import { SegmentedControl } from "../../components/SegmentedControl";
import { AuthProvider } from "../../context/AuthContext";
import { loadSession, saveSession } from "../../storage/sessionStorage";
import type { MobileRegistrationRole, User } from "../../types/auth";
import type { AuthStackParamList } from "../../types/navigation";
import { AppNavigator } from "../AppNavigator";

jest.mock("@expo/vector-icons/Ionicons", () => {
  const React = jest.requireActual<typeof import("react")>("react");
  const { Text } = jest.requireActual<typeof import("react-native")>("react-native");
  return { __esModule: true, default: (props: Record<string, unknown>) => React.createElement(Text, props) };
});
jest.mock("../../api/auth", () => ({
  confirmRegistrationEmail: jest.fn(),
  loginUser: jest.fn(),
  registerUser: jest.fn(),
  resendRegistrationEmail: jest.fn()
}));
jest.mock("../../storage/sessionStorage", () => ({
  loadSession: jest.fn(),
  saveSession: jest.fn()
}));

const email = "worker@example.com";
const password = "correct-password";
const conditional = "If verification is pending, check your email for a code.";
const account: User = { email, id: 1, firstName: "Alex", lastName: "Example", role: "WORKER", company: null };

const confirm = jest.mocked(confirmRegistrationEmail);
const login = jest.mocked(loginUser);
const register = jest.mocked(registerUser);
const resend = jest.mocked(resendRegistrationEmail);
const save = jest.mocked(saveSession);

function error(status: number, code: string, options?: { attempts?: number; retry?: number }): ApiError {
  return new ApiError(code, status, { status, code, error: code, message: code, attemptsRemaining: options?.attempts }, options?.retry);
}

describe("registration verification in the unauthenticated navigator", () => {
  let view: ReactTestRenderer | undefined;
  let ref: ReturnType<typeof createNavigationContainerRef<AuthStackParamList>>;

  const routeName = () => ref.getCurrentRoute()?.name;
  const button = (labelOrId: string) => view!.root.findAllByType(Button)
    .find((node) => node.props.label === labelOrId || node.props.testID === labelOrId)!;
  const field = (label: string) => view!.root.findAllByType(FormField)
    .filter((node) => node.props.label === label).at(-1)!;
  const feedback = () => view!.root.findAllByType(Feedback)
    .map((node) => node.props.message ?? node.props.title);

  async function press(labelOrId: string) {
    await act(async () => button(labelOrId).props.onPress());
  }

  async function enter(label: string, value: string) {
    await act(async () => field(label).props.onChangeText(value));
  }

  async function tick(seconds: number) {
    await act(async () => { jest.advanceTimersByTime(seconds * 1000); });
  }

  async function startRegistration(role: MobileRegistrationRole = "WORKER") {
    await press("create-account");
    await enter("First name", "Alex");
    await enter("Last name", "Example");
    await enter("Email", email);
    await enter("Password", password);
    const roleSelector = view!.root.findAllByType(SegmentedControl).find((node) => node.props.testID === "register-role-selector");
    await act(async () => roleSelector!.props.onChange(role));
  }

  async function startVerificationFromLogin(address = email) {
    login.mockRejectedValueOnce(error(403, "EMAIL_NOT_VERIFIED"));
    await enter("Email", address);
    await enter("Password", password);
    await press("login-submit");
    expect(routeName()).toBe("VerifyRegistrationEmail");
  }

  beforeEach(async () => {
    jest.resetAllMocks();
    jest.useFakeTimers();
    jest.mocked(loadSession).mockResolvedValue(null);
    ref = createNavigationContainerRef<AuthStackParamList>();
    await act(async () => {
      view = create(<AuthProvider><AppNavigator navigationRef={ref} /></AuthProvider>);
    });
    await act(async () => { jest.advanceTimersByTime(1); });
    expect(routeName()).toBe("Login");
  });

  afterEach(() => {
    act(() => view?.unmount());
    view = undefined;
    jest.useRealTimers();
  });

  it.each(["WORKER", "FOREMAN"] as const)("requires explicit login after %s registration and verification", async (role) => {
    await startRegistration(role);
    register.mockResolvedValueOnce({ ...account, role, email: "registered@example.com" });
    await press("register-submit");

    expect(register).toHaveBeenCalledWith({ email, password, firstName: "Alex", lastName: "Example", role });
    expect(routeName()).toBe("VerifyRegistrationEmail");
    expect(ref.getCurrentRoute()?.params).toEqual({ email: "registered@example.com" });
    expect(button("Resend code").props.disabled).toBe(true);
    expect(login).not.toHaveBeenCalled();
    expect(save).not.toHaveBeenCalled();

    await press("Verify email");
    expect(field("Verification code").props.error).toBe("Enter the six-digit code.");
    expect(confirm).not.toHaveBeenCalled();

    await enter("Verification code", "012345");
    confirm.mockResolvedValueOnce(undefined);
    await press("Verify email");

    expect(confirm).toHaveBeenCalledWith({ email: "registered@example.com", code: "012345" });
    expect(routeName()).toBe("Login");
    expect(ref.getRootState()?.routes.map(({ name }) => name)).toEqual(["Login"]);
    expect(field("Email").props.value).toBe("registered@example.com");
    expect(field("Password").props.value).toBe("");
    expect(feedback()).toContain("Log in to continue.");
    expect(login).not.toHaveBeenCalled();
    expect(save).not.toHaveBeenCalled();

    login.mockResolvedValueOnce({ accessToken: "explicit-session", tokenType: "Bearer", user: { ...account, role } });
    await enter("Password", password);
    await press("login-submit");
    expect(routeName()).toBe(role === "WORKER" ? "JoinCompany" : "CreateCompany");
    expect(save).toHaveBeenCalledTimes(1);
  });

  it("offers verification from duplicate registration and returns to the form with the password cleared", async () => {
    await startRegistration();
    register.mockRejectedValueOnce(error(409, "EMAIL_ALREADY_IN_USE"));
    await press("register-submit");

    expect(routeName()).toBe("Register");
    expect(feedback()).toContain("This email address is already registered. Please choose another.");
    await press("Verify this email");
    expect(routeName()).toBe("VerifyRegistrationEmail");
    expect(button("Resend code").props.disabled).toBe(false);

    const header = view!.root.findAllByType(ScreenHeader).find((node) => node.props.title === "Verify your email")!;
    await act(async () => header.props.backAction.onPress());
    expect(routeName()).toBe("Register");
    expect(field("Password").props.value).toBe("");
    await enter("Email", "another@example.com");
    expect(button("Verify this email")).toBeUndefined();
  });

  it("honors registration Retry-After while leaving Back available", async () => {
    await startRegistration();
    register.mockRejectedValueOnce(error(429, "REGISTRATION_RATE_LIMITED", { retry: 3 }));
    await press("register-submit");

    expect(feedback()).toContain("Too many registration attempts. Please try again later.");
    expect(button("register-submit").props.disabled).toBe(true);
    expect(button("register-back").props.disabled).toBeUndefined();
    await press("register-submit");
    await press("register-back");
    await startRegistration();
    await tick(2);
    expect(register).toHaveBeenCalledTimes(1);
    expect(button("register-submit").props.disabled).toBe(true);
    await tick(1);
    expect(button("register-submit").props.disabled).toBe(false);
  });

  it("keeps a late registration failure on the abandoned request after Back", async () => {
    await startRegistration();
    let fail!: (error: ApiError) => void;
    register.mockReturnValueOnce(new Promise<User>((_resolve, reject) => { fail = reject; }));
    await press("register-submit");

    await press("register-back");
    await press("create-account");
    expect(button("register-submit").props.loading).toBe(true);
    await press("register-submit");
    expect(register).toHaveBeenCalledTimes(1);
    await press("register-back");
    await act(async () => fail(error(409, "EMAIL_ALREADY_IN_USE")));

    expect(routeName()).toBe("Login");
    expect(feedback()).toEqual([]);
    expect(save).not.toHaveBeenCalled();
  });

  it("keeps Forgot password open when an earlier login returns 403", async () => {
    let fail!: (error: ApiError) => void;
    login.mockReturnValueOnce(new Promise((_resolve, reject) => { fail = reject; }));
    await enter("Email", email);
    await enter("Password", password);
    await press("login-submit");
    await press("forgot-password");
    await act(async () => fail(error(403, "EMAIL_NOT_VERIFIED")));

    expect(routeName()).toBe("ForgotPassword");
    act(() => ref.goBack());
    expect(routeName()).toBe("Login");
    expect(field("Password").props.value).toBe("");
  });

  it("opens the same code screen for 403, drops a late confirm on Back, and keeps 401 on Login", async () => {
    await startVerificationFromLogin();
    expect(login).toHaveBeenCalledWith({ email, password });
    expect(ref.getCurrentRoute()?.params).toEqual({ email });
    await enter("Verification code", "123456");

    let finish!: () => void;
    confirm.mockReturnValueOnce(new Promise<void>((resolve) => { finish = resolve; }));
    const verify = button("Verify email").props.onPress;
    await act(async () => {
      verify();
      verify();
      button("Resend code").props.onPress();
    });
    expect(confirm).toHaveBeenCalledTimes(1);
    expect(resend).not.toHaveBeenCalled();
    expect(button("Verify email").props.loading).toBe(true);
    expect(field("Verification code").props.value).toBe("");

    act(() => ref.goBack());
    await act(async () => finish());
    expect(routeName()).toBe("Login");
    expect(field("Password").props.value).toBe("");
    expect(feedback()).not.toContain("Log in to continue.");

    login.mockRejectedValueOnce(new ApiError("Invalid email or password", 401));
    await enter("Password", "incorrect-password");
    await press("login-submit");
    expect(routeName()).toBe("Login");
    expect(feedback()).toContain("Invalid email or password");
    expect(save).not.toHaveBeenCalled();
  });

  it("handles resend 429 and generic 202 with separate countdowns and one request per action", async () => {
    await startVerificationFromLogin();
    resend.mockRejectedValueOnce(error(429, "EMAIL_VERIFICATION_RATE_LIMITED", { retry: 67 }));
    await press("Resend code");
    expect(feedback()).toContain("Too many requests. Please try again later.");
    expect(button("Resend code").props.disabled).toBe(true);
    expect(button("Verify email").props.disabled).toBe(false);
    act(() => ref.goBack());
    await startVerificationFromLogin("another@example.com");
    expect(button("Resend code").props.disabled).toBe(true);
    await tick(66);
    expect(button("Resend code").props.disabled).toBe(true);
    await tick(1);

    resend.mockResolvedValueOnce({ message: conditional });
    const requestResend = button("Resend code").props.onPress;
    await act(async () => {
      requestResend();
      requestResend();
    });
    expect(resend.mock.calls).toEqual([[{ email }], [{ email: "another@example.com" }]]);
    expect(feedback()).toContain(conditional);
    act(() => ref.goBack());
    await startVerificationFromLogin("ANOTHER@example.com");
    await tick(59);
    expect(button("Resend code").props.disabled).toBe(true);
    await tick(1);
    expect(button("Resend code").props.disabled).toBe(false);
  });

  it("keeps a pending verification mutually exclusive with resend after reopening the same address", async () => {
    await startVerificationFromLogin();
    let finish!: () => void;
    confirm.mockReturnValueOnce(new Promise<void>((resolve) => { finish = resolve; }));
    await enter("Verification code", "123456");
    await press("Verify email");
    act(() => ref.goBack());
    await startVerificationFromLogin("WORKER@example.com");

    expect(button("Verify email").props.loading).toBe(true);
    expect(button("Resend code").props.disabled).toBe(true);
    expect(field("Verification code").props.value).toBe("");
    await press("Verify email");
    await press("Resend code");
    expect(confirm).toHaveBeenCalledTimes(1);
    expect(resend).not.toHaveBeenCalled();

    await act(async () => finish());
    expect(routeName()).toBe("VerifyRegistrationEmail");
    expect(button("Verify email").props.loading).toBe(false);
  });

  it("honors confirm Retry-After without treating it as exhaustion", async () => {
    await startVerificationFromLogin();
    confirm.mockRejectedValueOnce(error(429, "EMAIL_VERIFICATION_RATE_LIMITED", { retry: 4 }));
    await enter("Verification code", "123456");
    await press("Verify email");
    expect(button("Verify email").props.disabled).toBe(true);
    expect(button("Resend code").props.disabled).toBe(false);
    await tick(4);
    expect(button("Verify email").props.disabled).toBe(false);
  });

  it.each([
    [409, "EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED", "No attempts remain for this code. Request another code to continue."],
    [410, "EMAIL_VERIFICATION_CODE_EXPIRED", "This code has expired. Request another code to continue."]
  ])("shows code attempt feedback and permits recovery from HTTP %s through resend", async (status, reason, message) => {
    await startVerificationFromLogin();
    confirm.mockRejectedValueOnce(error(400, "EMAIL_VERIFICATION_CODE_INVALID", { attempts: 1 }));
    await enter("Verification code", "111111");
    await press("Verify email");
    expect(feedback()).toContain("That code is invalid. Check your email and try again. 1 attempt remaining.");

    const terminal = error(status, reason, status === 409 ? { attempts: 0 } : undefined);
    confirm.mockRejectedValueOnce(terminal);
    await enter("Verification code", "222222");
    await press("Verify email");
    expect(feedback()).toContain(message);
    expect(button("Verify email").props.disabled).toBe(true);
    expect(button("Resend code").props.disabled).toBe(false);

    resend.mockResolvedValueOnce({ message: conditional });
    await press("Resend code");
    expect(feedback()).toContain(conditional);
    confirm.mockRejectedValueOnce(terminal);
    await enter("Verification code", "222222");
    await press("Verify email");
    expect(feedback()).toContain(message);
    expect(button("Verify email").props.disabled).toBe(true);
    expect(button("Resend code").props.disabled).toBe(true);

    await tick(60);
    resend.mockResolvedValueOnce({ message: conditional });
    await press("Resend code");
    confirm.mockResolvedValueOnce(undefined);
    await enter("Verification code", "333333");
    await press("Verify email");
    expect(routeName()).toBe("Login");
    expect(save).not.toHaveBeenCalled();
  });
});
