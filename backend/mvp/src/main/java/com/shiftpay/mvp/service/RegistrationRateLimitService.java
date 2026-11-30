package com.shiftpay.mvp.service;

import com.shiftpay.mvp.exception.ApiErrorException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.HexFormat;
import java.util.List;

/** Persists public registration attempts even when a duplicate address is rejected. */
@Service
public class RegistrationRateLimitService {
	private static final Duration WINDOW = Duration.ofHours(1);
	private final JdbcTemplate jdbc;
	private final EmailIdentityLockService locks;
	private final Clock clock;
	private final byte[] digestKey;

	public RegistrationRateLimitService(JdbcTemplate jdbc, EmailIdentityLockService locks, Clock clock,
			@Value("${shiftpay.password-reset.digest-secret}") String digestSecret) {
		this.jdbc = jdbc;
		this.locks = locks;
		this.clock = clock;
		this.digestKey = digestSecret.getBytes(StandardCharsets.UTF_8);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void recordAttempt(String clientIp) {
		String ipDigest = digest(clientIp);
		locks.acquire("register-ip:" + ipDigest);
		Instant now = clock.instant();
		List<Instant> recent = jdbc.query("select occurred_at from registration_attempt_events "
				+ "where ip_digest = ? and occurred_at > ? order by occurred_at",
				(rs, rowNum) -> rs.getTimestamp(1).toInstant(), ipDigest, Timestamp.from(now.minus(WINDOW)));
		if (recent.size() >= 20) {
			Instant availableAt = recent.get(recent.size() - 20).plus(WINDOW);
			long nanos = Duration.between(now, availableAt).toNanos();
			long seconds = Math.max(1, (nanos + 999_999_999L) / 1_000_000_000L);
			throw new ApiErrorException(HttpStatus.TOO_MANY_REQUESTS, "REGISTRATION_RATE_LIMITED",
					"Please try again later.", seconds, null);
		}
		jdbc.update("insert into registration_attempt_events (ip_digest, occurred_at) values (?, ?)",
				ipDigest, Timestamp.from(now));
	}

	private String digest(String value) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(digestKey, "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(
					("registration-ip:" + value).getBytes(StandardCharsets.UTF_8)));
		}
		catch (Exception exception) {
			throw new IllegalStateException("Registration rate-limit digest unavailable", exception);
		}
	}
}
