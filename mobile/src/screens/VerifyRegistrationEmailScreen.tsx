import type { NativeStackScreenProps } from "@react-navigation/native-stack";
import { useEffect, useRef, useState } from "react";
import { AccessibilityInfo, Keyboard, Platform, StyleSheet, Text, View } from "react-native";
import { confirmRegistrationEmail, resendRegistrationEmail } from "../api/auth";
import { ApiError, getErrorMessage } from "../api/errors";
import { Button } from "../components/Button";
import { Card } from "../components/Card";
import { Feedback, type FeedbackProps } from "../components/Feedback";
import { FormField } from "../components/FormField";
import { Screen } from "../components/Screen";
import { ScreenHeader } from "../components/ScreenHeader";
import {
  resendCooldownKey,
  resendCooldownSeconds,
  usePublicAuthRequests,
  verificationRequestKey
} from "../context/PublicAuthRequests";
import type { AuthStackParamList } from "../types/navigation";
import { theme } from "../utils/theme";

type Props = NativeStackScreenProps<AuthStackParamList, "VerifyRegistrationEmail">;
type Action = "confirm" | "resend";
type VerificationFeedback = Pick<FeedbackProps, "title" | "message" | "tone">;

const conditionalMessage = "If verification is pending, check your email for a code.";

export function VerifyRegistrationEmailScreen({ navigation, route }: Props) {
  const { email } = route.params;
  const requests = usePublicAuthRequests();
  const requestKey = verificationRequestKey(email);
  const addressCooldown = resendCooldownKey(email);
  const resendRetrySeconds = Math.max(requests.retrySeconds("resend"), requests.retrySeconds(addressCooldown));
  const confirmRetrySeconds = requests.retrySeconds("confirm");
  const busy = requests.pendingAction(requestKey);
  const [code, setCode] = useState("");
  const [codeError, setCodeError] = useState<string>();
  const [needsNewCode, setNeedsNewCode] = useState(false);
  const [feedback, setFeedback] = useState<VerificationFeedback | null>(null);
  const [keyboardInset, setKeyboardInset] = useState(0);
  const active = useRef(true);

  useEffect(() => {
    active.current = true;
    const unsubscribe = navigation.addListener("beforeRemove", () => {
      active.current = false;
      setCode("");
    });
    return () => {
      active.current = false;
      unsubscribe();
    };
  }, [navigation]);

  useEffect(() => {
    if (Platform.OS !== "android") return;

    const show = Keyboard.addListener("keyboardDidShow", ({ endCoordinates }) => {
      const height = endCoordinates?.height;
      setKeyboardInset(Number.isFinite(height) && height > 0 ? height : 0);
    });
    const hide = Keyboard.addListener("keyboardDidHide", () => setKeyboardInset(0));
    return () => {
      show.remove();
      hide.remove();
    };
  }, []);

  useEffect(() => {
    const message = codeError ?? feedback?.message;
    if (message && Platform.OS === "ios") AccessibilityInfo.announceForAccessibility(message);
  }, [codeError, feedback]);

  const handleFailure = (error: unknown, action: Action) => {
    const rateLimited = error instanceof ApiError && error.status === 429 && error.details?.code === "EMAIL_VERIFICATION_RATE_LIMITED";
    if (rateLimited) requests.startCooldown(action, error.retryAfterSeconds ?? 0);
    if (!active.current) return;

    const title = action === "confirm" ? "Verification failed" : "Could not request a code";
    let message = getErrorMessage(error);

    if (error instanceof ApiError) {
      const reason = error.details?.code;
      if (rateLimited) {
        message = "Too many requests. Please try again later.";
      } else if (action === "confirm" && error.status === 400 && reason === "EMAIL_VERIFICATION_CODE_INVALID") {
        const attempts = error.details?.attemptsRemaining;
        message = "That code is invalid. Check your email and try again.";
        if (typeof attempts === "number" && attempts > 0) {
          message += attempts === 1 ? " 1 attempt remaining." : ` ${attempts} attempts remaining.`;
        }
      } else if (action === "confirm" && error.status === 409 && reason === "EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED") {
        setNeedsNewCode(true);
        message = "No attempts remain for this code. Request another code to continue.";
      } else if (action === "confirm" && error.status === 410 && reason === "EMAIL_VERIFICATION_CODE_EXPIRED") {
        setNeedsNewCode(true);
        message = "This code has expired. Request another code to continue.";
      } else if (action === "confirm" && error.status === 0) {
        message = "We could not check the result. Try logging in, or enter the code again.";
      }
    }

    setFeedback({ title, message, tone: "error" });
  };

  const submit = async (action: Action) => {
    if (!active.current || busy !== null) return;

    if (action === "confirm") {
      if (needsNewCode || confirmRetrySeconds > 0) return;
      if (!/^[0-9]{6}$/.test(code)) {
        setCodeError("Enter the six-digit code.");
        return;
      }
    } else if (resendRetrySeconds > 0) {
      return;
    }

    if (!requests.beginRequest(requestKey, action)) return;
    setCode("");
    setCodeError(undefined);
    Keyboard.dismiss();

    try {
      if (action === "confirm") {
        await confirmRegistrationEmail({ email, code });
        if (active.current) {
          navigation.reset({
            index: 0,
            routes: [{ name: "Login", params: { verifiedEmail: email } }]
          });
        }
      } else {
        await resendRegistrationEmail({ email });
        requests.startCooldown(addressCooldown, resendCooldownSeconds);
        if (active.current) {
          setNeedsNewCode(false);
          setFeedback({ title: "Check your email", message: conditionalMessage, tone: "info" });
        }
      }
    } catch (error) {
      handleFailure(error, action);
    } finally {
      requests.finishRequest(requestKey);
    }
  };

  return (
    <Screen scrollContentStyle={keyboardInset > 0 ? { paddingBottom: keyboardInset } : undefined}>
      <View style={styles.page}>
        <Text style={styles.brand}>ShiftPay</Text>
        <ScreenHeader
          backAction={{
            label: "Back",
            onPress: () => {
              Keyboard.dismiss();
              navigation.goBack();
            }
          }}
          subtitle={email}
          title="Verify your email"
        />
        <Card>
          <View style={styles.form}>
            {feedback ? <Feedback {...feedback} /> : (
              <Text style={styles.hint}>{conditionalMessage}</Text>
            )}
            <FormField
              autoComplete={Platform.OS === "android" ? "sms-otp" : "one-time-code"}
              editable={busy === null && !needsNewCode}
              error={codeError}
              inputMode="numeric"
              keyboardType="number-pad"
              label="Verification code"
              maxLength={6}
              onChangeText={(value) => {
                setCode(value.replace(/[^0-9]/g, ""));
                setCodeError(undefined);
              }}
              onSubmitEditing={() => void submit("confirm")}
              returnKeyType="done"
              textContentType="oneTimeCode"
              value={code}
            />
            {confirmRetrySeconds > 0 ? (
              <Text style={styles.hint}>Try verifying again in {confirmRetrySeconds}s.</Text>
            ) : null}
            <Button
              disabled={busy === "resend" || needsNewCode || confirmRetrySeconds > 0}
              label="Verify email"
              loading={busy === "confirm"}
              onPress={() => void submit("confirm")}
            />
            {resendRetrySeconds > 0 ? (
              <Text style={styles.hint}>You can request another code in {resendRetrySeconds}s.</Text>
            ) : null}
            <Button
              disabled={busy === "confirm" || resendRetrySeconds > 0}
              label="Resend code"
              loading={busy === "resend"}
              onPress={() => void submit("resend")}
              variant="secondary"
            />
          </View>
        </Card>
      </View>
    </Screen>
  );
}

const styles = StyleSheet.create({
  page: {
    gap: theme.gap.section,
    width: "100%"
  },
  brand: {
    ...theme.typography.screenTitle,
    color: theme.colors.brand.primary
  },
  form: {
    gap: theme.space[3]
  },
  hint: {
    ...theme.typography.supporting,
    color: theme.colors.ink.secondary
  }
});
