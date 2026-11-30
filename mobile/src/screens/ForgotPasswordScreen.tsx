import type { NativeStackScreenProps } from "@react-navigation/native-stack";
import { useEffect, useRef, useState } from "react";
import { AccessibilityInfo, Keyboard, Platform, StyleSheet, Text, View, type KeyboardEvent } from "react-native";
import { confirmPasswordReset, requestPasswordReset } from "../api/auth";
import { ApiError } from "../api/errors";
import { Button } from "../components/Button";
import { Card } from "../components/Card";
import { FormField } from "../components/FormField";
import { Screen } from "../components/Screen";
import { ScreenHeader } from "../components/ScreenHeader";
import { StateMessage } from "../components/StateMessage";
import type { AuthStackParamList } from "../types/navigation";
import { theme } from "../utils/theme";
import { isValidEmail } from "../utils/validation";

type Props = NativeStackScreenProps<AuthStackParamList, "ForgotPassword">;
type Step = "email" | "code";
type Errors = { email?: string; code?: string; password?: string };
type Feedback = { title: string; message: string; tone: "error" | "neutral" };

const codePattern = /^[0-9]{6}$/;
const networkRequestMessage = "The request may have reached the server. You can retry; a code may still arrive.";
const networkConfirmMessage = "The result is uncertain. You can try logging in with the new password or request a new code.";

function remainingSeconds(deadline: number, now: number): number {
  return Math.max(0, Math.ceil((deadline - now) / 1000));
}

export function ForgotPasswordScreen({ navigation }: Props) {
  const [step, setStep] = useState<Step>("email");
  const [email, setEmail] = useState("");
  const [requestId, setRequestId] = useState<string | null>(null);
  const [code, setCode] = useState("");
  const [password, setPassword] = useState("");
  const [passwordVisible, setPasswordVisible] = useState(false);
  const [errors, setErrors] = useState<Errors>({});
  const [feedback, setFeedback] = useState<Feedback | null>(null);
  const [busy, setBusy] = useState(false);
  const [ambiguousConfirm, setAmbiguousConfirm] = useState(false);
  const [retryDeadline, setRetryDeadline] = useState(0);
  const [now, setNow] = useState(0);
  const [keyboardInset, setKeyboardInset] = useState(0);
  const generation = useRef(0);
  const mounted = useRef(true);
  const inFlight = useRef(false);
  const requestIdRef = useRef<string | null>(null);
  const remaining = remainingSeconds(retryDeadline, now);

  const clearSecrets = () => {
    setCode("");
    setPassword("");
    setPasswordVisible(false);
  };

  const invalidate = () => {
    generation.current += 1;
    inFlight.current = false;
    requestIdRef.current = null;
    clearSecrets();
    setRequestId(null);
    setEmail("");
  };

  useEffect(() => {
    const unsubscribe = navigation.addListener("beforeRemove", () => {
      generation.current += 1;
      requestIdRef.current = null;
      inFlight.current = false;
      setCode("");
      setPassword("");
      setRequestId(null);
      setEmail("");
    });
    return () => {
      mounted.current = false;
      generation.current += 1;
      requestIdRef.current = null;
      inFlight.current = false;
      unsubscribe();
    };
  }, [navigation]);

  useEffect(() => {
    if (!retryDeadline) return undefined;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [retryDeadline]);

  useEffect(() => {
    if (Platform.OS !== "android") return undefined;
    let active = true;
    const show = Keyboard.addListener("keyboardDidShow", (event: KeyboardEvent) => {
      if (active) setKeyboardInset(Math.max(0, event.endCoordinates?.height ?? 0));
    });
    const hide = Keyboard.addListener("keyboardDidHide", () => {
      if (active) setKeyboardInset(0);
    });
    return () => {
      active = false;
      show.remove();
      hide.remove();
    };
  }, []);

  const announce = (message: string) => {
    AccessibilityInfo.announceForAccessibility(message);
  };

  const backToLogin = () => {
    invalidate();
    Keyboard.dismiss();
    navigation.popToTop();
  };

  const startNewRequest = () => {
    generation.current += 1;
    requestIdRef.current = null;
    inFlight.current = false;
    clearSecrets();
    setRequestId(null);
    setStep("email");
    setErrors({});
    setFeedback(null);
    setAmbiguousConfirm(false);
    setBusy(false);
  };

  const sendRequest = () => {
    if (inFlight.current || remaining > 0) return;
    const normalizedEmail = email.trim();
    if (normalizedEmail.length > 255 || !isValidEmail(normalizedEmail)) {
      setErrors({ email: "Enter a valid email address of at most 255 characters." });
      announce("Enter a valid email address of at most 255 characters.");
      return;
    }

    const serial = ++generation.current;
    const previousId = requestIdRef.current;
    inFlight.current = true;
    setBusy(true);
    setErrors({});
    setFeedback(null);
    void Promise.resolve()
      .then(() => requestPasswordReset({ email: normalizedEmail }))
      .then((result) => {
        if (!mounted.current || serial !== generation.current || requestIdRef.current !== previousId) return;
        requestIdRef.current = result.requestId;
        setRequestId(result.requestId);
        setEmail(normalizedEmail);
        setStep("code");
        setAmbiguousConfirm(false);
        clearSecrets();
        setRetryDeadline(Date.now() + 60_000);
        setNow(Date.now());
        setFeedback({ title: result.message, message: "", tone: "neutral" });
        announce(result.message);
      })
      .catch((error: unknown) => {
        if (!mounted.current || serial !== generation.current || requestIdRef.current !== previousId) return;
        if (error instanceof ApiError && error.status === 429) {
          const seconds = Math.max(1, error.retryAfterSeconds ?? 60);
          setRetryDeadline(Date.now() + seconds * 1000);
          setNow(Date.now());
          const message = `Please try again in ${seconds} seconds.`;
          setFeedback({ title: "Please wait", message, tone: "error" });
          announce(message);
        } else if (error instanceof ApiError && error.status === 0) {
          setFeedback({ title: "Connection uncertain", message: networkRequestMessage, tone: "error" });
          announce(networkRequestMessage);
        } else {
          const message = error instanceof ApiError && error.status === 400
            ? "Enter a valid email address of at most 255 characters."
            : "Could not request a code. Please try again.";
          setFeedback({ title: "Request failed", message, tone: "error" });
          announce(message);
        }
      })
      .finally(() => {
        if (mounted.current && serial === generation.current) {
          inFlight.current = false;
          setBusy(false);
        }
      });
  };

  const submitCode = () => {
    if (inFlight.current || !requestIdRef.current || ambiguousConfirm) return;
    const nextErrors: Errors = {};
    if (!codePattern.test(code)) nextErrors.code = "Enter the six-digit code.";
    if (password.trim().length === 0 || password.length < 8 || password.length > 72) {
      nextErrors.password = "Use a new password of 8 to 72 characters.";
    }
    if (Object.keys(nextErrors).length > 0) {
      setErrors(nextErrors);
      announce(Object.values(nextErrors).join(" "));
      return;
    }

    const activeId = requestIdRef.current;
    const serial = ++generation.current;
    inFlight.current = true;
    setBusy(true);
    setErrors({});
    setFeedback(null);
    const payload = { requestId: activeId, code, newPassword: password };
    void Promise.resolve()
      .then(() => confirmPasswordReset(payload))
      .then(() => {
        if (!mounted.current || serial !== generation.current || requestIdRef.current !== activeId) return;
        invalidate();
        setFeedback(null);
        Keyboard.dismiss();
        navigation.reset({ index: 0, routes: [{ name: "Login", params: { notice: "Password updated. Log in with your new password." } }] });
      })
      .catch((error: unknown) => {
        if (!mounted.current || serial !== generation.current || requestIdRef.current !== activeId) return;
        clearSecrets();
        const codeName = error instanceof ApiError ? error.details?.code : undefined;
        if (error instanceof ApiError && error.status === 400 && codeName === "PASSWORD_RESET_CODE_INVALID") {
          const attempts = error.details?.attemptsRemaining;
          const message = typeof attempts === "number"
            ? `Invalid code. ${attempts} attempts remaining.`
            : "Invalid code. Please try again.";
          setErrors({ code: message });
          announce(message);
        } else if (error instanceof ApiError && error.status === 400 && codeName === "PASSWORD_UNCHANGED") {
          const message = "Choose a password different from your current password.";
          setErrors({ password: message });
          announce(message);
        } else if (error instanceof ApiError && error.status === 409 && codeName === "PASSWORD_RESET_ATTEMPTS_EXHAUSTED") {
          requestIdRef.current = null;
          setRequestId(null);
          setRetryDeadline(0);
          setFeedback({ title: "Code no longer valid", message: "No attempts remain. Request a new code.", tone: "error" });
          announce("No attempts remain. Request a new code.");
        } else if (error instanceof ApiError && error.status === 410 && codeName === "PASSWORD_RESET_REQUEST_EXPIRED") {
          requestIdRef.current = null;
          setRequestId(null);
          setRetryDeadline(0);
          setFeedback({ title: "Code expired", message: "Request a new code to continue.", tone: "error" });
          announce("Code expired. Request a new code to continue.");
        } else if (error instanceof ApiError && error.status === 0) {
          setAmbiguousConfirm(true);
          setFeedback({ title: "Connection uncertain", message: networkConfirmMessage, tone: "error" });
          announce(networkConfirmMessage);
        } else {
          const message = error instanceof ApiError && error.status === 400
            ? "Check the code and new password, then try again."
            : "Could not reset the password. Please try again.";
          setFeedback({ title: "Reset failed", message, tone: "error" });
          announce(message);
        }
      })
      .finally(() => {
        if (mounted.current && serial === generation.current) {
          inFlight.current = false;
          setBusy(false);
        }
      });
  };

  return (
    <Screen scrollContentStyle={Platform.OS === "android" && keyboardInset > 0 ? { paddingBottom: keyboardInset } : undefined}>
      <View style={styles.page}>
        <Text style={styles.brand}>ShiftPay</Text>
        <ScreenHeader
          backAction={{ label: "Back to Login", onPress: backToLogin }}
          eyebrow="Account recovery"
          title={step === "email" ? "Forgot password" : "Enter your code"}
          subtitle={step === "email"
            ? "Enter your email to request a recovery code."
            : "Enter the code and choose a new password."}
        />
        <Card>
          <View style={styles.form}>
            {feedback ? <StateMessage {...feedback} /> : null}
            {step === "email" ? (
              <>
                <FormField
                  autoComplete="email"
                  error={errors.email}
                  inputMode="email"
                  keyboardType="email-address"
                  label="Email"
                  leadingIcon="email"
                  onChangeText={setEmail}
                  placeholder="you@example.com"
                  returnKeyType="done"
                  textContentType="emailAddress"
                  value={email}
                />
                {remaining > 0 ? <Text accessibilityLiveRegion="polite" style={styles.helper}>Try again in {remaining} seconds.</Text> : null}
                <Button disabled={remaining > 0} label="Request code" loading={busy} onPress={sendRequest} testID="reset-request" />
              </>
            ) : (
              <>
                <Text style={styles.helper}>Email: {email}</Text>
                {requestId ? (
                  <>
                    <FormField
                      accessibilityHint="Six ASCII digits from your recovery email."
                      autoComplete="one-time-code"
                      error={errors.code}
                      inputMode="numeric"
                      keyboardType="number-pad"
                      label="Recovery code"
                      maxLength={6}
                      onChangeText={setCode}
                      placeholder="000000"
                      returnKeyType="next"
                      textContentType="oneTimeCode"
                      value={code}
                    />
                    <FormField
                      autoComplete="new-password"
                      error={errors.password}
                      label="New password"
                      leadingIcon="password"
                      onChangeText={setPassword}
                      returnKeyType="done"
                      secureTextEntry={!passwordVisible}
                      textContentType="newPassword"
                      trailingAction={{
                        accessibilityHint: passwordVisible ? "Conceals your password." : "Reveals your password.",
                        label: passwordVisible ? "Hide" : "Show",
                        onPress: () => setPasswordVisible((visible) => !visible)
                      }}
                      value={password}
                    />
                    <Button disabled={ambiguousConfirm} label="Reset password" loading={busy} onPress={submitCode} testID="reset-confirm" />
                    <Text style={styles.helper}>If no code arrives, you can request another after the wait. A new code replaces the old one.</Text>
                    {remaining > 0 ? <Text accessibilityLiveRegion="polite" style={styles.helper}>Request another code in {remaining} seconds.</Text> : null}
                    <Button disabled={busy || remaining > 0} label="Resend code" onPress={sendRequest} testID="reset-resend" variant="secondary" />
                  </>
                ) : (
                  <Button label="Request a new code" onPress={startNewRequest} testID="reset-new-request" />
                )}
                {ambiguousConfirm ? (
                  <Button label="Try logging in" onPress={backToLogin} testID="reset-try-login" variant="secondary" />
                ) : null}
              </>
            )}
          </View>
        </Card>
      </View>
    </Screen>
  );
}

const styles = StyleSheet.create({
  page: { width: "100%", maxWidth: 520, alignSelf: "center", gap: theme.space[6] },
  brand: { ...theme.typography.screenTitle, color: theme.colors.brand.primary },
  form: { gap: theme.space[4] },
  helper: { ...theme.typography.supporting, color: theme.colors.ink.secondary, flexShrink: 1 }
});
