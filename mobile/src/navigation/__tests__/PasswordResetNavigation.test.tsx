import { createNavigationContainerRef, type ParamListBase } from "@react-navigation/native";
import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { confirmPasswordReset, requestPasswordReset } from "../../api/auth";
import { Button } from "../../components/Button";
import { FormField } from "../../components/FormField";
import { StateMessage } from "../../components/StateMessage";
import { useAuth } from "../../context/AuthContext";
import { AppNavigator } from "../AppNavigator";

jest.mock("@expo/vector-icons/Ionicons", () => {
  const React = jest.requireActual<typeof import("react")>("react");
  const { Text } = jest.requireActual<typeof import("react-native")>("react-native");
  return { __esModule: true, default: (props: Record<string, unknown>) => React.createElement(Text, props) };
});
jest.mock("../../context/AuthContext", () => ({ useAuth: jest.fn() }));
jest.mock("../../api/auth", () => ({ requestPasswordReset: jest.fn(), confirmPasswordReset: jest.fn() }));

const useAuthMock = jest.mocked(useAuth);
const request = jest.mocked(requestPasswordReset);
const confirm = jest.mocked(confirmPasswordReset);
const signIn = jest.fn();
const conditional = "If this address can be recovered, check your email for a code.";

function button(view: ReactTestRenderer, label: string) {
  return view.root.findAllByType(Button).find((node) => node.props.label === label)!;
}
function field(view: ReactTestRenderer, label: string) {
  return view.root.findAllByType(FormField).filter((node) => node.props.label === label).at(-1)!;
}
async function press(view: ReactTestRenderer, label: string) {
  await act(async () => {
    button(view, label).props.onPress();
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
  });
}
async function enter(view: ReactTestRenderer, label: string, value: string) {
  await act(async () => field(view, label).props.onChangeText(value));
}
async function renderRouter() {
  const navigationRef = createNavigationContainerRef<ParamListBase>();
  let view!: ReactTestRenderer;
  await act(async () => {
    view = create(<AppNavigator navigationRef={navigationRef} />);
    await Promise.resolve();
  });
  return { navigationRef, view };
}

describe("public password reset in the real unauthenticated router", () => {
  beforeEach(() => {
    request.mockReset();
    confirm.mockReset();
    signIn.mockReset();
    useAuthMock.mockReturnValue({
      status: "unauthenticated",
      user: null,
      signIn,
      clearError: jest.fn(),
      error: null
    } as unknown as ReturnType<typeof useAuth>);
  });

  it.each(["worker@example.com", "foreman@example.com"])("returns %s to Login after 204 without creating a session", async (email) => {
    const { navigationRef, view } = await renderRouter();
    expect(navigationRef.getCurrentRoute()?.name).toBe("Login");
    expect(button(view, "Forgot password?").props.testID).toBe("forgot-password");
    await press(view, "Forgot password?");
    expect(navigationRef.getCurrentRoute()?.name).toBe("ForgotPassword");
    request.mockResolvedValueOnce({ requestId: "opaque-id", message: conditional });
    await enter(view, "Email", email);
    await press(view, "Request code");
    expect(request).toHaveBeenCalledWith({ email });
    await enter(view, "Recovery code", "483921");
    await enter(view, "New password", "new-password-456");
    confirm.mockResolvedValueOnce(undefined);
    await press(view, "Reset password");
    expect(confirm).toHaveBeenCalledWith({ requestId: "opaque-id", code: "483921", newPassword: "new-password-456" });
    expect(navigationRef.getCurrentRoute()?.name).toBe("Login");
    expect(view.root.findAllByType(StateMessage).some((node) => node.props.title === "Password updated")).toBe(true);
    expect(signIn).not.toHaveBeenCalled();
    expect(navigationRef.getRootState()?.routes).toHaveLength(1);
    act(() => view.unmount());
  });

  it("hardware/navigation Back leaves no recovery route and drops a late request response", async () => {
    let resolve!: (value: { requestId: string; message: string }) => void;
    request.mockReturnValueOnce(new Promise((res) => { resolve = res; }));
    const { navigationRef, view } = await renderRouter();
    await press(view, "Forgot password?");
    await enter(view, "Email", "worker@example.com");
    await press(view, "Request code");
    act(() => navigationRef.goBack());
    expect(navigationRef.getCurrentRoute()?.name).toBe("Login");
    await act(async () => { resolve({ requestId: "late", message: conditional }); await Promise.resolve(); });
    expect(navigationRef.getCurrentRoute()?.name).toBe("Login");
    expect(signIn).not.toHaveBeenCalled();
    act(() => view.unmount());
  });
});
