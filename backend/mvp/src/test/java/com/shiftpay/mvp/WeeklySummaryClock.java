package com.shiftpay.mvp;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

public class WeeklySummaryClock extends Clock {
	private Instant now;
	private Runnable beforeRead;

	public void set(Instant now) {
		this.now = now;
		this.beforeRead = null;
	}

	public void onNextRead(Runnable action) {
		beforeRead = action;
	}

	@Override
	public Instant instant() {
		if (beforeRead != null) {
			Runnable action = beforeRead;
			beforeRead = null;
			action.run();
		}
		return now == null ? Instant.now() : now;
	}

	@Override
	public ZoneId getZone() {
		return ZoneOffset.UTC;
	}

	@Override
	public Clock withZone(ZoneId zone) {
		return Clock.fixed(instant(), zone);
	}

	@TestConfiguration
	public static class Configuration {
		@Bean
		@Primary
		WeeklySummaryClock weeklySummaryClock() {
			return new WeeklySummaryClock();
		}
	}
}
