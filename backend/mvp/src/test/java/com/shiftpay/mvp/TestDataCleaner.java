package com.shiftpay.mvp;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Shared test utility that removes persisted MVP data between integration tests.
 *
 * <p>Tables are cleared from children to parents: attendance references shifts and users, shifts reference
 * companies and users, and users reference companies. This keeps tests isolated while avoiding foreign-key
 * violations.</p>
 */
public final class TestDataCleaner {
	/** Legacy test fixtures explicitly complete verification before exercising unrelated endpoints. */
	public static void verifyRegisteredUser(JdbcTemplate jdbcTemplate, String email) {
		jdbcTemplate.update("update users set email_verified_at = current_timestamp where email = ?", email);
	}

	/**
	 * Prevents instantiation of the static cleanup utility.
	 */
	private TestDataCleaner() {
	}

	/**
	 * Deletes mutable test data so each integration test starts from an empty application dataset.
	 *
	 * @param jdbcTemplate JDBC helper connected to the test database
	 */
	public static void clean(JdbcTemplate jdbcTemplate) {
		jdbcTemplate.update("delete from registration_verification_events");
		jdbcTemplate.update("delete from registration_email_verifications");
		jdbcTemplate.update("delete from registration_attempt_events");
		jdbcTemplate.update("delete from password_reset_requests");
		jdbcTemplate.update("delete from password_reset_events");
		jdbcTemplate.update("delete from credential_security_events");
		jdbcTemplate.update("delete from pending_email_changes");
		jdbcTemplate.update("delete from email_identity_locks");
		jdbcTemplate.update("delete from payout_request_items");
		jdbcTemplate.update("delete from payout_requests");
		jdbcTemplate.update("delete from shift_pause_intervals");
		jdbcTemplate.update("delete from pay_segments");
		jdbcTemplate.update("delete from pay_calculations");
		jdbcTemplate.update("delete from shift_attendance");
		jdbcTemplate.update("delete from shift_sessions");
		jdbcTemplate.update("delete from pay_policy_rules");
		jdbcTemplate.update("update pay_policies set current_version_id = null");
		jdbcTemplate.update("delete from pay_policy_versions");
		jdbcTemplate.update("delete from pay_policies");
		jdbcTemplate.update("delete from users");
		jdbcTemplate.update("delete from companies");
	}
}
