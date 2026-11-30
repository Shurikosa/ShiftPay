export type UserRole = "WORKER" | "FOREMAN" | "ADMIN";

export type MobileRegistrationRole = Extract<UserRole, "WORKER" | "FOREMAN">;

export interface Company {
  id: number;
  name: string;
  joinCode?: string;
  currencyLabel: string | null;
  timeZone: string;
}

export interface User {
  id: number;
  email: string;
  firstName: string;
  lastName: string;
  role: UserRole;
  company: Company | null;
}

export interface RegisterRequest {
  email: string;
  password: string;
  firstName: string;
  lastName: string;
  role: MobileRegistrationRole;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface ConfirmRegistrationEmailRequest {
  email: string;
  code: string;
}

export interface ResendRegistrationEmailRequest {
  email: string;
}

export interface ResendRegistrationEmailResponse {
  message: string;
}

export interface LoginResponse {
  accessToken: string;
  tokenType: "Bearer";
  user: User;
}

export interface RequestPasswordResetRequest {
  email: string;
}

export interface PasswordResetRequestResponse {
  requestId: string;
  message: string;
}

export interface ConfirmPasswordResetRequest {
  requestId: string;
  code: string;
  newPassword: string;
}

export interface ApiErrorResponse {
  timestamp?: string;
  status: number;
  error: string;
  message: string;
  path?: string;
  code?: string;
  attemptsRemaining?: number;
  actualDurationMinutes?: number;
  minimumDurationMinutes?: number;
}

export interface PendingEmailChange {
  status: "PENDING";
  newEmail: string;
  expiresAt: string;
  codeExpiresAt: string;
  resendAvailableAt: string;
  resendsRemaining: number;
  attemptsRemaining: number;
}

export interface UpdateMyNameRequest {
  firstName: string;
  lastName: string;
}

export interface StartMyEmailChangeRequest {
  currentPassword: string;
  newEmail: string;
}

export interface ConfirmMyEmailChangeRequest {
  code: string;
}

export interface UpdateMyPasswordRequest {
  currentPassword: string;
  newPassword: string;
}

export interface Session {
  accessToken: string;
  tokenType: "Bearer";
  user: User;
}
