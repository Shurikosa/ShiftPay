package com.shiftpay.mvp.controller;

import com.shiftpay.mvp.TestDataCleaner;
import com.shiftpay.mvp.WeeklySummaryClock;
import com.shiftpay.mvp.dto.PayPolicyUpdateRequest;
import com.shiftpay.mvp.entity.AttendanceStatus;
import com.shiftpay.mvp.entity.Company;
import com.shiftpay.mvp.entity.PayPolicyStackingStrategy;
import com.shiftpay.mvp.entity.PaymentStatus;
import com.shiftpay.mvp.entity.Role;
import com.shiftpay.mvp.entity.ShiftAttendance;
import com.shiftpay.mvp.entity.ShiftSession;
import com.shiftpay.mvp.entity.ShiftStatus;
import com.shiftpay.mvp.entity.User;
import com.shiftpay.mvp.repository.CompanyRepository;
import com.shiftpay.mvp.repository.ShiftAttendanceRepository;
import com.shiftpay.mvp.repository.ShiftSessionRepository;
import com.shiftpay.mvp.repository.UserRepository;
import com.shiftpay.mvp.security.AuthenticatedUserPrincipal;
import com.shiftpay.mvp.security.JwtService;
import com.shiftpay.mvp.service.PayPolicyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.json.JsonCompareMode;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import static com.shiftpay.mvp.entity.PaymentStatus.PAID;
import static com.shiftpay.mvp.entity.PaymentStatus.PAYMENT_REQUESTED;
import static com.shiftpay.mvp.entity.PaymentStatus.UNPAID;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:weekly;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")
@DirtiesContext
@Import(WeeklySummaryClock.Configuration.class)
@AutoConfigureMockMvc
class WorkerWeeklySummaryControllerTests {
	private static final String PATH = "/api/v1/me/weekly-summary";
	private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
	private static final String END = "2026-12-30T12:00:00Z";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtService jwt;
	@Autowired UserRepository users;
	@Autowired CompanyRepository companies;
	@Autowired ShiftSessionRepository shifts;
	@Autowired PayPolicyService policies;
	@Autowired WeeklySummaryClock clock;
	@Autowired ShiftAttendanceRepository attendance;

	private Company company;
	private User worker;
	private User foreman;
	private int shiftIndex;

	@BeforeEach
	void setup() {
		TestDataCleaner.clean(jdbc);
		clock.set(Instant.parse(END));
		company = company("Ohio Stripe", "OHIO");
		worker = user("john", Role.WORKER, company);
		foreman = user("foreman", Role.FOREMAN, company);
		policies.initializeDefaultPolicy(company, foreman);
	}

	@Test
	void requiresAnActiveWorkerSession() throws Exception {
		mvc.perform(get(PATH)).andExpect(status().isUnauthorized()).andExpect(noStore());
		mvc.perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
				.andExpect(status().isUnauthorized()).andExpect(noStore());
		String expired = new JwtService("shiftpay-dev-secret-change-me", -1).generateAccessToken(worker);
		mvc.perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
				.andExpect(status().isUnauthorized()).andExpect(noStore());
		read(foreman).andExpect(status().isForbidden());
		read(user("admin", Role.ADMIN, null)).andExpect(status().isForbidden());
		String token = bearer(worker);
		worker.setCredentialVersion(worker.getCredentialVersion() + 1);
		users.saveAndFlush(worker);
		mvc.perform(get(PATH).header(HttpHeaders.AUTHORIZATION, token))
				.andExpect(status().isUnauthorized()).andExpect(noStore())
				.andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
	}

	@Test
	void reportsMissingCompanyPolicyAndInvalidBoundaries() throws Exception {
		conflict(read(user("unassigned", Role.WORKER, null)), "COMPANY_REQUIRED");
		jdbc.update("update pay_policies set current_version_id = null");
		conflict(read(worker), "PAY_POLICY_REQUIRED");
		policies.updateMyPayPolicy(new PayPolicyUpdateRequest(DayOfWeek.MONDAY, PayPolicyStackingStrategy.ADD, List.of()),
				new AuthenticatedUserPrincipal(foreman.getId(), foreman.getEmail(), foreman.getRole()));
		company.setTimeZone("+02:00");
		companies.saveAndFlush(company);
		conflict(read(worker), "WEEKLY_SUMMARY_UNAVAILABLE");
	}

	@Test
	void rejectsMalformedStoredWeekStart() throws Exception {
		jdbc.execute("alter table pay_policy_versions drop constraint ck_pay_policy_versions_week_starts_on");
		jdbc.update("update pay_policy_versions set week_starts_on = 'INVALID'");
		conflict(read(worker), "WEEKLY_SUMMARY_UNAVAILABLE");
	}

	@Test
	void accountReadFailureDuringAuthenticationReturnsAnErrorEnvelope() throws Exception {
		jdbc.execute("alter table users rename column credential_version to unavailable_version");
		try {
			assertReadFailure(read(worker), "Authentication failed");
		}
		finally {
			jdbc.execute("alter table users rename column unavailable_version to credential_version");
		}
	}

	@Test
	void readFailuresReturnAnErrorEnvelope() throws Exception {
		jdbc.execute("alter table shift_attendance rename column calculated_salary to unavailable_salary");
		try {
			assertReadFailure(read(worker), "Weekly summary read failed");
		}
		finally {
			jdbc.execute("alter table shift_attendance rename column unavailable_salary to calculated_salary");
		}
	}

	private void assertReadFailure(ResultActions response, String message) throws Exception {
		response.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.timestamp").exists())
				.andExpect(jsonPath("$.status").value(500))
				.andExpect(jsonPath("$.error").value("Internal Server Error"))
				.andExpect(jsonPath("$.message").value(message))
				.andExpect(jsonPath("$.path").value(PATH))
				.andExpect(jsonPath("$.amounts").doesNotHaveJsonPath());
	}

	@Test
	void apiExampleAndPaymentTransitionsUseSettlementAmounts() throws Exception {
		closed(END, 420, "140.00", PAID, "EUR");
		ShiftAttendance pending = closed(END, 467, "116.75", UNPAID, "EUR");
		String expected = """
				{"timeZone":"Europe/Berlin","weekStart":"2026-12-27T23:00:00Z",
				 "weekEndExclusive":"2027-01-03T23:00:00Z","workedMinutes":887,
				 "amounts":[{"currencyLabel":"EUR","earnings":256.75,"unpaid":116.75}],
				 "hasUnknownCurrency":false}
				""";
		assertSummary(expected);
		pending.setPaymentStatus(PAYMENT_REQUESTED);
		attendance.saveAndFlush(pending);
		assertSummary(expected);
		pending.setPaymentStatus(PAID);
		attendance.saveAndFlush(pending);
		assertSummary(expected.replace("116.75", "0.00"));
	}

	@Test
	void apiMixedExamplePreservesNullsAndUnknownCurrency() throws Exception {
		closed(END, 420, "140.00", PAID, "EUR");
		closed(END, null, null, UNPAID, "грн");
		closed(END, 60, "99.99", UNPAID, null);
		assertSummary("""
				{"timeZone":"Europe/Berlin","weekStart":"2026-12-27T23:00:00Z",
				 "weekEndExclusive":"2027-01-03T23:00:00Z","workedMinutes":null,
				 "amounts":[{"currencyLabel":"EUR","earnings":140.00,"unpaid":0.00},
				            {"currencyLabel":"грн","earnings":null,"unpaid":null}],
				 "hasUnknownCurrency":true}
				""");
	}

	@Test
	void emptyWeekAndRealZeroAreDistinct() throws Exception {
		read(worker).andExpect(status().isOk()).andExpect(jsonPath("$.workedMinutes").value(0))
				.andExpect(jsonPath("$.amounts").isEmpty()).andExpect(jsonPath("$.hasUnknownCurrency").value(false));
		closed(END, 0, "0.00", UNPAID, "EUR");
		read(worker).andExpect(status().isOk()).andExpect(jsonPath("$.workedMinutes").value(0))
				.andExpect(content().string(containsString("\"earnings\":0.00,\"unpaid\":0.00")));
	}

	@Test
	void missingValuesOnlyInvalidateAffectedMetricsAndLabels() throws Exception {
		closed(END, 10, null, PAID, "EUR");
		closed(END, 20, "1.01", UNPAID, "EUR");
		closed(END, 30, null, PAYMENT_REQUESTED, "eur");
		closed(END, 40, "2.02", PAID, "eur");
		closed(END, 50, "3.03", UNPAID, null);
		closed(END, 60, "4.04", UNPAID, "\uE000");
		closed(END, 70, "5.05", UNPAID, "💶");
		assertSummary("""
				{"timeZone":"Europe/Berlin","weekStart":"2026-12-27T23:00:00Z",
				 "weekEndExclusive":"2027-01-03T23:00:00Z","workedMinutes":280,
				 "amounts":[{"currencyLabel":"EUR","earnings":null,"unpaid":1.01},
				            {"currencyLabel":"eur","earnings":null,"unpaid":null},
				            {"currencyLabel":"\uE000","earnings":4.04,"unpaid":4.04},
				            {"currencyLabel":"💶","earnings":5.05,"unpaid":5.05}],
				 "hasUnknownCurrency":true}
				""");
	}

	@Test
	void unknownPaymentStatesLeaveEarningsAvailable() throws Exception {
		ShiftAttendance missing = closed(END, 1, "1.00", UNPAID, "EUR");
		closed(END, 2, "10.00", UNPAID, "USD");
		jdbc.execute("alter table shift_attendance drop constraint ck_shift_attendance_payment_status");
		jdbc.execute("alter table shift_attendance alter column payment_status drop not null");
		jdbc.update("update shift_attendance set payment_status = 'LEGACY'");
		jdbc.update("update shift_attendance set payment_status = null where id = ?", missing.getId());
		read(worker).andExpect(status().isOk()).andExpect(jsonPath("$.workedMinutes").value(3))
				.andExpect(jsonPath("$.amounts[0].earnings").value(1))
				.andExpect(jsonPath("$.amounts[1].earnings").value(10))
				.andExpect(jsonPath("$.amounts[0].unpaid").value(nullValue()))
				.andExpect(jsonPath("$.amounts[1].unpaid").value(nullValue()));
	}

	@Test
	void scopesAllRowsIndependentlyOfHistoryAndRejectsOnlyScopedMissingEnds() throws Exception {
		for (int index = 0; index < 7; index++) {
			closed(END, 1, "0.01", UNPAID, "EUR");
		}
		User other = user("other", Role.WORKER, company);
		Company previous = company("Previous", "OLD");
		for (String end : new String[]{END, null}) {
			record(company, other, ShiftStatus.CLOSED, AttendanceStatus.APPROVED, end, 100, "100.00", PAID, "EUR");
			record(previous, worker, ShiftStatus.CLOSED, AttendanceStatus.APPROVED, end, 100, "100.00", PAID, "EUR");
			record(company, worker, ShiftStatus.CLOSED, AttendanceStatus.JOINED, end, 100, "100.00", PAID, "EUR");
			record(company, worker, ShiftStatus.ACTIVE, AttendanceStatus.APPROVED, end, 100, "100.00", PAID, "EUR");
		}
		read(worker).andExpect(status().isOk()).andExpect(jsonPath("$.workedMinutes").value(7))
				.andExpect(jsonPath("$.amounts[0].earnings").value(0.07))
				.andExpect(jsonPath("$.amounts[0].unpaid").value(0.07));
		closed(null, 1, "0.01", UNPAID, "EUR");
		conflict(read(worker), "WEEKLY_SUMMARY_UNAVAILABLE");
	}

	@Test
	void includesWholeRecordsByEndInstantAndReevaluatesTheCurrentPolicy() throws Exception {
		closed("2026-12-27T22:59:59Z", 5, "5.00", UNPAID, "EUR");
		closed("2026-12-28T00:00:00+01:00", 30, "30.00", UNPAID, "EUR");
		closed("2026-12-28T01:00:00+01:00", 180, "180.00", UNPAID, "EUR");
		closed("2027-01-03T22:59:59Z", 10, "10.00", UNPAID, "EUR");
		closed("2027-01-03T23:00:00Z", 20, "20.00", UNPAID, "EUR");
		read(worker).andExpect(status().isOk()).andExpect(jsonPath("$.workedMinutes").value(220));
		policies.updateMyPayPolicy(new PayPolicyUpdateRequest(DayOfWeek.SUNDAY, PayPolicyStackingStrategy.ADD, List.of()),
				new AuthenticatedUserPrincipal(foreman.getId(), foreman.getEmail(), foreman.getRole()));
		read(worker).andExpect(status().isOk())
				.andExpect(jsonPath("$.weekStart").value("2026-12-26T23:00:00Z"))
				.andExpect(jsonPath("$.weekEndExclusive").value("2027-01-02T23:00:00Z"))
				.andExpect(jsonPath("$.workedMinutes").value(215))
				.andExpect(jsonPath("$.amounts[0].earnings").value(215));
	}

	@ParameterizedTest
	@CsvSource({
			"2026-03-29T12:00:00Z,2026-03-22T23:00:00Z,2026-03-29T22:00:00Z",
			"2026-10-25T12:00:00Z,2026-10-18T22:00:00Z,2026-10-25T23:00:00Z"
	})
	void resolvesBothDstBoundariesIndependently(String now, String start, String end) throws Exception {
		clock.set(Instant.parse(now));
		closed(Instant.parse(end).minusSeconds(1).toString(), 1, "1.00", UNPAID, "EUR");
		closed(end, 2, "2.00", UNPAID, "EUR");
		read(worker).andExpect(status().isOk()).andExpect(jsonPath("$.weekStart").value(start))
				.andExpect(jsonPath("$.weekEndExclusive").value(end)).andExpect(jsonPath("$.workedMinutes").value(1));
	}

	@Test
	void lastFiveShiftsProductionScenario() throws Exception {
		clock.set(Instant.parse("2026-12-26T11:00:00Z"));
		ShiftAttendance friday = closed("2026-12-25T17:00:00+01:00", 480, "160.00", UNPAID, "EUR");
		ShiftAttendance thursday = closed("2026-12-24T16:00:00+01:00", 420, "140.00", PAID, "EUR");
		ShiftAttendance wednesday = record(company, worker, ShiftStatus.OPEN, AttendanceStatus.JOINED,
				null, null, null, UNPAID, "EUR");
		ShiftAttendance tuesday = record(company, worker, ShiftStatus.CANCELLED, AttendanceStatus.JOINED,
				null, null, null, UNPAID, "EUR");
		ShiftAttendance monday = record(company, worker, ShiftStatus.DISCARDED, AttendanceStatus.APPROVED,
				"2026-12-21T08:02:00+01:00", null, null, UNPAID, "EUR");
		List<ShiftAttendance> recent = List.of(friday, thursday, wednesday, tuesday, monday);
		List<String> starts = List.of("2026-12-25T09:00:00+01:00", "2026-12-24T09:00:00+01:00",
				"2026-12-23T10:00:00+01:00", "2026-12-22T10:00:00+01:00", "2026-12-21T08:00:00+01:00");
		for (int index = 0; index < recent.size(); index++) {
			ShiftAttendance row = recent.get(index);
			row.setJoinedAt(OffsetDateTime.parse(starts.get(index)));
			if (row.getShiftSession().getActualEndTime() != null) {
				row.getShiftSession().setActualStartTime(row.getJoinedAt());
				shifts.saveAndFlush(row.getShiftSession());
			}
		}
		attendance.saveAllAndFlush(recent);
		saveBreakdown(friday, "[]");
		saveBreakdown(thursday, "invalid");
		ResultActions history = mvc.perform(get("/api/v1/me/shifts/page").param("limit", "5")
				.header(HttpHeaders.AUTHORIZATION, bearer(worker)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(5))
				.andExpect(jsonPath("$.items[0].payCalculation.snapshotStatus").value("COMPLETE"))
				.andExpect(jsonPath("$.items[1].payCalculation.snapshotStatus").value("UNAVAILABLE"));
		for (int index = 0; index < recent.size(); index++) {
			history.andExpect(jsonPath("$.items[" + index + "].attendanceId").value(recent.get(index).getId()));
		}
		assertSummary("""
				{"timeZone":"Europe/Berlin","weekStart":"2026-12-20T23:00:00Z",
				 "weekEndExclusive":"2026-12-27T23:00:00Z","workedMinutes":900,
				 "amounts":[{"currencyLabel":"EUR","earnings":300.00,"unpaid":160.00}],
				 "hasUnknownCurrency":false}
				""");
	}

	private void saveBreakdown(ShiftAttendance row, String rules) {
		jdbc.update("""
				insert into pay_calculations (attendance_id, shift_session_id, pay_policy_version_id,
					total_raw_seconds, total_raw_minutes_exact, total_base_amount, total_premium_amount, total_amount)
				select a.id, a.shift_session_id, p.current_version_id, a.worked_minutes * 60, a.worked_minutes,
					a.calculated_salary, 0, a.calculated_salary
				from shift_attendance a join pay_policies p on p.company_id = ? where a.id = ?
				""", company.getId(), row.getId());
		jdbc.update("""
				insert into pay_segments (pay_calculation_id, segment_start, segment_end, payable_seconds,
					payable_minutes, payable_minutes_exact, base_hourly_rate, applied_rules_snapshot, stacking_strategy,
					effective_premium_percent, effective_hourly_rate, base_amount, premium_amount, total_amount)
				select c.id, s.actual_start_time, s.actual_end_time, c.total_raw_seconds, c.total_raw_minutes_exact,
					c.total_raw_minutes_exact, 20, ?, 'ADD', 0, 20, c.total_base_amount, 0, c.total_amount
				from pay_calculations c join shift_sessions s on s.id = c.shift_session_id where c.attendance_id = ?
				""", rules, row.getId());
	}

	private ResultActions read(User user) throws Exception {
		return mvc.perform(get(PATH).header(HttpHeaders.AUTHORIZATION, bearer(user))).andExpect(noStore());
	}

	private String bearer(User user) {
		return "Bearer " + jwt.generateAccessToken(user);
	}

	private ResultMatcher noStore() {
		return header().string(HttpHeaders.CACHE_CONTROL, "no-store");
	}

	private void assertSummary(String expected) throws Exception {
		read(worker).andExpect(status().isOk())
				.andExpect(content().json(expected, JsonCompareMode.STRICT));
	}

	private void conflict(ResultActions response, String code) throws Exception {
		response.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(code))
				.andExpect(jsonPath("$.path").value(PATH)).andExpect(jsonPath("$.amounts").doesNotHaveJsonPath());
	}

	private Company company(String name, String code) {
		Company result = new Company();
		result.setName(name);
		result.setJoinCode(code);
		result.setTimeZone(BERLIN.getId());
		result.setCurrencyLabel("EUR");
		return companies.saveAndFlush(result);
	}

	private User user(String name, Role role, Company employer) {
		User result = new User();
		result.setEmail(name + "@example.com");
		result.setFirstName(name);
		result.setLastName("Walker");
		result.setPasswordHash("unused");
		result.setRole(role);
		result.setCompany(employer);
		return users.saveAndFlush(result);
	}

	private ShiftAttendance closed(String end, Integer minutes, String salary, PaymentStatus payment, String label) {
		return record(company, worker, ShiftStatus.CLOSED, AttendanceStatus.APPROVED, end, minutes, salary, payment, label);
	}

	private ShiftAttendance record(Company employer, User attendee, ShiftStatus shiftStatus, AttendanceStatus status,
			String end, Integer minutes, String salary, PaymentStatus payment, String label) {
		ShiftSession shift = new ShiftSession();
		shift.setCompany(employer);
		shift.setCreatedBy(foreman);
		shift.setTitle("Shift " + ++shiftIndex);
		shift.setJoinCode("WEEK" + shiftIndex);
		shift.setStatus(shiftStatus);
		shift.setCurrencyLabel(label);
		shift.setDefaultBreakMinutes(0);
		shift.setDefaultHourlyRate(BigDecimal.TEN);
		shift.setForemanHourlyRate(BigDecimal.TEN);
		if (end != null) {
			shift.setActualEndTime(OffsetDateTime.parse(end));
			shift.setActualStartTime(shift.getActualEndTime().minusHours(3));
		}
		if (shiftStatus == ShiftStatus.DISCARDED) {
			shift.setDiscardedAt(shift.getActualEndTime());
			shift.setDiscardedBy(foreman);
			shift.setDiscardReason("SHORT_SHIFT");
		}
		ShiftAttendance row = new ShiftAttendance();
		row.setShiftSession(shifts.saveAndFlush(shift));
		row.setWorker(attendee);
		row.setJoinedAt(OffsetDateTime.parse("2026-12-01T10:00:00Z"));
		row.setStatus(status);
		row.setHourlyRate(BigDecimal.TEN);
		row.setBreakMinutes(0);
		row.setWorkedMinutes(minutes);
		row.setCalculatedSalary(salary == null ? null : new BigDecimal(salary));
		row.setPaymentStatus(payment);
		return attendance.saveAndFlush(row);
	}
}
