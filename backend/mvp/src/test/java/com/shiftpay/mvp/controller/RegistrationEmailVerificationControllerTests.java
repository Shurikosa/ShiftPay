package com.shiftpay.mvp.controller;

import com.shiftpay.mvp.TestDataCleaner;
import com.shiftpay.mvp.entity.User;
import com.shiftpay.mvp.repository.UserRepository;
import com.shiftpay.mvp.service.RegistrationEmailDelivery;
import com.shiftpay.mvp.service.RegistrationEmailExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.h2.api.Trigger;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest(properties = "shiftpay.email.verification.pending-confirm-wait-ms=250")
@AutoConfigureMockMvc
@Import(RegistrationEmailVerificationControllerTests.DeliveryConfiguration.class)
class RegistrationEmailVerificationControllerTests {
	private static final String REGISTER = "/api/v1/auth/register";
	private static final String LOGIN = "/api/v1/auth/login";
	private static final String CONFIRM = "/api/v1/auth/email-verification/confirm";
	private static final String RESEND = "/api/v1/auth/email-verification/resend";
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired CapturingDelivery delivery;
	@Autowired ControllableRegistrationExecutor registrationExecutor;
	@Autowired UserRepository users;
	@Autowired PlatformTransactionManager transactionManager;

	@BeforeEach void clean() {
		TestDataCleaner.clean(jdbc);
		delivery.codes.clear();
		delivery.accept = true;
		delivery.entered = null;
		delivery.release = null;
		registrationExecutor.reset();
	}

	@Test void registrationNeedsEmailConfirmationAndDuplicateIsAddressFree() throws Exception {
		register("Worker@Example.com");
		mvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\",\"password\":\"password123\"}"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
		mvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\",\"password\":\"wrong-password\"}"))
				.andExpect(status().isUnauthorized());
		mvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON)
				.content(registration(" worker@example.com ")))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_ALREADY_IN_USE"))
				.andExpect(jsonPath("$.message").value("This email address is already registered. Please choose another."));
		String code = awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("worker@example.com", code))).andExpect(status().isNoContent());
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("worker@example.com", code))).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("EMAIL_VERIFICATION_CODE_INVALID"));
		mvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\",\"password\":\"password123\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isString());
	}

	@Test void concurrentCaseVariantRegistrationsCreateOnlyOneAccount() throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = pool.submit(() -> {
				start.await();
				return mvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON)
						.content(registration("Race@Example.com"))).andReturn().getResponse().getStatus();
			});
			var second = pool.submit(() -> {
				start.await();
				return mvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON)
						.content(registration("race@example.com"))).andReturn().getResponse().getStatus();
			});
			start.countDown();
			assertThat(new int[] {first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(201, 409);
		}
		assertThat(jdbc.queryForObject("select count(*) from users where email = 'race@example.com'", Integer.class))
				.isEqualTo(1);
	}

	@Test void consumedCodeCannotSucceedTwiceUnderConcurrentConfirmation() throws Exception {
		register("worker@example.com");
		String code = awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		CountDownLatch start = new CountDownLatch(1);
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = pool.submit(() -> {
				start.await();
				return mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
						.content(confirm("worker@example.com", code))).andReturn().getResponse().getStatus();
			});
			var second = pool.submit(() -> {
				start.await();
				return mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
						.content(confirm("worker@example.com", code))).andReturn().getResponse().getStatus();
			});
			start.countDown();
			assertThat(new int[] {first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(204, 400);
		}
	}

	@Test void fifthWrongAttemptIsTerminalAndExpiryDoesNotConsumeAttempt() throws Exception {
		register("worker@example.com");
		awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		for (int remaining = 4; remaining >= 1; remaining--) {
			mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
					.content(confirm("worker@example.com", "999999")))
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.attemptsRemaining").value(remaining));
		}
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("worker@example.com", "999999")))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED"))
				.andExpect(jsonPath("$.attemptsRemaining").value(0));
		jdbc.update("update registration_email_verifications set code_expires_at = ?",
				Timestamp.from(Instant.parse("2026-07-01T09:59:59Z")));
		for (String code : new String[] {"999999", "not-six-digits", "123456"}) {
			mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
					.content(confirm("worker@example.com", code)))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED"))
					.andExpect(jsonPath("$.attemptsRemaining").value(0))
					.andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).isNull());
		}
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isEqualTo(5);
	}

	@Test void successfulResendStartsFreshCycleAndResetsAttempts() throws Exception {
		register("worker@example.com");
		awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		for (int i = 0; i < 5; i++) {
			mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
					.content(confirm("worker@example.com", "999999")));
		}
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isEqualTo(5);
		jdbc.update("update registration_verification_events set occurred_at = ? where event_type = 'MESSAGE'",
				Timestamp.from(Instant.parse("2026-07-01T09:58:59Z")));
		String oldCode = delivery.codes.get("worker@example.com");
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\"}"))
				.andExpect(status().isAccepted());
		String newCode = awaitDifferentCode("worker@example.com", oldCode);
		for (int i = 0; i < 100; i++) {
			Integer attempts = jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class);
			if (attempts == 0 && Boolean.TRUE.equals(jdbc.queryForObject(
					"select delivery_accepted from registration_email_verifications", Boolean.class))) break;
			Thread.sleep(20);
		}
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isZero();
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("worker@example.com", newCode))).andExpect(status().isNoContent());
	}

	@Test void expiredCodeReturnsGoneWithoutSpendingAttempt() throws Exception {
		register("worker@example.com");
		String code = awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		jdbc.update("update registration_email_verifications set code_expires_at = ?",
				Timestamp.from(Instant.parse("2026-07-01T09:59:59Z")));
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("worker@example.com", "malformed")))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EMAIL_VERIFICATION_CODE_INVALID"));
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isZero();
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("worker@example.com", code)))
				.andExpect(status().isGone()).andExpect(jsonPath("$.code").value("EMAIL_VERIFICATION_CODE_EXPIRED"));
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isZero();
	}

	@Test void neverFinishingDeliveryTimesOutWithGenericInvalidAndCountsIpOnlyOnce() throws Exception {
		delivery.entered = new CountDownLatch(1);
		delivery.release = new CountDownLatch(1);
		register("worker@example.com");
		assertThat(delivery.entered.await(5, TimeUnit.SECONDS)).isTrue();
		String code = delivery.codes.get("worker@example.com");
		long started = System.nanoTime();
		try {
			mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
					.content(confirm("worker@example.com", code)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("EMAIL_VERIFICATION_CODE_INVALID"));
		}
		finally { delivery.release.countDown(); }
		assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)).isLessThan(1_500);
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events where event_type = 'CONFIRM'", Integer.class))
				.isEqualTo(1);
	}

	@Test void exhaustedConfirmIpLimitReturns429BeforeWaitingForPendingDelivery() throws Exception {
		delivery.entered = new CountDownLatch(1);
		delivery.release = new CountDownLatch(1);
		register("worker@example.com");
		assertThat(delivery.entered.await(5, TimeUnit.SECONDS)).isTrue();
		String code = delivery.codes.get("worker@example.com");
		String addressDigest = jdbc.queryForObject("select address_digest from registration_verification_events "
				+ "where event_type = 'PENDING'", String.class);
		String ipDigest = jdbc.queryForObject("select ip_digest from registration_verification_events "
				+ "where event_type = 'PENDING'", String.class);
		for (int i = 0; i < 20; i++) {
			jdbc.update("insert into registration_verification_events (address_digest, ip_digest, event_type, occurred_at) "
					+ "values (?, ?, 'CONFIRM', ?)", addressDigest, ipDigest,
					Timestamp.from(Instant.parse("2026-07-01T09:59:59Z")));
		}
		try {
			mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
					.content(confirm("worker@example.com", code)))
					.andExpect(status().isTooManyRequests())
					.andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).isNotBlank());
		}
		finally { delivery.release.countDown(); }
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events where event_type = 'CONFIRM'", Integer.class))
				.isEqualTo(20);
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isZero();
	}

	@Test void registrationSurvivesRejectedExecutorAndUnavailableFailureTransactionThenResends() throws Exception {
		jdbc.execute("create trigger fail_verification_updates before update on registration_email_verifications "
				+ "for each row call 'com.shiftpay.mvp.controller.RegistrationEmailVerificationControllerTests$FailOneVerificationUpdate'");
		FailOneVerificationUpdate.failNext.set(true);
		registrationExecutor.rejectOnInvocation(1);
		try {
			mvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content(registration("recover@example.com")))
					.andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNumber());
		}
		finally { jdbc.execute("drop trigger fail_verification_updates"); }

		assertThat(jdbc.queryForObject("select delivery_accepted from registration_email_verifications", Boolean.class)).isFalse();
		assertThat(jdbc.queryForObject("select code_digest is not null from registration_email_verifications", Boolean.class)).isTrue();
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events where event_type = 'PENDING'", Integer.class))
				.isEqualTo(1);
		jdbc.update("update registration_email_verifications set code_expires_at = ?",
				Timestamp.from(Instant.parse("2026-07-01T09:59:59Z")));
		jdbc.update("update registration_verification_events set occurred_at = ? where event_type = 'PENDING'",
				Timestamp.from(Instant.parse("2026-07-01T09:49:59Z")));
		registrationExecutor.reset();
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"recover@example.com\"}"))
				.andExpect(status().isAccepted());
		String resentCode = awaitCode("recover@example.com");
		for (int attempt = 0; attempt < 100; attempt++) {
			if (Boolean.TRUE.equals(jdbc.queryForObject("select delivery_accepted from registration_email_verifications", Boolean.class))) break;
			Thread.sleep(20);
		}
		assertThat(resentCode).matches("[0-9]{6}");
		assertThat(jdbc.queryForObject("select delivery_accepted from registration_email_verifications", Boolean.class)).isTrue();
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events where event_type = 'PENDING'", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events where event_type = 'RESEND'", Integer.class)).isEqualTo(1);
	}

	@Test void correctCodeExposedDuringPendingDeliveryWaitsForProviderOutcome() throws Exception {
		delivery.entered = new CountDownLatch(1);
		delivery.release = new CountDownLatch(1);
		register("worker@example.com");
		assertThat(delivery.entered.await(5, TimeUnit.SECONDS)).isTrue();
		String code = awaitCode("worker@example.com");
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			var future = pool.submit(() -> mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
					.content(confirm("worker@example.com", code))).andReturn().getResponse().getStatus());
			Thread.sleep(100);
			assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isZero();
			delivery.release.countDown();
			assertThat(future.get(5, TimeUnit.SECONDS)).isEqualTo(204);
		}
	}

	@Test void deliveryFailureLeavesNoUsableCodeAndResendIsGeneric() throws Exception {
		delivery.accept = false;
		register("worker@example.com");
		String code = awaitCode("worker@example.com");
		for (int i = 0; i < 50 && jdbc.queryForObject(
				"select code_digest is null from registration_email_verifications", Boolean.class) != Boolean.TRUE; i++) Thread.sleep(20);
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("worker@example.com", code)))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EMAIL_VERIFICATION_CODE_INVALID"));
		for (String email : new String[] {"worker@example.com", "unknown@example.com"}) {
			mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
					.content("{\"email\":\"" + email + "\"}"))
					.andExpect(status().isAccepted()).andExpect(jsonPath("$.message")
							.value("If verification is pending, check your email for a code."));
		}
	}

	@Test void failedResendKeepsPreviousAcceptedCodeAndDoesNotSpendResend() throws Exception {
		register("worker@example.com");
		String oldCode = awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		jdbc.update("update registration_email_verifications set failed_attempt_count = 3");
		jdbc.update("update registration_verification_events set occurred_at = ? where event_type = 'MESSAGE'",
				Timestamp.from(Instant.parse("2026-07-01T09:58:59Z")));
		delivery.accept = false;
		registrationExecutor.reset();
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\"}"))
				.andExpect(status().isAccepted());
		assertThat(registrationExecutor.awaitInvocation(2, 3, TimeUnit.SECONDS)).isTrue();
		for (int i = 0; i < 100; i++) {
			Integer pending = jdbc.queryForObject("select count(*) from registration_verification_events "
					+ "where event_type = 'PENDING'", Integer.class);
			if (pending == 0) break;
			Thread.sleep(20);
		}
		assertThat(jdbc.queryForObject("select resend_count from registration_email_verifications", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isEqualTo(3);
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events "
				+ "where event_type in ('RESEND','PENDING')", Integer.class)).isZero();
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("worker@example.com", oldCode))).andExpect(status().isNoContent());
	}

	@Test void rejectedDeliveryExecutorPersistsFailureAndDoesNotLeavePendingQuota() throws Exception {
		register("worker@example.com");
		String previousCode = awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		jdbc.update("update registration_email_verifications set failed_attempt_count = 2");
		String previousDigest = jdbc.queryForObject("select code_digest from registration_email_verifications", String.class);
		jdbc.update("update registration_verification_events set occurred_at = ? where event_type = 'MESSAGE'",
				Timestamp.from(Instant.parse("2026-07-01T09:58:59Z")));
		registrationExecutor.rejectOnInvocation(2);
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\"}"))
				.andExpect(status().isAccepted());
		assertThat(registrationExecutor.awaitInvocation(2, 3, TimeUnit.SECONDS)).isTrue();
		for (int i = 0; i < 100; i++) {
			if (jdbc.queryForObject("select count(*) from registration_verification_events where event_type = 'PENDING'", Integer.class) == 0
					&& jdbc.queryForObject("select pending_code_digest is null from registration_email_verifications", Boolean.class)) break;
			Thread.sleep(20);
		}
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events where event_type = 'PENDING'", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select code_digest from registration_email_verifications", String.class)).isEqualTo(previousDigest);
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isEqualTo(2);
		assertThat(jdbc.queryForObject("select resend_count from registration_email_verifications", Integer.class)).isZero();
		assertThat(delivery.codes.get("worker@example.com")).isEqualTo(previousCode);

		registrationExecutor.reset();
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\"}"))
				.andExpect(status().isAccepted());
		awaitResendAccepted("worker@example.com", 1);
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events where event_type = 'PENDING'", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select failed_attempt_count from registration_email_verifications", Integer.class)).isZero();
	}

	@Test void pendingVerifiedAndUnknownResendHaveSameHttpResponseUnderUserRowLock() throws Exception {
		register("pending@example.com");
		awaitCode("pending@example.com");
		awaitAccepted("pending@example.com");
		register("verified@example.com");
		String verifiedCode = awaitCode("verified@example.com");
		awaitAccepted("verified@example.com");
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("verified@example.com", verifiedCode))).andExpect(status().isNoContent());

		MvcResult verified = resendResponse("verified@example.com");
		MvcResult unknown = resendResponse("unknown@example.com");
		CountDownLatch rowLocked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		try (ExecutorService holders = Executors.newSingleThreadExecutor();
				ExecutorService requests = Executors.newSingleThreadExecutor()) {
			var holder = holders.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
				jdbc.queryForObject("select id from users where email = 'pending@example.com' for update", Long.class);
				jdbc.queryForObject("select normalized_email from email_identity_locks "
						+ "where normalized_email = 'pending@example.com' for update", String.class);
				rowLocked.countDown();
				try { release.await(3, TimeUnit.SECONDS); }
				catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
			}));
			assertThat(rowLocked.await(2, TimeUnit.SECONDS)).isTrue();
			var pendingFuture = requests.submit(() -> resendResponse("pending@example.com"));
			MvcResult pending;
			try {
				pending = pendingFuture.get(650, TimeUnit.MILLISECONDS);
			}
			finally { release.countDown(); }
			holder.get(3, TimeUnit.SECONDS);
			assertThat(pending.getResponse().getStatus()).isEqualTo(202);
			assertThat(pending.getResponse().getContentAsString()).isEqualTo(verified.getResponse().getContentAsString())
					.isEqualTo(unknown.getResponse().getContentAsString());
			assertThat(headers(pending)).isEqualTo(headers(verified)).isEqualTo(headers(unknown));
		}
	}

	private MvcResult resendResponse(String email) throws Exception {
		return mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\"}")).andReturn();
	}

	private Map<String, String> headers(MvcResult result) {
		Map<String, String> values = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		for (String name : result.getResponse().getHeaderNames()) {
			values.put(name, String.join(",", result.getResponse().getHeaders(name)));
		}
		return values;
	}

	@Test void expiredInFlightDeliveryCanBeReplacedAfterProcessRestart() throws Exception {
		register("worker@example.com");
		awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		jdbc.update("update registration_verification_events set occurred_at = ? where event_type = 'MESSAGE'",
				Timestamp.from(Instant.parse("2026-07-01T09:40:00Z")));
		jdbc.update("update registration_email_verifications set pending_code_digest = ?, pending_code_expires_at = ?",
				"0".repeat(64), Timestamp.from(Instant.parse("2026-07-01T09:49:59Z")));
		jdbc.update("insert into registration_verification_events "
				+ "(address_digest, ip_digest, event_type, occurred_at) "
				+ "select address_digest, ip_digest, 'PENDING', ? from registration_verification_events "
				+ "where event_type = 'MESSAGE'", Timestamp.from(Instant.parse("2026-07-01T09:40:00Z")));
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\"}"))
				.andExpect(status().isAccepted());
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events "
				+ "where event_type = 'PENDING' and occurred_at < ?", Integer.class,
				Timestamp.from(Instant.parse("2026-07-01T09:50:00Z")))).isZero();
	}

	@Test void cooldownAndConfirmIpLimitReturnExactWholeSecondRetryAfter() throws Exception {
		register("worker@example.com");
		awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\"}"))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.message").value("If verification is pending, check your email for a code."))
				.andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).isNull());
		for (int i = 0; i < 20; i++) {
			mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
					.content(confirm("unknown@example.com", "000000"))).andExpect(status().isBadRequest());
		}
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("unknown@example.com", "000000")))
				.andExpect(status().isTooManyRequests())
				.andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).isEqualTo("3600"));
	}

	@Test void addressCooldownAndRollingLimitsSuppressDeliveryWithGeneric202() throws Exception {
		register("worker@example.com");
		awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		String originalCode = delivery.codes.get("worker@example.com");
		for (String email : new String[] {"worker@example.com", "unknown@example.com"}) {
			mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
					.content("{\"email\":\"" + email + "\"}"))
					.andExpect(status().isAccepted())
					.andExpect(jsonPath("$.message").value("If verification is pending, check your email for a code."))
					.andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).isNull());
		}
		assertThat(delivery.codes.get("worker@example.com")).isEqualTo(originalCode);

		jdbc.update("update registration_verification_events set occurred_at = ? where event_type = 'MESSAGE'",
				Timestamp.from(Instant.parse("2026-07-01T08:00:00Z")));
		for (int resend = 0; resend < 3; resend++) {
			if (resend > 0) jdbc.update("update registration_verification_events set occurred_at = ? where event_type = 'RESEND'",
					Timestamp.from(Instant.parse("2026-07-01T09:58:59Z")));
			mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
					.content("{\"email\":\"worker@example.com\"}"))
					.andExpect(status().isAccepted());
			awaitResendAccepted("worker@example.com", resend + 1);
		}
		String beforeLimited = delivery.codes.get("worker@example.com");
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\"}"))
				.andExpect(status().isAccepted());
		assertThat(delivery.codes.get("worker@example.com")).isEqualTo(beforeLimited);
		assertThat(jdbc.queryForObject("select resend_count from registration_email_verifications", Integer.class)).isEqualTo(3);
	}

	@Test void verifiedPendingAndUnknownAddressesReturnIdenticalResendResponse() throws Exception {
		register("pending@example.com");
		register("verified@example.com");
		String verifiedCode = awaitCode("verified@example.com");
		awaitAccepted("verified@example.com");
		mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON)
				.content(confirm("verified@example.com", verifiedCode))).andExpect(status().isNoContent());
		String[] addresses = {"pending@example.com", "verified@example.com", "unknown@example.com"};
		String body = null;
		for (String address : addresses) {
			var result = mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
					.content("{\"email\":\"" + address + "\"}"))
					.andExpect(status().isAccepted()).andReturn();
			String current = result.getResponse().getContentAsString();
			if (body == null) body = current;
			else assertThat(current).isEqualTo(body);
		}
	}

	@Test void fiveMessagesPerDayIncludesInitialMailAndSuppressesSixthDelivery() throws Exception {
		register("worker@example.com");
		awaitCode("worker@example.com");
		awaitAccepted("worker@example.com");
		jdbc.update("update registration_verification_events set occurred_at = ? where event_type = 'MESSAGE'",
				Timestamp.from(Instant.parse("2026-07-01T08:00:00Z")));
		for (int resend = 0; resend < 4; resend++) {
			jdbc.update("update registration_verification_events set occurred_at = ? where event_type = 'RESEND'",
					Timestamp.from(Instant.parse("2026-07-01T08:00:00Z")));
			mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
					.content("{\"email\":\"worker@example.com\"}"))
					.andExpect(status().isAccepted());
			awaitResendAccepted("worker@example.com", resend + 1);
		}
		assertThat(jdbc.queryForObject("select count(*) from registration_verification_events "
				+ "where event_type in ('MESSAGE','RESEND')", Integer.class)).isEqualTo(5);
		String deliveredCode = delivery.codes.get("worker@example.com");
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"worker@example.com\"}"))
				.andExpect(status().isAccepted());
		assertThat(delivery.codes.get("worker@example.com")).isEqualTo(deliveredCode);
		assertThat(jdbc.queryForObject("select resend_count from registration_email_verifications", Integer.class)).isEqualTo(4);
	}

	@Test void dummyResendEnforcesTwentyRequestsPerIp() throws Exception {
		for (int i = 0; i < 20; i++) {
			mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
					.content("{\"email\":\"dummy." + i + "@example.com\"}"))
					.andExpect(status().isAccepted());
		}
		mvc.perform(post(RESEND).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"dummy.20@example.com\"}"))
				.andExpect(status().isTooManyRequests())
				.andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).isEqualTo("3600"));
	}

	private void register(String email) throws Exception {
		mvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content(registration(email)))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.accessToken").doesNotExist());
	}

	private String registration(String email) {
		return "{\"email\":\"" + email + "\",\"password\":\"password123\","
				+ "\"firstName\":\"Test\",\"lastName\":\"Worker\",\"role\":\"WORKER\"}";
	}

	private String confirm(String email, String code) {
		return "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}";
	}

	private String awaitCode(String email) throws InterruptedException {
		for (int i = 0; i < 100; i++) {
			String code = delivery.codes.get(email);
			if (code != null) return code;
			Thread.sleep(20);
		}
		throw new AssertionError("Verification delivery did not capture a code");
	}

	private String awaitDifferentCode(String email, String previous) throws InterruptedException {
		for (int i = 0; i < 100; i++) {
			String code = delivery.codes.get(email);
			if (code != null && !code.equals(previous)) return code;
			Thread.sleep(20);
		}
		throw new AssertionError("A new verification code was not delivered");
	}

	private void awaitAccepted(String email) throws InterruptedException {
		for (int i = 0; i < 100; i++) {
			Boolean accepted = jdbc.queryForObject("select delivery_accepted from registration_email_verifications v "
					+ "join users u on u.id = v.user_id where u.email = ?", Boolean.class, email);
			if (Boolean.TRUE.equals(accepted)) return;
			Thread.sleep(20);
		}
		throw new AssertionError("Verification delivery did not finish");
	}

	private void awaitResendAccepted(String email, int expectedCount) throws InterruptedException {
		for (int i = 0; i < 100; i++) {
			Integer count = jdbc.queryForObject("select count(*) from registration_verification_events "
					+ "where event_type = 'RESEND'", Integer.class);
			if (count >= expectedCount) return;
			Thread.sleep(20);
		}
		throw new AssertionError("Resend delivery did not complete");
	}

	@TestConfiguration static class DeliveryConfiguration {
		@Bean @Primary CapturingDelivery capturingDelivery() { return new CapturingDelivery(); }
		@Bean(destroyMethod = "close") @Primary ControllableRegistrationExecutor testRegistrationEmailExecutor() {
			return new ControllableRegistrationExecutor();
		}
		@Bean @Primary Clock verificationClock() {
			return Clock.fixed(Instant.parse("2026-07-01T10:00:00Z"), ZoneOffset.UTC);
		}
	}

	public static class FailOneVerificationUpdate implements Trigger {
		static final java.util.concurrent.atomic.AtomicBoolean failNext = new java.util.concurrent.atomic.AtomicBoolean();
		@Override public void init(Connection connection, String schemaName, String triggerName,
				String tableName, boolean before, int type) { }
		@Override public void fire(Connection connection, Object[] oldRow, Object[] newRow) throws SQLException {
			if (failNext.compareAndSet(true, false)) throw new SQLException("simulated transient completion write failure");
		}
		@Override public void close() { }
		@Override public void remove() { }
	}

	static class CapturingDelivery implements RegistrationEmailDelivery {
		final Map<String, String> codes = new ConcurrentHashMap<>();
		volatile boolean accept = true;
		volatile CountDownLatch entered;
		volatile CountDownLatch release;
		@Override public boolean deliver(Message message) {
			codes.put(message.recipient(), message.code());
			if (entered != null) entered.countDown();
			if (release != null) {
				try { release.await(5, TimeUnit.SECONDS); }
				catch (InterruptedException exception) { Thread.currentThread().interrupt(); return false; }
			}
			return accept;
		}
	}

	static class ControllableRegistrationExecutor implements RegistrationEmailExecutor, AutoCloseable {
		private final ExecutorService delegate = Executors.newVirtualThreadPerTaskExecutor();
		private final AtomicInteger invocations = new AtomicInteger();
		private volatile int rejectInvocation = -1;
		private volatile CountDownLatch invocationLatch = new CountDownLatch(0);
		void rejectOnInvocation(int invocation) {
			invocations.set(0);
			rejectInvocation = invocation;
			invocationLatch = new CountDownLatch(invocation);
		}
		boolean awaitInvocation(int invocation, long timeout, TimeUnit unit) throws InterruptedException {
			return invocationLatch.await(timeout, unit);
		}
		void reset() {
			invocations.set(0);
			rejectInvocation = -1;
			invocationLatch = new CountDownLatch(0);
		}
		@Override public void execute(Runnable task) {
			int invocation = invocations.incrementAndGet();
			if (invocationLatch.getCount() > 0) invocationLatch.countDown();
			if (invocation == rejectInvocation) {
				rejectInvocation = -1;
				throw new RejectedExecutionException("test executor rejection");
			}
			delegate.execute(task);
		}
		@Override public void close() { delegate.close(); }
	}
}
