package com.shiftpay.mvp.service;

import com.shiftpay.mvp.dto.ResendRegistrationEmailResponse;
import com.shiftpay.mvp.entity.Role;
import com.shiftpay.mvp.entity.User;
import com.shiftpay.mvp.exception.ApiErrorException;
import com.shiftpay.mvp.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Registration verification state and public, address-neutral resend controls. */
@Service
public class RegistrationEmailVerificationService {
	private static final Duration LIFETIME = Duration.ofMinutes(10);
	private static final String RESEND_MESSAGE = "If verification is pending, check your email for a code.";
	private final JdbcTemplate jdbc;
	private final UserRepository users;
	private final EmailIdentityLockService locks;
	private final RegistrationEmailDelivery delivery;
	private final RegistrationEmailExecutor executor;
	private final TransactionTemplate confirmationTransaction;
	private final TransactionTemplate deliveryTransaction;
	private final Clock clock;
	private final long pendingConfirmWaitMillis;
	private final byte[] key;
	private final SecureRandom random = new SecureRandom();

	public RegistrationEmailVerificationService(JdbcTemplate jdbc, UserRepository users,
			EmailIdentityLockService locks, RegistrationEmailDelivery delivery,
			RegistrationEmailExecutor executor, PlatformTransactionManager manager,
			Clock clock, @Value("${shiftpay.password-reset.digest-secret}") String secret,
			@Value("${shiftpay.email.verification.pending-confirm-wait-ms:2000}") long pendingConfirmWaitMillis) {
		this.jdbc = jdbc;
		this.users = users;
		this.locks = locks;
		this.delivery = delivery;
		this.executor = executor;
		this.confirmationTransaction = new TransactionTemplate(manager);
		this.deliveryTransaction = new TransactionTemplate(manager);
		this.deliveryTransaction.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
		this.clock = clock;
		this.pendingConfirmWaitMillis = Math.max(1, pendingConfirmWaitMillis);
		this.key = secret.getBytes(StandardCharsets.UTF_8);
	}

	/** Called inside the registration transaction after the user receives its database id. */
	public void issueInitial(User user, String clientIp) {
		Instant now = clock.instant();
		String address = digest("address", user.getEmail());
		boolean addressLimited = addressRetryAfter(address, now) > 0;
		String code = addressLimited ? null : code();
		Instant expires = now.plus(LIFETIME);
		jdbc.update("insert into registration_email_verifications "
				+ "(user_id, code_digest, code_expires_at, resend_available_at, created_at, updated_at) "
			+ "values (?, ?, ?, ?, ?, ?)", user.getId(), code == null ? null : digest("code", user.getId() + ":" + code),
			code == null ? null : Timestamp.from(expires), Timestamp.from(now.plusSeconds(60)),
			Timestamp.from(now), Timestamp.from(now));
		if (!addressLimited) {
			Long eventId = insertEvent(address, digest("ip", clientIp), "PENDING", now);
			schedule(user.getId(), user.getEmail(), clientIp, code, expires, false, eventId);
		}
	}

	@Transactional(noRollbackFor = ApiErrorException.class)
	public ResendRegistrationEmailResponse resend(String email, String clientIp) {
		String normalized = EmailNormalizer.normalize(email);
		String address = digest("address", normalized);
		String ip = digest("ip", clientIp);
		locks.acquire("registration-verification-ip:" + ip);
		Instant now = clock.instant();
		long ipRetry = ipRetryAfter(ip, now);
		if (ipRetry > 0) throw limited(ipRetry);
		event(address, ip, "IP", now);
		// Do not synchronously touch address or user rows on this public endpoint. The
		// request is indistinguishable while its address-specific work waits in the executor.
		digest("dummy-resend-work", normalized + ":" + code());
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override public void afterCommit() {
				try { executor.execute(() -> prepareResend(normalized, clientIp, address, ip)); }
				catch (RuntimeException ignored) { /* Generic 202 is independent of account eligibility. */ }
			}
		});
		return new ResendRegistrationEmailResponse(RESEND_MESSAGE);
	}

	private void prepareResend(String normalized, String clientIp, String address, String ip) {
		try {
			deliveryTransaction.executeWithoutResult(status -> prepareResendLocked(normalized, clientIp, address, ip));
		}
		catch (RuntimeException ignored) {
			// Address eligibility and delivery failures are deliberately absent from the HTTP response and logs.
		}
	}

	private void prepareResendLocked(String normalized, String clientIp, String address, String ip) {
		User candidate = users.findByEmail(normalized).orElse(null);
		User user = candidate == null ? null : users.findCredentialByIdForUpdate(candidate.getId()).orElse(null);
		locks.acquire(normalized);
		Instant now = clock.instant();
		// A process may stop after accepting the HTTP request but before its in-memory mail task
		// completes. Expired in-flight work cannot keep the address permanently blocked.
		jdbc.update("delete from registration_verification_events where address_digest = ? "
				+ "and event_type = 'PENDING' and occurred_at <= ?", address,
				Timestamp.from(now.minus(LIFETIME)));
		if (user != null) {
			jdbc.update("update registration_email_verifications set pending_code_digest = null, "
					+ "pending_code_expires_at = null where user_id = ? and pending_code_expires_at <= ?",
					user.getId(), Timestamp.from(now));
			jdbc.update("update registration_email_verifications set code_digest = null, code_expires_at = null "
					+ "where user_id = ? and delivery_accepted = false and code_expires_at <= ?",
					user.getId(), Timestamp.from(now));
		}
		long addressRetry = addressRetryAfter(address, now);
		if (user == null || !user.getEmail().equals(normalized) || user.getEmailVerifiedAt() != null
				|| (user.getRole() != Role.WORKER && user.getRole() != Role.FOREMAN)) {
			digest("dummy-resend-work", normalized + ":" + code());
			return;
		}
		if (addressRetry > 0) {
			digest("dummy-resend-work", normalized + ":" + code());
			return;
		}
		List<State> states = state(user.getId(), true);
		if (states.isEmpty() || states.getFirst().pendingDigest() != null
				|| (states.getFirst().codeDigest() != null && !states.getFirst().accepted())) {
			// A delivery in progress reserves a resend slot. No second plaintext code is created.
			digest("dummy-resend-work", normalized + ":" + code());
			return;
		}
		String code = code();
		Instant expires = now.plus(LIFETIME);
		String pendingDigest = digest("code", user.getId() + ":" + code);
		jdbc.update("update registration_email_verifications set pending_code_digest = ?, "
				+ "pending_code_expires_at = ?, updated_at = ? where user_id = ?", pendingDigest,
				Timestamp.from(expires), Timestamp.from(now), user.getId());
		Long eventId = insertEvent(address, ip, "PENDING", now);
		schedule(user.getId(), normalized, clientIp, code, expires, true, eventId);
	}

	public void confirm(String email, String code, String clientIp) {
		String normalized = EmailNormalizer.normalize(email);
		ConfirmationOutcome outcome = confirmation(normalized, code, clientIp, true);
		if (outcome.error() != null) throw outcome.error();
		if (!outcome.awaitingDelivery()) return;

		awaitDelivery(normalized, code);
		outcome = confirmation(normalized, code, clientIp, false);
		if (outcome.error() != null) throw outcome.error();
		if (outcome.awaitingDelivery()) throw invalid(null);
	}

	private ConfirmationOutcome confirmation(String normalized, String code, String clientIp, boolean countIp) {
		return confirmationTransaction.execute(status -> {
			try { return new ConfirmationOutcome(confirmLocked(normalized, code, clientIp, countIp), null); }
			catch (ApiErrorException exception) { return new ConfirmationOutcome(false, exception); }
		});
	}

	private boolean confirmLocked(String normalized, String code, String clientIp, boolean countIp) {
		String ip = digest("ip", clientIp);
		String address = digest("address", normalized);
		Instant now = clock.instant();
		if (countIp) {
			locks.acquire("registration-verification-confirm-ip:" + ip);
			List<Instant> ipEvents = events("ip_digest", ip, "CONFIRM", now.minus(Duration.ofHours(1)));
			if (ipEvents.size() >= 20) throw limited(remaining(ipEvents.get(ipEvents.size() - 20).plus(Duration.ofHours(1)), now));
			event(address, ip, "CONFIRM", now);
		}
		User candidate = users.findByEmail(normalized).orElse(null);
		if (candidate == null) throw invalid(null);
		User user = users.findCredentialByIdForUpdate(candidate.getId()).orElse(null);
		if (user == null || !user.getEmail().equals(normalized) || user.getEmailVerifiedAt() != null) throw invalid(null);
		locks.acquire(normalized);
		List<State> states = state(user.getId(), true);
		if (states.isEmpty()) throw invalid(null);
		State row = states.getFirst();
		if (row.failedAttempts() >= 5) throw exhausted();
		if (row.codeDigest() == null) throw invalid(null);
		if (code == null || !code.matches("[0-9]{6}")) throw invalid(null);
		if (row.expiresAt() == null || !clock.instant().isBefore(row.expiresAt())) throw expired();
		if (!matches(row.codeDigest(), user.getId(), code)) {
			if (matchesIfPresent(row.pendingDigest(), user.getId(), code)) return true;
			int remaining = 4 - row.failedAttempts();
			jdbc.update("update registration_email_verifications set failed_attempt_count = ?, "
					+ "updated_at = ? where user_id = ?", row.failedAttempts() + 1, Timestamp.from(now), user.getId());
			if (remaining == 0) throw exhausted();
			throw invalid(remaining);
		}
		if (!row.accepted()) return true;
		user.setEmailVerifiedAt(clock.instant());
		users.flush();
		jdbc.update("delete from registration_verification_events where address_digest = ? "
				+ "and event_type = 'PENDING'", address);
		jdbc.update("delete from registration_email_verifications where user_id = ?", user.getId());
		return false;
	}

	/** A provider may expose a correct code before its delivery call completes. */
	private void awaitDelivery(String normalized, String code) {
		User user = users.findByEmail(normalized).orElse(null);
		if (user == null) return;
		boolean interrupted = false;
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(pendingConfirmWaitMillis);
		try {
			while (true) {
				List<State> states = state(user.getId(), false);
				if (states.isEmpty()) return;
				State state = states.getFirst();
				if ((state.accepted() && matchesIfPresent(state.codeDigest(), user.getId(), code))
						|| (!matchesIfPresent(state.codeDigest(), user.getId(), code)
								&& !matchesIfPresent(state.pendingDigest(), user.getId(), code))) return;
				if (state.expiresAt() != null && !clock.instant().isBefore(state.expiresAt())
						&& state.pendingDigest() == null) return;
				if (System.nanoTime() >= deadline) return;
				try { Thread.sleep(25); }
				catch (InterruptedException exception) { interrupted = true; return; }
			}
		}
		finally { if (interrupted) Thread.currentThread().interrupt(); }
	}

	private boolean matchesIfPresent(String digest, Long userId, String code) {
		return digest != null && matches(digest, userId, code);
	}

	private void schedule(Long userId, String email, String clientIp, String code, Instant expires,
			boolean resend, Long eventId) {
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override public void afterCommit() {
				try {
					executor.execute(() -> {
						boolean accepted;
						try { accepted = delivery.deliver(new RegistrationEmailDelivery.Message(email, code, expires)); }
						catch (RuntimeException ignored) { accepted = false; }
						final boolean result = accepted;
						completeDeliverySafely(userId, email, clientIp, code, resend, eventId, result);
					});
				}
				catch (RuntimeException ignored) { completeDeliverySafely(userId, email, clientIp, code, resend, eventId, false); }
			}
		});
	}

	private void completeDeliverySafely(Long userId, String email, String clientIp, String code,
			boolean resend, Long eventId, boolean accepted) {
		try {
			deliveryTransaction.executeWithoutResult(status -> completeDelivery(userId, email, clientIp, code, resend, eventId, accepted));
		}
		catch (RuntimeException ignored) {
			// The initial registration is already committed. Resend removes expired PENDING reservations
			// and their digests after LIFETIME, allowing recovery once the database is available again.
		}
	}

	private void completeDelivery(Long userId, String email, String clientIp, String code,
			boolean resend, Long eventId, boolean accepted) {
		User user = users.findCredentialByIdForUpdate(userId).orElse(null);
		locks.acquire(email);
		List<State> states = state(userId, true);
		if (states.isEmpty()) return;
		State row = states.getFirst();
		String expected = digest("code", userId + ":" + code);
		boolean eligible = accepted && user != null && user.getEmail().equals(email) && user.getEmailVerifiedAt() == null;
		if (resend) {
			if (!expected.equals(row.pendingDigest())) return;
			if (eligible) {
				jdbc.update("update registration_email_verifications set code_digest = pending_code_digest, "
						+ "code_expires_at = pending_code_expires_at, delivery_accepted = true, "
						+ "pending_code_digest = null, pending_code_expires_at = null, "
						+ "failed_attempt_count = 0, resend_count = resend_count + 1, "
						+ "updated_at = ? where user_id = ?", Timestamp.from(clock.instant()), userId);
				jdbc.update("update registration_verification_events set event_type = 'RESEND' where id = ?", eventId);
			}
			else {
				jdbc.update("update registration_email_verifications set pending_code_digest = null, "
						+ "pending_code_expires_at = null where user_id = ?", userId);
				jdbc.update("delete from registration_verification_events where id = ?", eventId);
			}
		}
		else if (expected.equals(row.codeDigest())) {
			if (eligible) {
				jdbc.update("update registration_email_verifications set delivery_accepted = true where user_id = ?", userId);
				jdbc.update("update registration_verification_events set event_type = 'MESSAGE', occurred_at = ? where id = ?",
						Timestamp.from(clock.instant()), eventId);
			}
			else {
				jdbc.update("update registration_email_verifications set code_digest = null, "
						+ "code_expires_at = null where user_id = ?", userId);
				jdbc.update("delete from registration_verification_events where id = ?", eventId);
			}
		}
	}

	private long addressRetryAfter(String address, Instant now) {
		List<Instant> addressEvents = jdbc.query("select occurred_at from registration_verification_events "
				+ "where address_digest = ? and event_type in ('MESSAGE','RESEND','PENDING') "
				+ "and occurred_at > ? order by occurred_at", (rs, n) -> rs.getTimestamp(1).toInstant(),
				address, Timestamp.from(now.minus(Duration.ofHours(24))));
		long retry = 0;
		if (!addressEvents.isEmpty()) retry = Math.max(retry, remaining(addressEvents.getLast().plusSeconds(60), now));
		List<Instant> resends = jdbc.query("select occurred_at from registration_verification_events "
				+ "where address_digest = ? and event_type in ('RESEND','PENDING') and occurred_at > ? order by occurred_at",
				(rs, n) -> rs.getTimestamp(1).toInstant(), address, Timestamp.from(now.minus(Duration.ofHours(1))));
		if (resends.size() >= 3) retry = Math.max(retry,
				remaining(resends.get(resends.size() - 3).plus(Duration.ofHours(1)), now));
		List<Instant> messages = jdbc.query("select occurred_at from registration_verification_events "
				+ "where address_digest = ? and event_type in ('MESSAGE','RESEND','PENDING') and occurred_at > ? order by occurred_at",
				(rs, n) -> rs.getTimestamp(1).toInstant(), address, Timestamp.from(now.minus(Duration.ofHours(24))));
		if (messages.size() >= 5) retry = Math.max(retry,
				remaining(messages.get(messages.size() - 5).plus(Duration.ofHours(24)), now));
		return retry;
	}

	private long ipRetryAfter(String ip, Instant now) {
		List<Instant> ipEvents = events("ip_digest", ip, "IP", now.minus(Duration.ofHours(1)));
		return ipEvents.size() < 20 ? 0
				: remaining(ipEvents.get(ipEvents.size() - 20).plus(Duration.ofHours(1)), now);
	}

	private List<Instant> events(String column, String key, String type, Instant since) {
		String sql = "select occurred_at from registration_verification_events where " + column
				+ " = ? and occurred_at > ?" + (type == null ? "" : " and event_type = ?") + " order by occurred_at";
		return type == null ? jdbc.query(sql, (rs, n) -> rs.getTimestamp(1).toInstant(), key, Timestamp.from(since))
				: jdbc.query(sql, (rs, n) -> rs.getTimestamp(1).toInstant(), key, Timestamp.from(since), type);
	}

	private void event(String address, String ip, String type, Instant now) {
		insertEvent(address, ip, type, now);
	}

	private Long insertEvent(String address, String ip, String type, Instant now) {
		GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			var statement = connection.prepareStatement("insert into registration_verification_events "
					+ "(address_digest, ip_digest, event_type, occurred_at) values (?, ?, ?, ?)",
				new String[] { "id" });
			statement.setString(1, address);
			statement.setString(2, ip);
			statement.setString(3, type);
			statement.setTimestamp(4, Timestamp.from(now));
			return statement;
		}, keyHolder);
		return keyHolder.getKey().longValue();
	}

	private List<State> state(Long userId, boolean lock) {
		return jdbc.query("select code_digest, code_expires_at, failed_attempt_count, delivery_accepted, "
				+ "pending_code_digest from registration_email_verifications where user_id = ?"
				+ (lock ? " for update" : ""), (rs, n) -> new State(rs.getString(1),
					rs.getTimestamp(2) == null ? null : rs.getTimestamp(2).toInstant(),
					rs.getInt(3), rs.getBoolean(4), rs.getString(5)), userId);
	}

	private boolean matches(String expected, Long userId, String code) {
		return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
				digest("code", userId + ":" + code).getBytes(StandardCharsets.US_ASCII));
	}

	private String code() { return String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000)); }

	private String digest(String purpose, String value) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(key, "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal((purpose + ":" + value).getBytes(StandardCharsets.UTF_8)));
		}
		catch (Exception exception) { throw new IllegalStateException("Registration verification digest unavailable", exception); }
	}

	private long remaining(Instant until, Instant now) {
		long nanos = Duration.between(now, until).toNanos();
		return nanos <= 0 ? 0 : Math.max(1, (nanos + 999_999_999L) / 1_000_000_000L);
	}

	private ApiErrorException limited(long seconds) {
		return new ApiErrorException(HttpStatus.TOO_MANY_REQUESTS, "EMAIL_VERIFICATION_RATE_LIMITED",
				"Please try again later.", seconds, null);
	}

	private ApiErrorException invalid(Integer remaining) {
		return new ApiErrorException(HttpStatus.BAD_REQUEST, "EMAIL_VERIFICATION_CODE_INVALID",
				"Invalid email verification code", null, remaining);
	}

	private ApiErrorException expired() {
		return new ApiErrorException(HttpStatus.GONE, "EMAIL_VERIFICATION_CODE_EXPIRED",
				"Email verification code expired");
	}

	private ApiErrorException exhausted() {
		return new ApiErrorException(HttpStatus.CONFLICT, "EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED",
				"Email verification attempts exhausted", null, 0);
	}

	private record State(String codeDigest, Instant expiresAt, int failedAttempts, boolean accepted,
			String pendingDigest) { }
	private record ConfirmationOutcome(boolean awaitingDelivery, ApiErrorException error) { }
}
