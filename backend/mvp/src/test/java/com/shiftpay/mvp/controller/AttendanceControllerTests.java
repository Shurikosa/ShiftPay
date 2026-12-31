package com.shiftpay.mvp.controller;

import com.shiftpay.mvp.TestDataCleaner;
import com.shiftpay.mvp.entity.AttendanceStatus;
import com.shiftpay.mvp.entity.Company;
import com.shiftpay.mvp.entity.Role;
import com.shiftpay.mvp.entity.ShiftAttendance;
import com.shiftpay.mvp.entity.ShiftSession;
import com.shiftpay.mvp.entity.User;
import com.shiftpay.mvp.repository.CompanyRepository;
import com.shiftpay.mvp.repository.ShiftAttendanceRepository;
import com.shiftpay.mvp.repository.ShiftSessionRepository;
import com.shiftpay.mvp.repository.UserRepository;
import com.shiftpay.mvp.testsupport.SqlStatementCollector;
import org.hibernate.cfg.JdbcSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller integration tests for attendance and personal shift-history endpoints.
 *
 * <p>The class covers worker joins, attendance listing, approval rules, hourly-rate snapshots and overrides,
 * role/ownership authorization, current-user shift history, sorting, salary field visibility, and DTO safety around
 * user entity data.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(AttendanceControllerTests.SqlStatementCaptureConfiguration.class)
class AttendanceControllerTests {

	private static final String REGISTER_URL = "/api/v1/auth/register";
	private static final String LOGIN_URL = "/api/v1/auth/login";
	private static final String CREATE_COMPANY_URL = "/api/v1/companies";
	private static final String JOIN_COMPANY_URL = "/api/v1/companies/join";
	private static final String CREATE_SHIFT_URL = "/api/v1/shifts";
	private static final String JOIN_SHIFT_URL = "/api/v1/shifts/join";
	private static final String MY_SHIFT_HISTORY_URL = "/api/v1/me/shifts";
	private static final Pattern ACCESS_TOKEN_PATTERN = Pattern.compile("\"accessToken\":\"([^\"]+)\"");
	private static final Pattern SHIFT_ID_PATTERN = Pattern.compile("\"id\":(\\d+)");
	private static final Pattern JOIN_CODE_PATTERN = Pattern.compile("\"joinCode\":\"([^\"]+)\"");
	private static final Pattern ATTENDANCE_ID_PATTERN = Pattern.compile("\"attendanceId\":(\\d+)");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private CompanyRepository companyRepository;

	@Autowired
	private ShiftAttendanceRepository shiftAttendanceRepository;

	@Autowired
	private SqlStatementCollector sqlStatementCollector;

	@Autowired
	private ShiftSessionRepository shiftSessionRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	/**
	 * Clears all mutable data before each attendance scenario so join conflicts, ordering, and ownership are isolated.
	 */
	@BeforeEach
	void setUp() {
		TestDataCleaner.clean(jdbcTemplate);
		sqlStatementCollector.clear();
	}

	/**
	 * Confirms that the test-only Hibernate statement inspector is active for repository queries.
	 */
	@Test
	void sqlStatementCollectorCapturesHibernateRepositorySelect() {
		sqlStatementCollector.clear();

		shiftAttendanceRepository.count();

		assertThat(sqlStatementCollector.snapshot())
				.anyMatch(sql -> {
					String normalized = sql.toLowerCase(Locale.ROOT);
					return normalized.contains("select") && normalized.contains("shift_attendance");
				});
	}

	/**
	 * Joins an OPEN shift as WORKER using a lower-case, padded join code and expects the normalized lookup to succeed.
	 */
	@Test
	void workerJoinsOpenShiftWithNormalizedCode() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift", "17.50");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		mockMvc.perform(post(JOIN_SHIFT_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + workerToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content(joinPayload("  " + shift.joinCode().toLowerCase() + "  ")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.attendanceId").isNumber())
				.andExpect(jsonPath("$.shiftId").value(shift.id()))
				.andExpect(jsonPath("$.workerId").isNumber())
				.andExpect(jsonPath("$.status").value("JOINED"))
				.andExpect(jsonPath("$.hourlyRate").value(17.50))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.*", hasSize(6)));
	}

	/**
	 * Read paths return the shift snapshot unchanged and never replace an unknown legacy label with Company settings.
	 */
	@Test
	void attendanceAndPersonalHistoryPreserveLegacyNullCurrencyLabel() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Legacy currency label shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		jdbcTemplate.update("update companies set currency_label = ?", "USD");
		jdbcTemplate.update("update shift_sessions set currency_label = null where id = ?", shift.id());

		mockMvc.perform(get(attendanceUrl(shift.id()))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].attendanceId").value(attendanceId))
				.andExpect(jsonPath("$[0].hourlyRate").value(15.25))
				.andExpect(jsonPath("$[0].currencyLabel").value((Object) null));
		getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].attendanceId").value(attendanceId))
				.andExpect(jsonPath("$[0].hourlyRate").value(15.25))
				.andExpect(jsonPath("$[0].currencyLabel").value((Object) null));
	}

	/**
	 * Has the same worker join the same shift twice and expects the duplicate attendance rule to return 409.
	 */
	@Test
	void duplicateJoinReturnsConflict() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinShift(workerToken, shift.joinCode()).andExpect(status().isOk());

		joinShift(workerToken, shift.joinCode())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Worker has already joined this shift"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Uses a join code that belongs to no shift and expects the join endpoint to return shift not found.
	 */
	@Test
	void unknownJoinCodeReturnsNotFound() throws Exception {
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinShift(workerToken, "UNKNOWN")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Shift not found"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Starts the shift before joining and expects a late worker to join with the existing pending approval status.
	 */
	@Test
	void workerCanJoinActiveShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Active shift");
		startShift(foremanToken, shift.id());
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinShift(workerToken, shift.joinCode())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.attendanceId").isNumber())
				.andExpect(jsonPath("$.shiftId").value(shift.id()))
				.andExpect(jsonPath("$.status").value("JOINED"))
				.andExpect(jsonPath("$.hourlyRate").value(15.25));

		ShiftAttendance attendance = shiftAttendanceRepository.findAll().getFirst();
		assertThat(attendance.getStatus()).isEqualTo(AttendanceStatus.JOINED);
		assertThat(attendance.getApprovedAt()).isNull();
	}

	/**
	 * Has the same worker join an ACTIVE shift twice and expects the duplicate attendance rule to return 409.
	 */
	@Test
	void duplicateLateJoinReturnsConflict() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Active shift");
		startShift(foremanToken, shift.id());
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		joinShift(workerToken, shift.joinCode()).andExpect(status().isOk());

		joinShift(workerToken, shift.joinCode())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Worker has already joined this shift"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Closes the shift before joining and expects workers to be blocked in the terminal CLOSED state.
	 */
	@Test
	void workerCannotJoinClosedShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Closed shift");
		startShift(foremanToken, shift.id());
		closeShift(foremanToken, shift.id());
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinShift(workerToken, shift.joinCode())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Workers can only join shifts with status OPEN or ACTIVE"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Cancels the shift before joining and expects workers to be blocked once the shift is no longer OPEN.
	 */
	@Test
	void workerCannotJoinCancelledShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Cancelled shift");
		cancelShift(foremanToken, shift.id());
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinShift(workerToken, shift.joinCode())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Workers can only join shifts with status OPEN or ACTIVE"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Sends an extra hourlyRate field from the worker and expects the server to ignore it and keep the shift default.
	 */
	@Test
	void workerProvidedHourlyRateCannotOverrideShiftDefault() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift", "18.75");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinShiftWithClientRate(workerToken, shift.joinCode(), "999.99")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.hourlyRate").value(18.75));

		ShiftAttendance attendance = shiftAttendanceRepository.findAll().getFirst();
		assertThat(attendance.getHourlyRate()).isEqualByComparingTo(new BigDecimal("18.75"));
	}

	/**
	 * Attempts to join a company-scoped shift before company onboarding and expects 403.
	 */
	@Test
	void workerCannotJoinShiftBeforeJoiningCompany() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLoginWithoutCompany("worker@example.com", "WORKER");

		joinShift(workerToken, shift.joinCode())
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message")
						.value("Worker must join the company before joining this shift"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Attempts a late ACTIVE join before company onboarding and expects the same company membership rule to return 403.
	 */
	@Test
	void workerWithoutCompanyCannotJoinActiveShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Active shift");
		startShift(foremanToken, shift.id());
		String workerToken = registerAndLoginWithoutCompany("worker@example.com", "WORKER");

		joinShift(workerToken, shift.joinCode())
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message")
						.value("Worker must join the company before joining this shift"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Attempts to join a shift owned by another company and expects company isolation to return 403.
	 */
	@Test
	void workerCannotJoinShiftFromAnotherCompany() throws Exception {
		String firstForemanToken = registerAndLogin("first.foreman@example.com", "FOREMAN");
		CreatedShift firstShift = createShift(firstForemanToken, "First company shift");
		String secondForemanToken = registerAndLoginWithoutCompany("second.foreman@example.com", "FOREMAN");
		String secondCompanyJoinCode = createCompany(secondForemanToken, "Second Company");
		String workerToken = registerAndLoginWithoutCompany("worker@example.com", "WORKER");
		joinCompany(workerToken, secondCompanyJoinCode);

		joinShift(workerToken, firstShift.joinCode())
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message")
						.value("Worker must join the company before joining this shift"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Attempts a cross-company late join on an ACTIVE shift and expects company isolation to return 403.
	 */
	@Test
	void workerCannotJoinActiveShiftFromAnotherCompany() throws Exception {
		String firstForemanToken = registerAndLogin("first.foreman@example.com", "FOREMAN");
		CreatedShift firstShift = createShift(firstForemanToken, "First company shift");
		startShift(firstForemanToken, firstShift.id());
		String secondForemanToken = registerAndLoginWithoutCompany("second.foreman@example.com", "FOREMAN");
		String secondCompanyJoinCode = createCompany(secondForemanToken, "Second Company");
		String workerToken = registerAndLoginWithoutCompany("worker@example.com", "WORKER");
		joinCompany(workerToken, secondCompanyJoinCode);

		joinShift(workerToken, firstShift.joinCode())
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message")
						.value("Worker must join the company before joining this shift"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Joins a shift after worker company onboarding and expects the company rule to allow the join.
	 */
	@Test
	void workerCanJoinShiftFromOwnCompany() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinShift(workerToken, shift.joinCode())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.shiftId").value(shift.id()))
				.andExpect(jsonPath("$.status").value("JOINED"));
	}

	/**
	 * Attempts to join through the worker-only endpoint as FOREMAN and expects role authorization to return 403.
	 */
	@Test
	void foremanCannotJoinShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");

		joinShift(foremanToken, shift.joinCode())
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Attempts to join through the worker-only endpoint as ADMIN and expects role authorization to return 403.
	 */
	@Test
	void adminCannotJoinShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String adminToken = createAdminAndLogin();

		joinShift(adminToken, shift.joinCode())
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Calls join without JWT and expects the security layer to return the standard 401 body.
	 */
	@Test
	void missingTokenCannotJoinShift() throws Exception {
		mockMvc.perform(post(JOIN_SHIFT_URL)
						.contentType(MediaType.APPLICATION_JSON)
						.content(joinPayload("ABCD12")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Calls join with a malformed Bearer token and expects JWT validation to reject the request.
	 */
	@Test
	void invalidTokenCannotJoinShift() throws Exception {
		mockMvc.perform(post(JOIN_SHIFT_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token")
						.contentType(MediaType.APPLICATION_JSON)
						.content(joinPayload("ABCD12")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
	}

	/**
	 * Verifies a successful join persists worker, shift, status, rate snapshot, break minutes, UTC joinedAt, and empty
	 * salary fields.
	 */
	@Test
	void joinPersistsAttendanceData() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift", "16.40");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		User worker = userRepository.findByEmail("worker@example.com").orElseThrow();
		OffsetDateTime beforeJoin = OffsetDateTime.now(ZoneOffset.UTC);

		joinShift(workerToken, shift.joinCode()).andExpect(status().isOk());

		ShiftAttendance attendance = shiftAttendanceRepository.findAll().getFirst();
		assertThat(shiftAttendanceRepository.count()).isEqualTo(1);
		assertThat(attendance.getShiftSession().getId()).isEqualTo(shift.id());
		assertThat(attendance.getWorker().getId()).isEqualTo(worker.getId());
		assertThat(attendance.getStatus()).isEqualTo(AttendanceStatus.JOINED);
		assertThat(attendance.getHourlyRate()).isEqualByComparingTo(new BigDecimal("16.40"));
		assertThat(attendance.getBreakMinutes()).isEqualTo(60);
		assertThat(attendance.getJoinedAt())
				.isAfterOrEqualTo(beforeJoin)
				.isBeforeOrEqualTo(OffsetDateTime.now(ZoneOffset.UTC));
		assertThat(attendance.getJoinedAt().getOffset()).isEqualTo(ZoneOffset.UTC);
		assertThat(attendance.getWorkedMinutes()).isNull();
		assertThat(attendance.getCalculatedSalary()).isNull();
		assertThat(attendance.getApprovedAt()).isNull();
	}

	/**
	 * Lists attendance as the owner FOREMAN and expects joinedAt/id ordering plus worker identity fields without
	 * exposing User entities or password data.
	 */
	@Test
	void ownerForemanGetsSortedAttendanceWithoutUserEntityFields() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift", "15.00");
		String firstWorkerToken = registerAndLogin(
				"first.worker@example.com",
				"WORKER",
				"John",
				"Worker"
		);
		String secondWorkerToken = registerAndLogin(
				"second.worker@example.com",
				"WORKER",
				"Alice",
				"Builder"
		);
		String thirdWorkerToken = registerAndLogin(
				"third.worker@example.com",
				"WORKER",
				"Maria",
				"Stone"
		);
		long firstAttendanceId = joinAndGetAttendanceId(firstWorkerToken, shift.joinCode());
		long secondAttendanceId = joinAndGetAttendanceId(secondWorkerToken, shift.joinCode());
		long thirdAttendanceId = joinAndGetAttendanceId(thirdWorkerToken, shift.joinCode());
		OffsetDateTime sharedJoinedAt = OffsetDateTime.parse("2026-07-06T18:00:00Z");
		setJoinedAt(firstAttendanceId, sharedJoinedAt);
		setJoinedAt(secondAttendanceId, sharedJoinedAt.minusMinutes(1));
		setJoinedAt(thirdAttendanceId, sharedJoinedAt);

		mockMvc.perform(get(attendanceUrl(shift.id()))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(3)))
				.andExpect(jsonPath("$[0].attendanceId").value(secondAttendanceId))
				.andExpect(jsonPath("$[1].attendanceId").value(firstAttendanceId))
				.andExpect(jsonPath("$[2].attendanceId").value(thirdAttendanceId))
				.andExpect(jsonPath("$[1].workerId").isNumber())
				.andExpect(jsonPath("$[1].firstName").value("John"))
				.andExpect(jsonPath("$[1].lastName").value("Worker"))
				.andExpect(jsonPath("$[1].status").value("JOINED"))
				.andExpect(jsonPath("$[1].paymentStatus").value("UNPAID"))
				.andExpect(jsonPath("$[1].hourlyRate").value(15.00))
				.andExpect(jsonPath("$[1].currencyLabel").value("EUR"))
				.andExpect(jsonPath("$[1].breakMinutes").value(60))
				.andExpect(jsonPath("$[1].payableStartTime").value((Object) null))
				.andExpect(jsonPath("$[1].pauseMinutes").value((Object) null))
				.andExpect(jsonPath("$[1].workedMinutes").value((Object) null))
				.andExpect(jsonPath("$[1].calculatedSalary").value((Object) null))
				.andExpect(jsonPath("$[1].payCalculation").doesNotExist())
				.andExpect(jsonPath("$[1].pauseState.allPaused").value(false))
				.andExpect(jsonPath("$[1].pauseState.personallyPaused").value(false))
				.andExpect(jsonPath("$[1].joinedAt").value("2026-07-06T18:00:00Z"))
				.andExpect(jsonPath("$[1].approvedAt").value((Object) null))
				.andExpect(jsonPath("$[1].*", hasSize(16)))
				.andExpect(jsonPath("$[1].passwordHash").doesNotExist())
				.andExpect(jsonPath("$[1].worker").doesNotExist())
				.andExpect(jsonPath("$[1].email").doesNotExist());
	}

	/**
	 * Reads attendance as ADMIN for a foreman-owned shift and expects global management access.
	 */
	@Test
	void adminGetsAttendanceForAnyShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		String adminToken = createAdminAndLogin();

		mockMvc.perform(get(attendanceUrl(shift.id()))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].attendanceId").value(attendanceId));
	}

	@Test
	void attendanceAndPersonalHistoryExposePersistedSnapshotsOnlyToEligibleNonAdminCallers() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Private calculation shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long workerAttendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		approveAttendance(foremanToken, shift.id(), workerAttendanceId, "{}").andExpect(status().isOk());
		User foreman = userRepository.findByEmail("foreman@example.com").orElseThrow();
		long foremanAttendanceId = createAttendanceForUser(shift, foreman, OffsetDateTime.now(ZoneOffset.UTC));
		approveStoredAttendance(foremanAttendanceId);
		String adminToken = createAdminAndLogin();
		User admin = userRepository.findByEmail("admin@example.com").orElseThrow();
		long adminAttendanceId = createAttendanceForUser(shift, admin, OffsetDateTime.now(ZoneOffset.UTC));
		approveStoredAttendance(adminAttendanceId);
		startShift(foremanToken, shift.id());
		closeShift(foremanToken, shift.id());
		int persistedSnapshots = jdbcTemplate.queryForObject("select count(*) from pay_calculations", Integer.class);

		mockMvc.perform(get(attendanceUrl(shift.id())).header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation.snapshotStatus"
						.formatted(workerAttendanceId)).value("COMPLETE"));
		mockMvc.perform(get(attendanceUrl(shift.id())).header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation"
						.formatted(workerAttendanceId)).doesNotExist());

		getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].attendanceId").value(workerAttendanceId))
				.andExpect(jsonPath("$[0].payCalculation.snapshotStatus").value("COMPLETE"));
		getMyShiftHistory(foremanToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].attendanceId").value(foremanAttendanceId))
				.andExpect(jsonPath("$[0].payCalculation.snapshotStatus").value("COMPLETE"))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(workerAttendanceId)).isEmpty());
		getMyShiftHistory(adminToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].attendanceId").value(adminAttendanceId))
				.andExpect(jsonPath("$[0].payCalculation").doesNotExist());
		assertThat(jdbcTemplate.queryForObject("select count(*) from pay_calculations", Integer.class))
				.isEqualTo(persistedSnapshots);
	}

	@Test
	void attendanceAndHistoryOmitLegacySnapshotsButKeepPersistedDegradedSnapshotsForPermittedReaders() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Legacy and degraded calculation shift");
		String legacyWorkerToken = registerAndLogin("legacy.worker@example.com", "WORKER");
		String degradedWorkerToken = registerAndLogin("degraded.worker@example.com", "WORKER");
		long legacyAttendanceId = joinAndGetAttendanceId(legacyWorkerToken, shift.joinCode());
		long degradedAttendanceId = joinAndGetAttendanceId(degradedWorkerToken, shift.joinCode());
		approveAttendance(foremanToken, shift.id(), legacyAttendanceId, "{}").andExpect(status().isOk());
		approveAttendance(foremanToken, shift.id(), degradedAttendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shift.id());
		closeShift(foremanToken, shift.id());
		jdbcTemplate.update("delete from pay_segments where pay_calculation_id in (select id from pay_calculations where attendance_id = ?)",
				legacyAttendanceId);
		jdbcTemplate.update("delete from pay_calculations where attendance_id = ?", legacyAttendanceId);
		Long degradedSegmentId = jdbcTemplate.queryForObject(
				"""
				select id from pay_segments
				where pay_calculation_id in (select id from pay_calculations where attendance_id = ?)
				order by segment_start, id fetch first 1 row only
				""",
				Long.class,
				degradedAttendanceId
		);
		jdbcTemplate.update("update pay_segments set applied_rules_snapshot = ? where id = ?", "{bad-json", degradedSegmentId);

		mockMvc.perform(get(attendanceUrl(shift.id())).header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(2)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(legacyAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(legacyAttendanceId),
						hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation".formatted(legacyAttendanceId)).doesNotExist())
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation.snapshotStatus"
						.formatted(degradedAttendanceId)).value("UNAVAILABLE"))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation.segments[0].appliedRules"
						.formatted(degradedAttendanceId)).value((Object) null));
		getMyShiftHistory(legacyWorkerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].attendanceId").value(legacyAttendanceId))
				.andExpect(jsonPath("$[0].calculatedSalary").isNumber())
				.andExpect(jsonPath("$[0].payCalculation").doesNotExist());
		getMyShiftHistory(degradedWorkerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].payCalculation.snapshotStatus").value("UNAVAILABLE"))
				.andExpect(jsonPath("$[0].payCalculation.segments[0].appliedRules").value((Object) null));
		assertThat(jdbcTemplate.queryForObject(
				"select count(*) from pay_calculations where attendance_id = ?", Integer.class, legacyAttendanceId
		)).isZero();
	}

	@Test
	void adminManagedAttendanceOmitsPayCalculationWithoutSnapshotSql() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Admin managed attendance SQL privacy shift");
		String firstWorkerToken = registerAndLogin("first.worker@example.com", "WORKER");
		String secondWorkerToken = registerAndLogin("second.worker@example.com", "WORKER");
		String thirdWorkerToken = registerAndLogin("third.worker@example.com", "WORKER");
		long firstAttendanceId = joinAndGetAttendanceId(firstWorkerToken, shift.joinCode());
		long secondAttendanceId = joinAndGetAttendanceId(secondWorkerToken, shift.joinCode());
		long thirdAttendanceId = joinAndGetAttendanceId(thirdWorkerToken, shift.joinCode());
		approveAttendance(foremanToken, shift.id(), firstAttendanceId, "{}").andExpect(status().isOk());
		approveAttendance(foremanToken, shift.id(), secondAttendanceId, "{}").andExpect(status().isOk());
		approveAttendance(foremanToken, shift.id(), thirdAttendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shift.id());
		closeShift(foremanToken, shift.id());
		assertPersistedSnapshotsWithSegments(firstAttendanceId, secondAttendanceId, thirdAttendanceId);
		String adminToken = createAdminAndLogin();

		sqlStatementCollector.clear();

		mockMvc.perform(get(attendanceUrl(shift.id())).header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(3)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation".formatted(firstAttendanceId))
						.doesNotExist())
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation".formatted(secondAttendanceId))
						.doesNotExist())
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(thirdAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(thirdAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation".formatted(thirdAttendanceId))
						.doesNotExist());

		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_calculations")).isZero();
		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_segments")).isZero();
	}

	@Test
	void adminPersonalHistoryOmitsPayCalculationWithoutSnapshotSql() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift firstShift = createShift(foremanToken, "First admin history SQL privacy shift");
		CreatedShift secondShift = createShift(foremanToken, "Second admin history SQL privacy shift");
		String adminToken = createAdminAndLogin();
		User admin = userRepository.findByEmail("admin@example.com").orElseThrow();
		long firstAttendanceId = createAttendanceForUser(firstShift, admin, OffsetDateTime.now(ZoneOffset.UTC));
		long secondAttendanceId = createAttendanceForUser(secondShift, admin, OffsetDateTime.now(ZoneOffset.UTC));
		approveStoredAttendance(firstAttendanceId);
		approveStoredAttendance(secondAttendanceId);
		startShift(foremanToken, firstShift.id());
		startShift(foremanToken, secondShift.id());
		closeShift(foremanToken, firstShift.id());
		closeShift(foremanToken, secondShift.id());
		assertPersistedSnapshotsWithSegments(firstAttendanceId, secondAttendanceId);

		sqlStatementCollector.clear();

		getMyShiftHistory(adminToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(2)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].status".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation".formatted(firstAttendanceId))
						.doesNotExist())
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].status".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation".formatted(secondAttendanceId))
						.doesNotExist());

		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_calculations")).isZero();
		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_segments")).isZero();
	}

	@Test
	void ownerForemanManagedAttendanceLoadsFinalizedSnapshotsInBoundedBatches() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Owner managed attendance bounded SQL shift");
		String firstWorkerToken = registerAndLogin("first.worker@example.com", "WORKER");
		String secondWorkerToken = registerAndLogin("second.worker@example.com", "WORKER");
		String thirdWorkerToken = registerAndLogin("third.worker@example.com", "WORKER");
		long firstAttendanceId = joinAndGetAttendanceId(firstWorkerToken, shift.joinCode());
		long secondAttendanceId = joinAndGetAttendanceId(secondWorkerToken, shift.joinCode());
		long thirdAttendanceId = joinAndGetAttendanceId(thirdWorkerToken, shift.joinCode());
		approveAttendance(foremanToken, shift.id(), firstAttendanceId, "{}").andExpect(status().isOk());
		approveAttendance(foremanToken, shift.id(), secondAttendanceId, "{}").andExpect(status().isOk());
		approveAttendance(foremanToken, shift.id(), thirdAttendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shift.id());
		closeShift(foremanToken, shift.id());
		assertPersistedSnapshotsWithSegments(firstAttendanceId, secondAttendanceId, thirdAttendanceId);

		sqlStatementCollector.clear();

		mockMvc.perform(get(attendanceUrl(shift.id())).header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(3)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation.snapshotStatus"
						.formatted(firstAttendanceId)).value("COMPLETE"))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation.snapshotStatus"
						.formatted(secondAttendanceId)).value("COMPLETE"))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(thirdAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(thirdAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation.snapshotStatus"
						.formatted(thirdAttendanceId)).value("COMPLETE"));

		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_calculations")).isEqualTo(1);
		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_segments")).isEqualTo(1);
		assertThat(sqlStatementCollector.countContainingIgnoreCase("shift_attendance")).isEqualTo(1);
	}

	@Test
	void workerPersonalHistoryLoadsFinalizedSnapshotsInBoundedBatches() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift firstShift = createShift(foremanToken, "First worker history bounded SQL shift");
		CreatedShift secondShift = createShift(foremanToken, "Second worker history bounded SQL shift");
		CreatedShift thirdShift = createShift(foremanToken, "Third worker history bounded SQL shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long firstAttendanceId = joinAndGetAttendanceId(workerToken, firstShift.joinCode());
		long secondAttendanceId = joinAndGetAttendanceId(workerToken, secondShift.joinCode());
		long thirdAttendanceId = joinAndGetAttendanceId(workerToken, thirdShift.joinCode());
		approveAttendance(foremanToken, firstShift.id(), firstAttendanceId, "{}").andExpect(status().isOk());
		approveAttendance(foremanToken, secondShift.id(), secondAttendanceId, "{}").andExpect(status().isOk());
		approveAttendance(foremanToken, thirdShift.id(), thirdAttendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, firstShift.id());
		startShift(foremanToken, secondShift.id());
		startShift(foremanToken, thirdShift.id());
		closeShift(foremanToken, firstShift.id());
		closeShift(foremanToken, secondShift.id());
		closeShift(foremanToken, thirdShift.id());
		assertPersistedSnapshotsWithSegments(firstAttendanceId, secondAttendanceId, thirdAttendanceId);

		sqlStatementCollector.clear();

		getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(3)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation.snapshotStatus"
						.formatted(firstAttendanceId)).value("COMPLETE"))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation.snapshotStatus"
						.formatted(secondAttendanceId)).value("COMPLETE"))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(thirdAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].calculatedSalary".formatted(thirdAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation.snapshotStatus"
						.formatted(thirdAttendanceId)).value("COMPLETE"));

		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_calculations")).isEqualTo(1);
		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_segments")).isEqualTo(1);
		assertThat(sqlStatementCollector.countContainingIgnoreCase("shift_attendance")).isEqualTo(1);
	}

	@Test
	void ownerForemanManagedAttendanceWithNonFinalRowsSkipsSnapshotSql() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Owner non-final attendance SQL shift");
		String firstWorkerToken = registerAndLogin("first.worker@example.com", "WORKER");
		String secondWorkerToken = registerAndLogin("second.worker@example.com", "WORKER");
		String thirdWorkerToken = registerAndLogin("third.worker@example.com", "WORKER");
		long firstAttendanceId = joinAndGetAttendanceId(firstWorkerToken, shift.joinCode());
		long secondAttendanceId = joinAndGetAttendanceId(secondWorkerToken, shift.joinCode());
		long thirdAttendanceId = joinAndGetAttendanceId(thirdWorkerToken, shift.joinCode());

		sqlStatementCollector.clear();

		mockMvc.perform(get(attendanceUrl(shift.id())).header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(3)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(firstAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation".formatted(firstAttendanceId))
						.doesNotExist())
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(secondAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation".formatted(secondAttendanceId))
						.doesNotExist())
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(thirdAttendanceId), hasSize(1)))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)].payCalculation".formatted(thirdAttendanceId))
						.doesNotExist());

		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_calculations")).isZero();
		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_segments")).isZero();
		assertThat(sqlStatementCollector.countContainingIgnoreCase("shift_attendance")).isEqualTo(1);
	}

	@Test
	void ownerForemanManagedAttendanceOmitsStaleSnapshotForOpenShift() throws Exception {
		assertOwnerForemanManagedStaleSnapshotIsOmitted(StaleSnapshotState.OPEN_SHIFT);
	}

	@Test
	void ownerForemanManagedAttendanceOmitsStaleSnapshotForActiveShift() throws Exception {
		assertOwnerForemanManagedStaleSnapshotIsOmitted(StaleSnapshotState.ACTIVE_SHIFT);
	}

	@Test
	void ownerForemanManagedAttendanceOmitsStaleSnapshotForCancelledShift() throws Exception {
		assertOwnerForemanManagedStaleSnapshotIsOmitted(StaleSnapshotState.CANCELLED_SHIFT);
	}

	@Test
	void ownerForemanManagedAttendanceOmitsStaleSnapshotForDiscardedShift() throws Exception {
		assertOwnerForemanManagedStaleSnapshotIsOmitted(StaleSnapshotState.DISCARDED_SHIFT);
	}

	@Test
	void ownerForemanManagedAttendanceOmitsStaleSnapshotForClosedNonApprovedAttendance() throws Exception {
		assertOwnerForemanManagedStaleSnapshotIsOmitted(StaleSnapshotState.CLOSED_NON_APPROVED_ATTENDANCE);
	}

	@Test
	void ownerForemanManagedAttendanceOmitsStaleSnapshotForClosedNullCalculatedSalary() throws Exception {
		assertOwnerForemanManagedStaleSnapshotIsOmitted(StaleSnapshotState.CLOSED_NULL_CALCULATED_SALARY);
	}

	@Test
	void workerPersonalHistoryOmitsStaleSnapshotForOpenShift() throws Exception {
		assertWorkerHistoryStaleSnapshotIsOmitted(StaleSnapshotState.OPEN_SHIFT);
	}

	@Test
	void workerPersonalHistoryOmitsStaleSnapshotForActiveShift() throws Exception {
		assertWorkerHistoryStaleSnapshotIsOmitted(StaleSnapshotState.ACTIVE_SHIFT);
	}

	@Test
	void workerPersonalHistoryOmitsStaleSnapshotForCancelledShift() throws Exception {
		assertWorkerHistoryStaleSnapshotIsOmitted(StaleSnapshotState.CANCELLED_SHIFT);
	}

	@Test
	void workerPersonalHistoryOmitsStaleSnapshotForDiscardedShift() throws Exception {
		assertWorkerHistoryStaleSnapshotIsOmitted(StaleSnapshotState.DISCARDED_SHIFT);
	}

	@Test
	void workerPersonalHistoryOmitsStaleSnapshotForClosedNonApprovedAttendance() throws Exception {
		assertWorkerHistoryStaleSnapshotIsOmitted(StaleSnapshotState.CLOSED_NON_APPROVED_ATTENDANCE);
	}

	@Test
	void workerPersonalHistoryOmitsStaleSnapshotForClosedNullCalculatedSalary() throws Exception {
		assertWorkerHistoryStaleSnapshotIsOmitted(StaleSnapshotState.CLOSED_NULL_CALCULATED_SALARY);
	}

	/**
	 * Confirms attendance listing works across OPEN, ACTIVE, CLOSED, and CANCELLED shift states.
	 */
	@Test
	void attendanceListWorksForOpenActiveClosedAndCancelledShifts() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift openShift = createShift(foremanToken, "Open shift");
		CreatedShift activeShift = createShift(foremanToken, "Active shift");
		CreatedShift closedShift = createShift(foremanToken, "Closed shift");
		CreatedShift cancelledShift = createShift(foremanToken, "Cancelled shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		joinAndGetAttendanceId(workerToken, openShift.joinCode());
		joinAndGetAttendanceId(workerToken, activeShift.joinCode());
		joinAndGetAttendanceId(workerToken, closedShift.joinCode());
		joinAndGetAttendanceId(workerToken, cancelledShift.joinCode());
		startShift(foremanToken, activeShift.id());
		startShift(foremanToken, closedShift.id());
		closeShift(foremanToken, closedShift.id());
		cancelShift(foremanToken, cancelledShift.id());

		for (CreatedShift shift : new CreatedShift[] {openShift, activeShift, closedShift, cancelledShift}) {
			mockMvc.perform(get(attendanceUrl(shift.id()))
							.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$", hasSize(1)));
		}
	}

	/**
	 * Attempts attendance listing as a non-owner FOREMAN and expects ownership checks to return 403.
	 */
	@Test
	void anotherForemanCannotGetAttendance() throws Exception {
		String ownerToken = registerAndLogin("owner@example.com", "FOREMAN");
		CreatedShift shift = createShift(ownerToken, "Open shift");
		String anotherForemanToken = registerAndLogin("another@example.com", "FOREMAN");

		mockMvc.perform(get(attendanceUrl(shift.id()))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + anotherForemanToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(attendanceUrl(shift.id())));
	}

	/**
	 * Attempts attendance listing as WORKER and expects role-based authorization to reject the request.
	 */
	@Test
	void workerCannotGetAttendance() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		mockMvc.perform(get(attendanceUrl(shift.id()))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + workerToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(attendanceUrl(shift.id())));
	}

	/**
	 * Calls attendance listing without JWT and expects a 401 response.
	 */
	@Test
	void missingTokenCannotGetAttendance() throws Exception {
		mockMvc.perform(get(attendanceUrl(1)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(attendanceUrl(1)));
	}

	/**
	 * Calls attendance listing with an invalid JWT and expects token validation to return 401.
	 */
	@Test
	void invalidTokenCannotGetAttendance() throws Exception {
		mockMvc.perform(get(attendanceUrl(1))
						.header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(attendanceUrl(1)));
	}

	/**
	 * Requests attendance for a missing shift as an allowed role and expects a 404 shift-not-found response.
	 */
	@Test
	void unknownShiftAttendanceReturnsNotFound() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");

		mockMvc.perform(get(attendanceUrl(999999))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Shift not found"))
				.andExpect(jsonPath("$.path").value(attendanceUrl(999999)));
	}

	/**
	 * Approves JOINED attendance as owner FOREMAN without a rate override and expects the join-time rate snapshot to
	 * remain unchanged.
	 */
	@Test
	void ownerForemanApprovesAttendanceWithoutOverrideAndKeepsSnapshotRate() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift", "16.75");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		OffsetDateTime beforeApproval = OffsetDateTime.now(ZoneOffset.UTC);

		approveAttendance(foremanToken, shift.id(), attendanceId, null)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.attendanceId").value(attendanceId))
				.andExpect(jsonPath("$.status").value("APPROVED"))
				.andExpect(jsonPath("$.hourlyRate").value(16.75))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.approvedAt").isString())
				.andExpect(jsonPath("$.*", hasSize(5)));

		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		assertThat(attendance.getStatus()).isEqualTo(AttendanceStatus.APPROVED);
		assertThat(attendance.getHourlyRate()).isEqualByComparingTo("16.75");
		assertThat(attendance.getApprovedAt())
				.isAfterOrEqualTo(beforeApproval)
				.isBeforeOrEqualTo(OffsetDateTime.now(ZoneOffset.UTC));
		assertThat(attendance.getApprovedAt().getOffset()).isEqualTo(ZoneOffset.UTC);
	}

	/**
	 * Sends an empty approval JSON body and expects approval to keep the attendance hourly-rate snapshot.
	 */
	@Test
	void emptyApprovalRequestKeepsSnapshotRate() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift", "19.25");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());

		approveAttendance(foremanToken, shift.id(), attendanceId, "{}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.hourlyRate").value(19.25));

		assertThat(shiftAttendanceRepository.findById(attendanceId).orElseThrow().getHourlyRate())
				.isEqualByComparingTo("19.25");
	}

	/**
	 * Approves one worker with an attendance-specific rate override and verifies other attendance plus shift default
	 * are not changed.
	 */
	@Test
	void foremanCanOverrideOnlyApprovedAttendanceRate() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift", "15.00");
		String firstWorkerToken = registerAndLogin("first.worker@example.com", "WORKER");
		String secondWorkerToken = registerAndLogin("second.worker@example.com", "WORKER");
		long approvedAttendanceId = joinAndGetAttendanceId(firstWorkerToken, shift.joinCode());
		long untouchedAttendanceId = joinAndGetAttendanceId(secondWorkerToken, shift.joinCode());

		approveAttendance(foremanToken, shift.id(), approvedAttendanceId, """
				{
				  "hourlyRate": 18.50
				}
				""")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.attendanceId").value(approvedAttendanceId))
				.andExpect(jsonPath("$.status").value("APPROVED"))
				.andExpect(jsonPath("$.hourlyRate").value(18.50));

		assertThat(shiftAttendanceRepository.findById(approvedAttendanceId).orElseThrow().getHourlyRate())
				.isEqualByComparingTo("18.50");
		assertThat(shiftAttendanceRepository.findById(untouchedAttendanceId).orElseThrow().getHourlyRate())
				.isEqualByComparingTo("15.00");
		assertThat(shiftSessionRepository.findById(shift.id()).orElseThrow().getDefaultHourlyRate())
				.isEqualByComparingTo("15.00");
	}

	/**
	 * Approves attendance as ADMIN for a shift created by a foreman and expects the override to be accepted.
	 */
	@Test
	void adminApprovesAttendanceForAnyShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		String adminToken = createAdminAndLogin();

		approveAttendance(adminToken, shift.id(), attendanceId, "{\"hourlyRate\": 20.00}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.attendanceId").value(attendanceId))
				.andExpect(jsonPath("$.status").value("APPROVED"))
				.andExpect(jsonPath("$.hourlyRate").value(20.00));
	}

	/**
	 * Attempts approval as WORKER and expects role-based authorization to return 403.
	 */
	@Test
	void workerCannotApproveAttendance() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		String approvalUrl = approvalUrl(shift.id(), attendanceId);

		approveAttendance(workerToken, shift.id(), attendanceId, "{}")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(approvalUrl));
	}

	/**
	 * Attempts approval as a different FOREMAN and expects shift ownership checks to return 403.
	 */
	@Test
	void nonOwnerForemanCannotApproveAttendance() throws Exception {
		String ownerToken = registerAndLogin("owner@example.com", "FOREMAN");
		CreatedShift shift = createShift(ownerToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		String anotherForemanToken = registerAndLogin("another@example.com", "FOREMAN");
		String approvalUrl = approvalUrl(shift.id(), attendanceId);

		approveAttendance(anotherForemanToken, shift.id(), attendanceId, "{}")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(approvalUrl));
	}

	/**
	 * Calls approval without JWT and expects Unauthorized before attendance lookup.
	 */
	@Test
	void missingTokenCannotApproveAttendance() throws Exception {
		String approvalUrl = approvalUrl(1, 1);

		mockMvc.perform(post(approvalUrl)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(approvalUrl));
	}

	/**
	 * Calls approval with an invalid JWT and expects the security filter to return 401.
	 */
	@Test
	void invalidTokenCannotApproveAttendance() throws Exception {
		String approvalUrl = approvalUrl(1, 1);

		mockMvc.perform(post(approvalUrl)
						.header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(approvalUrl));
	}

	/**
	 * Attempts approval for a missing shift and expects a 404 shift-not-found response.
	 */
	@Test
	void unknownShiftCannotHaveAttendanceApproved() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		String approvalUrl = approvalUrl(999999, 1);

		approveAttendance(foremanToken, 999999, 1, "{}")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Shift not found"))
				.andExpect(jsonPath("$.path").value(approvalUrl));
	}

	/**
	 * Attempts approval with an unknown attendance id on an existing shift and expects 404.
	 */
	@Test
	void unknownAttendanceReturnsNotFound() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String approvalUrl = approvalUrl(shift.id(), 999999);

		approveAttendance(foremanToken, shift.id(), 999999, "{}")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Attendance not found"))
				.andExpect(jsonPath("$.path").value(approvalUrl));
	}

	/**
	 * Uses an attendance id from another shift and expects the shift/id pair lookup to hide the row as not found.
	 */
	@Test
	void attendanceFromAnotherShiftReturnsNotFound() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift firstShift = createShift(foremanToken, "First shift");
		CreatedShift secondShift = createShift(foremanToken, "Second shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, firstShift.joinCode());
		String approvalUrl = approvalUrl(secondShift.id(), attendanceId);

		approveAttendance(foremanToken, secondShift.id(), attendanceId, "{}")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Attendance not found"))
				.andExpect(jsonPath("$.path").value(approvalUrl));
	}

	/**
	 * Starts a shift before approval and expects the foreman to approve the late ACTIVE attendance.
	 */
	@Test
	void foremanCanApproveLateActiveJoin() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		startShift(foremanToken, shift.id());
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		OffsetDateTime beforeApproval = OffsetDateTime.now(ZoneOffset.UTC);

		approveAttendance(foremanToken, shift.id(), attendanceId, "{}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.attendanceId").value(attendanceId))
				.andExpect(jsonPath("$.status").value("APPROVED"))
				.andExpect(jsonPath("$.approvedAt").isString());

		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		assertThat(attendance.getStatus()).isEqualTo(AttendanceStatus.APPROVED);
		assertThat(attendance.getApprovedAt())
				.isAfterOrEqualTo(beforeApproval)
				.isBeforeOrEqualTo(OffsetDateTime.now(ZoneOffset.UTC));
		assertThat(attendance.getPayableStartTime()).isEqualTo(attendance.getApprovedAt());

		mockMvc.perform(get(attendanceUrl(shift.id()))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].attendanceId").value(attendanceId))
				.andExpect(jsonPath("$[0].payableStartTime").isString());
		getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].attendanceId").value(attendanceId))
				.andExpect(jsonPath("$[0].payableStartTime").isString());
	}

	/**
	 * Keeps legacy CLOSED approved attendance renderable by falling back to shift actualStartTime when payableStartTime
	 * was never stored.
	 */
	@Test
	void closedApprovedHistoryAndAttendanceFallbackToActualStartWhenPayableStartIsNull() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Closed legacy payable start shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		approveAttendance(foremanToken, shift.id(), attendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shift.id());
		OffsetDateTime actualStartTime = OffsetDateTime.parse("2026-07-06T08:00:00Z");
		setActualStartTime(shift.id(), actualStartTime);
		mockMvc.perform(post(CREATE_SHIFT_URL + "/" + shift.id() + "/close")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk());
		setPayableStartTime(attendanceId, null);

		getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].shiftId").value(shift.id()))
				.andExpect(jsonPath("$[0].status").value("CLOSED"))
				.andExpect(jsonPath("$[0].attendanceStatus").value("APPROVED"))
				.andExpect(jsonPath("$[0].payableStartTime").value("2026-07-06T08:00:00Z"));
		mockMvc.perform(get(attendanceUrl(shift.id()))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].attendanceId").value(attendanceId))
				.andExpect(jsonPath("$[0].payableStartTime").value("2026-07-06T08:00:00Z"));
	}

	/**
	 * Keeps discarded approved attendance from exposing a derived payable start in worker history or foreman
	 * attendance responses after discard cleared payroll fields.
	 */
	@Test
	void discardedApprovedHistoryAndAttendanceKeepPayableStartNull() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Discarded payable start shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		approveAttendance(foremanToken, shift.id(), attendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shift.id());
		OffsetDateTime actualStartTime = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(10);
		setActualStartTime(shift.id(), actualStartTime);
		discardShift(foremanToken, shift.id());

		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		assertThat(attendance.getStatus()).isEqualTo(AttendanceStatus.APPROVED);
		assertThat(attendance.getPayableStartTime()).isNull();

		getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].shiftId").value(shift.id()))
				.andExpect(jsonPath("$[0].status").value("DISCARDED"))
				.andExpect(jsonPath("$[0].attendanceStatus").value("APPROVED"))
				.andExpect(jsonPath("$[0].actualStartTime").isString())
				.andExpect(jsonPath("$[0].payableStartTime").value((Object) null))
				.andExpect(jsonPath("$[0].payCalculation").doesNotExist());
		mockMvc.perform(get(attendanceUrl(shift.id()))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].attendanceId").value(attendanceId))
				.andExpect(jsonPath("$[0].status").value("APPROVED"))
				.andExpect(jsonPath("$[0].payableStartTime").value((Object) null))
				.andExpect(jsonPath("$[0].payCalculation").doesNotExist());
	}

	/**
	 * Closes a shift before approval and expects the OPEN/ACTIVE approval rule to reject the request.
	 */
	@Test
	void attendanceCannotBeApprovedForClosedShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		startShift(foremanToken, shift.id());
		closeShift(foremanToken, shift.id());

		approveAttendance(foremanToken, shift.id(), attendanceId, "{}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.message")
						.value("Attendance can only be approved while shift status is OPEN or ACTIVE"));
	}

	/**
	 * Approves attendance once, then expects a second approval to fail because only JOINED rows can transition.
	 */
	@Test
	void repeatedApprovalReturnsConflict() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());

		approveAttendance(foremanToken, shift.id(), attendanceId, "{}")
				.andExpect(status().isOk());

		approveAttendance(foremanToken, shift.id(), attendanceId, "{}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message")
						.value("Attendance can only be approved when status is JOINED"));
	}

	/**
	 * Mutates attendance to REJECTED and expects approval to reject non-JOINED statuses.
	 */
	@Test
	void nonJoinedAttendanceCannotBeApproved() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		attendance.setStatus(AttendanceStatus.REJECTED);
		shiftAttendanceRepository.saveAndFlush(attendance);

		approveAttendance(foremanToken, shift.id(), attendanceId, "{}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.message")
						.value("Attendance can only be approved when status is JOINED"));
	}

	/**
	 * Sends a negative attendance-specific hourly rate and expects request validation to return 400.
	 */
	@Test
	void negativeApprovalRateReturnsBadRequest() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		String approvalUrl = approvalUrl(shift.id(), attendanceId);

		approveAttendance(foremanToken, shift.id(), attendanceId, "{\"hourlyRate\": -0.01}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.error").value("Bad Request"))
				.andExpect(jsonPath("$.path").value(approvalUrl));
	}

	/**
	 * Sends an approval hourly rate with too many decimal places and expects validation to return 400.
	 */
	@Test
	void approvalRateWithTooManyDecimalPlacesReturnsBadRequest() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		String approvalUrl = approvalUrl(shift.id(), attendanceId);

		approveAttendance(foremanToken, shift.id(), attendanceId, "{\"hourlyRate\": 18.501}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.error").value("Bad Request"))
				.andExpect(jsonPath("$.path").value(approvalUrl));
	}

	/**
	 * Reads worker history and expects only the current worker's attendance, not another worker's row on the same
	 * shift, and no user/entity fields.
	 */
	@Test
	void workerGetsOnlyOwnShiftHistoryWithoutUserEntityFields() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Open history shift", "17.50");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		String secondWorkerToken = registerAndLogin("second.worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		long secondAttendanceId = joinAndGetAttendanceId(secondWorkerToken, shift.joinCode());

		getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].shiftId").value(shift.id()))
				.andExpect(jsonPath("$[0].attendanceId").value(attendanceId))
				.andExpect(jsonPath("$[0].companyId").isNumber())
				.andExpect(jsonPath("$[0].companyName").value("Acme Construction"))
				.andExpect(jsonPath("$[0].currencyLabel").value("EUR"))
				.andExpect(jsonPath("$[0].title").value(containsString("Acme Construction")))
				.andExpect(jsonPath("$[0].location").value("Cologne"))
				.andExpect(jsonPath("$[0].status").value("OPEN"))
				.andExpect(jsonPath("$[0].actualStartTime").value((Object) null))
				.andExpect(jsonPath("$[0].actualEndTime").value((Object) null))
				.andExpect(jsonPath("$[0].attendanceStatus").value("JOINED"))
				.andExpect(jsonPath("$[0].paymentStatus").value("UNPAID"))
				.andExpect(jsonPath("$[0].hourlyRate").value(17.50))
				.andExpect(jsonPath("$[0].breakMinutes").value(60))
				.andExpect(jsonPath("$[0].payableStartTime").value((Object) null))
				.andExpect(jsonPath("$[0].pauseMinutes").value((Object) null))
				.andExpect(jsonPath("$[0].workedMinutes").value((Object) null))
				.andExpect(jsonPath("$[0].calculatedSalary").value((Object) null))
				.andExpect(jsonPath("$[0].payCalculation").doesNotExist())
				.andExpect(jsonPath("$[0].pauseState.allPaused").value(false))
				.andExpect(jsonPath("$[0].pauseState.personallyPaused").value(false))
				.andExpect(jsonPath("$[0].plannedStartTime").doesNotExist())
				.andExpect(jsonPath("$[0].plannedEndTime").doesNotExist())
				.andExpect(jsonPath("$[0].foremanHourlyRate").doesNotExist())
				.andExpect(jsonPath("$[0].foremanWorkedMinutes").doesNotExist())
				.andExpect(jsonPath("$[0].foremanPauseMinutes").doesNotExist())
				.andExpect(jsonPath("$[0].foremanSalary").doesNotExist())
				.andExpect(jsonPath("$[0].*", hasSize(19)))
				.andExpect(jsonPath("$[0].passwordHash").doesNotExist())
				.andExpect(jsonPath("$[0].user").doesNotExist())
				.andExpect(jsonPath("$[0].worker").doesNotExist())
				.andExpect(jsonPath("$[0].workerId").doesNotExist())
				.andExpect(jsonPath("$[0].email").doesNotExist())
				.andExpect(jsonPath("$[0].firstName").doesNotExist())
				.andExpect(jsonPath("$[0].lastName").doesNotExist())
				.andExpect(jsonPath("$[0].joinCode").doesNotExist())
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(secondAttendanceId)).isEmpty());
	}

	/**
	 * Builds OPEN, ACTIVE, CANCELLED, CLOSED-approved, and CLOSED-unapproved history rows and expects persisted salary
	 * fields only for the approved closed attendance.
	 */
	@Test
	void myShiftHistoryIncludesOpenActiveCancelledAndClosedShiftsWithPersistedSalaryFields() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift openShift = createShift(foremanToken, "Open history shift");
		CreatedShift activeShift = createShift(foremanToken, "Active history shift");
		CreatedShift cancelledShift = createShift(foremanToken, "Cancelled history shift");
		CreatedShift closedApprovedShift = createShift(foremanToken, "Closed approved history shift");
		CreatedShift closedJoinedShift = createShift(foremanToken, "Closed joined history shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long openAttendanceId = joinAndGetAttendanceId(workerToken, openShift.joinCode());
		long activeAttendanceId = joinAndGetAttendanceId(workerToken, activeShift.joinCode());
		long cancelledAttendanceId = joinAndGetAttendanceId(workerToken, cancelledShift.joinCode());
		long closedApprovedAttendanceId = joinAndGetAttendanceId(workerToken, closedApprovedShift.joinCode());
		long closedJoinedAttendanceId = joinAndGetAttendanceId(workerToken, closedJoinedShift.joinCode());
		setJoinedAt(cancelledAttendanceId, OffsetDateTime.parse("2026-07-06T14:00:00Z"));
		setJoinedAt(closedApprovedAttendanceId, OffsetDateTime.parse("2026-07-06T13:00:00Z"));
		setJoinedAt(activeAttendanceId, OffsetDateTime.parse("2026-07-06T12:00:00Z"));
		setJoinedAt(openAttendanceId, OffsetDateTime.parse("2026-07-06T11:00:00Z"));
		setJoinedAt(closedJoinedAttendanceId, OffsetDateTime.parse("2026-07-06T10:00:00Z"));
		approveAttendance(foremanToken, closedApprovedShift.id(), closedApprovedAttendanceId, "{}")
				.andExpect(status().isOk());
		startShift(foremanToken, activeShift.id());
		startShift(foremanToken, closedApprovedShift.id());
		setActualStartTime(closedApprovedShift.id(), OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(180));
		closeShift(foremanToken, closedApprovedShift.id());
		startShift(foremanToken, closedJoinedShift.id());
		setActualStartTime(closedJoinedShift.id(), OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(180));
		closeShift(foremanToken, closedJoinedShift.id());
		cancelShift(foremanToken, cancelledShift.id());
		ShiftAttendance closedApprovedAttendance = shiftAttendanceRepository
				.findById(closedApprovedAttendanceId)
				.orElseThrow();

		getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(5)))
				.andExpect(jsonPath("$[0].shiftId").value(cancelledShift.id()))
				.andExpect(jsonPath("$[0].attendanceId").value(cancelledAttendanceId))
				.andExpect(jsonPath("$[0].status").value("CANCELLED"))
				.andExpect(jsonPath("$[0].actualStartTime").value((Object) null))
				.andExpect(jsonPath("$[0].actualEndTime").value((Object) null))
				.andExpect(jsonPath("$[0].attendanceStatus").value("JOINED"))
				.andExpect(jsonPath("$[0].workedMinutes").value((Object) null))
				.andExpect(jsonPath("$[0].calculatedSalary").value((Object) null))
				.andExpect(jsonPath("$[0].payCalculation").doesNotExist())
				.andExpect(jsonPath("$[1].shiftId").value(closedApprovedShift.id()))
				.andExpect(jsonPath("$[1].attendanceId").value(closedApprovedAttendanceId))
				.andExpect(jsonPath("$[1].status").value("CLOSED"))
				.andExpect(jsonPath("$[1].actualStartTime").isString())
				.andExpect(jsonPath("$[1].actualEndTime").isString())
				.andExpect(jsonPath("$[1].attendanceStatus").value("APPROVED"))
				.andExpect(jsonPath("$[1].workedMinutes").value(closedApprovedAttendance.getWorkedMinutes()))
				.andExpect(jsonPath("$[1].calculatedSalary")
						.value(closedApprovedAttendance.getCalculatedSalary().doubleValue()))
				.andExpect(jsonPath("$[1].payCalculation.snapshotStatus").value("COMPLETE"))
				.andExpect(jsonPath("$[2].shiftId").value(activeShift.id()))
				.andExpect(jsonPath("$[2].status").value("ACTIVE"))
				.andExpect(jsonPath("$[2].attendanceStatus").value("JOINED"))
				.andExpect(jsonPath("$[2].workedMinutes").value((Object) null))
				.andExpect(jsonPath("$[2].calculatedSalary").value((Object) null))
				.andExpect(jsonPath("$[2].payCalculation").doesNotExist())
				.andExpect(jsonPath("$[3].shiftId").value(openShift.id()))
				.andExpect(jsonPath("$[3].status").value("OPEN"))
				.andExpect(jsonPath("$[3].workedMinutes").value((Object) null))
				.andExpect(jsonPath("$[3].calculatedSalary").value((Object) null))
				.andExpect(jsonPath("$[3].payCalculation").doesNotExist())
				.andExpect(jsonPath("$[4].shiftId").value(closedJoinedShift.id()))
				.andExpect(jsonPath("$[4].attendanceId").value(closedJoinedAttendanceId))
				.andExpect(jsonPath("$[4].status").value("CLOSED"))
				.andExpect(jsonPath("$[4].attendanceStatus").value("JOINED"))
				.andExpect(jsonPath("$[4].workedMinutes").value((Object) null))
				.andExpect(jsonPath("$[4].calculatedSalary").value((Object) null))
				.andExpect(jsonPath("$[4].payCalculation").doesNotExist());
	}

	/**
	 * Sets two joins to the same timestamp and expects history sorting by joinedAt descending, then attendance id
	 * descending.
	 */
	@Test
	void myShiftHistorySortsByJoinedAtDescendingThenAttendanceIdDescending() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift firstShift = createShift(foremanToken, "First same-time shift");
		CreatedShift secondShift = createShift(foremanToken, "Second same-time shift");
		CreatedShift olderShift = createShift(foremanToken, "Older shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long firstAttendanceId = joinAndGetAttendanceId(workerToken, firstShift.joinCode());
		long secondAttendanceId = joinAndGetAttendanceId(workerToken, secondShift.joinCode());
		long olderAttendanceId = joinAndGetAttendanceId(workerToken, olderShift.joinCode());
		OffsetDateTime sharedJoinedAt = OffsetDateTime.parse("2026-07-06T18:00:00Z");
		setJoinedAt(firstAttendanceId, sharedJoinedAt);
		setJoinedAt(secondAttendanceId, sharedJoinedAt);
		setJoinedAt(olderAttendanceId, sharedJoinedAt.minusMinutes(1));

		getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(3)))
				.andExpect(jsonPath("$[0].attendanceId").value(secondAttendanceId))
				.andExpect(jsonPath("$[1].attendanceId").value(firstAttendanceId))
				.andExpect(jsonPath("$[2].attendanceId").value(olderAttendanceId));
	}

	/**
	 * Calls personal shift history as FOREMAN and ADMIN with no worker-attendance rows and expects an empty list.
	 */
	@Test
	void foremanAndAdminCanGetOwnShiftHistory() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		String adminToken = createAdminAndLogin();

		getMyShiftHistory(foremanToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(0)));
		getMyShiftHistory(adminToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(0)));
	}

	/**
	 * Seeds a foreman-owned shift plus a foreman attendance row and expects /me/shifts to return only the foreman's
	 * own worker-attendance record, not managed worker attendance.
	 */
	@Test
	void foremanGetsOnlyOwnWorkerAttendanceHistory() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		CreatedShift shift = createShift(foremanToken, "Foreman-owned history shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long workerAttendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		User foreman = userRepository.findByEmail("foreman@example.com").orElseThrow();
		long foremanAttendanceId = createAttendanceForUser(
				shift,
				foreman,
				OffsetDateTime.parse("2026-07-06T18:00:00Z")
		);

		getMyShiftHistory(foremanToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].shiftId").value(shift.id()))
				.andExpect(jsonPath("$[0].attendanceId").value(foremanAttendanceId))
				.andExpect(jsonPath("$[0].attendanceStatus").value("JOINED"))
				.andExpect(jsonPath("$[?(@.attendanceId == %d)]".formatted(workerAttendanceId)).isEmpty());
	}

	/**
	 * Calls personal shift history without JWT and expects a 401 response.
	 */
	@Test
	void missingTokenCannotGetMyShiftHistory() throws Exception {
		mockMvc.perform(get(MY_SHIFT_HISTORY_URL))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(MY_SHIFT_HISTORY_URL));
	}

	/**
	 * Calls personal shift history with an invalid JWT and expects token validation to return 401.
	 */
	@Test
	void invalidTokenCannotGetMyShiftHistory() throws Exception {
		mockMvc.perform(get(MY_SHIFT_HISTORY_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(MY_SHIFT_HISTORY_URL));
	}

	/**
	 * Registers a user with default display names and returns a JWT for authenticated attendance requests.
	 *
	 * @param email email address used for registration and login
	 * @param role role sent to public registration
	 * @return JWT access token
	 */
	private String registerAndLogin(String email, String role) throws Exception {
		String accessToken = registerAndLoginWithoutCompany(email, role, "Test", "User");
		if ("FOREMAN".equals(role)) {
			createCompany(accessToken, "Acme Construction");
		}
		else if ("WORKER".equals(role)) {
			joinFirstCompany(accessToken);
		}
		return accessToken;
	}

	/**
	 * Registers a named test user and logs in with the shared password.
	 *
	 * @param email email address used for the account
	 * @param role role sent to registration
	 * @param firstName first name stored on the user
	 * @param lastName last name stored on the user
	 * @return JWT access token
	 */
	private String registerAndLogin(
			String email,
			String role,
			String firstName,
			String lastName
	) throws Exception {
		String accessToken = registerAndLoginWithoutCompany(email, role, firstName, lastName);
		if ("FOREMAN".equals(role)) {
			createCompany(accessToken, "Acme Construction");
		}
		else if ("WORKER".equals(role)) {
			joinFirstCompany(accessToken);
		}
		return accessToken;
	}

	/**
	 * Registers a user and returns a JWT without doing company onboarding.
	 *
	 * @param email email address used for registration and login
	 * @param role role sent to registration
	 * @return JWT access token
	 */
	private String registerAndLoginWithoutCompany(String email, String role) throws Exception {
		return registerAndLoginWithoutCompany(email, role, "Test", "User");
	}

	/**
	 * Registers a named user and logs in without doing company onboarding.
	 *
	 * @param email email address used for the account
	 * @param role role sent to registration
	 * @param firstName first name stored on the user
	 * @param lastName last name stored on the user
	 * @return JWT access token
	 */
	private String registerAndLoginWithoutCompany(
			String email,
			String role,
			String firstName,
			String lastName
	) throws Exception {
		mockMvc.perform(post(REGISTER_URL)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "email": "%s",
								  "password": "password123",
								  "firstName": "%s",
								  "lastName": "%s",
								  "role": "%s"
								}
								""".formatted(email, firstName, lastName, role)))
				.andExpect(status().isCreated());
		TestDataCleaner.verifyRegisteredUser(jdbcTemplate, email);

		return login(email);
	}

	/**
	 * Inserts an ADMIN directly because public registration supports only WORKER and FOREMAN.
	 *
	 * @return JWT access token for the seeded admin
	 */
	private String createAdminAndLogin() throws Exception {
		User admin = new User();
		admin.setEmail("admin@example.com");
		admin.setPasswordHash(passwordEncoder.encode("password123"));
		admin.setFirstName("System");
		admin.setLastName("Admin");
		admin.setRole(Role.ADMIN);
		userRepository.save(admin);

		return login(admin.getEmail());
	}

	/**
	 * Creates a company through the foreman endpoint.
	 *
	 * @param accessToken foreman JWT
	 * @param companyName company name
	 * @return company join code
	 */
	private String createCompany(String accessToken, String companyName) throws Exception {
		MvcResult result = mockMvc.perform(post(CREATE_COMPANY_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "name": "%s",
								  "currencyLabel": "EUR"
								}
								""".formatted(companyName)))
				.andExpect(status().isCreated())
				.andReturn();
		return extractString(result.getResponse().getContentAsString(), JOIN_CODE_PATTERN);
	}

	/**
	 * Joins the first created company through the worker endpoint.
	 *
	 * @param accessToken worker JWT
	 */
	private void joinFirstCompany(String accessToken) throws Exception {
		Company company = companyRepository.findAll().stream()
				.findFirst()
				.orElse(null);
		if (company == null) {
			return;
		}
		joinCompany(accessToken, company.getJoinCode());
	}

	/**
	 * Joins a company through the worker endpoint and asserts success.
	 *
	 * @param accessToken worker JWT
	 * @param joinCode company join code
	 */
	private void joinCompany(String accessToken, String joinCode) throws Exception {
		mockMvc.perform(post(JOIN_COMPANY_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "joinCode": "%s"
								}
								""".formatted(joinCode)))
				.andExpect(status().isOk());
	}

	/**
	 * Logs in an existing test user and extracts the JWT from the JSON response.
	 *
	 * @param email account email
	 * @return JWT access token
	 */
	private String login(String email) throws Exception {
		MvcResult result = mockMvc.perform(post(LOGIN_URL)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "email": "%s",
								  "password": "password123"
								}
								""".formatted(email)))
				.andExpect(status().isOk())
				.andReturn();

		Matcher matcher = ACCESS_TOKEN_PATTERN.matcher(result.getResponse().getContentAsString());
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	/**
	 * Creates an OPEN shift with the default test hourly rate.
	 *
	 * @param accessToken JWT for a FOREMAN or ADMIN
	 * @param title shift title
	 * @return shift id and generated join code
	 */
	private CreatedShift createShift(String accessToken, String title) throws Exception {
		return createShift(accessToken, title, "15.25");
	}

	/**
	 * Creates an OPEN shift while allowing tests to control the default hourly rate.
	 *
	 * @param accessToken JWT for a FOREMAN or ADMIN
	 * @param title shift title
	 * @param defaultHourlyRate JSON numeric value for the shift default rate
	 * @return shift id and generated join code
	 */
	private CreatedShift createShift(String accessToken, String title, String defaultHourlyRate) throws Exception {
		MvcResult result = mockMvc.perform(post(CREATE_SHIFT_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "location": "Cologne",
								  "defaultBreakMinutes": 60,
								  "defaultHourlyRate": %s,
								  "foremanHourlyRate": 25.00
								}
								""".formatted(defaultHourlyRate)))
				.andExpect(status().isCreated())
				.andReturn();

		String response = result.getResponse().getContentAsString();
		return new CreatedShift(extractLong(response, SHIFT_ID_PATTERN), extractString(response, JOIN_CODE_PATTERN));
	}

	/**
	 * Starts a shift through the API and asserts success for setup scenarios.
	 *
	 * @param accessToken JWT for a shift manager
	 * @param shiftId target shift id
	 */
	private void startShift(String accessToken, long shiftId) throws Exception {
		mockMvc.perform(post(CREATE_SHIFT_URL + "/" + shiftId + "/start")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isOk());
	}

	/**
	 * Cancels a shift through the API and asserts success for setup scenarios.
	 *
	 * @param accessToken JWT for the owner foreman
	 * @param shiftId target shift id
	 */
	private void cancelShift(String accessToken, long shiftId) throws Exception {
		mockMvc.perform(post(CREATE_SHIFT_URL + "/" + shiftId + "/cancel")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isOk());
	}

	/**
	 * Closes a shift through the API and asserts success for setup scenarios.
	 *
	 * @param accessToken JWT for a shift manager
	 * @param shiftId target shift id
	 */
	private void closeShift(String accessToken, long shiftId) throws Exception {
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(120));
		mockMvc.perform(post(CREATE_SHIFT_URL + "/" + shiftId + "/close")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isOk());
	}

	/**
	 * Discards a short active shift through the API and asserts success for setup scenarios.
	 *
	 * @param accessToken JWT for the owner foreman
	 * @param shiftId target shift id
	 */
	private void discardShift(String accessToken, long shiftId) throws Exception {
		mockMvc.perform(post(CREATE_SHIFT_URL + "/" + shiftId + "/discard")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isOk());
	}

	/**
	 * Sends a worker join request with a supplied join code.
	 *
	 * @param accessToken JWT for the caller
	 * @param joinCode join code to submit
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions joinShift(String accessToken, String joinCode) throws Exception {
		return mockMvc.perform(post(JOIN_SHIFT_URL)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content(joinPayload(joinCode)));
	}

	/**
	 * Sends a join request that includes an ignored client hourlyRate field.
	 *
	 * @param accessToken JWT for the caller
	 * @param joinCode join code to submit
	 * @param hourlyRate client-provided rate that should not affect attendance
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions joinShiftWithClientRate(String accessToken, String joinCode, String hourlyRate)
			throws Exception {
		return mockMvc.perform(post(JOIN_SHIFT_URL)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{
						  "joinCode": "%s",
						  "hourlyRate": %s
						}
						""".formatted(joinCode, hourlyRate)));
	}

	/**
	 * Joins a shift and extracts the created attendance id from the response.
	 *
	 * @param accessToken worker JWT
	 * @param joinCode shift join code
	 * @return created attendance id
	 */
	private long joinAndGetAttendanceId(String accessToken, String joinCode) throws Exception {
		MvcResult result = joinShift(accessToken, joinCode)
				.andExpect(status().isOk())
				.andReturn();
		return extractLong(result.getResponse().getContentAsString(), ATTENDANCE_ID_PATTERN);
	}

	/**
	 * Sends an attendance approval request, optionally with no body to cover the optional request contract.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId shift id in the URL
	 * @param attendanceId attendance id in the URL
	 * @param payload approval JSON body, or null for no body
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions approveAttendance(
			String accessToken,
			long shiftId,
			long attendanceId,
			String payload
	) throws Exception {
		var request = post(approvalUrl(shiftId, attendanceId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
		if (payload != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(payload);
		}
		return mockMvc.perform(request);
	}

	/**
	 * Reads the current user's personal shift history.
	 *
	 * @param accessToken JWT for the caller
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions getMyShiftHistory(String accessToken) throws Exception {
		return mockMvc.perform(get(MY_SHIFT_HISTORY_URL)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Builds the approval endpoint path for a shift and attendance id pair.
	 *
	 * @param shiftId shift id
	 * @param attendanceId attendance id
	 * @return endpoint path
	 */
	private String approvalUrl(long shiftId, long attendanceId) {
		return CREATE_SHIFT_URL + "/" + shiftId + "/attendance/" + attendanceId + "/approve";
	}

	/**
	 * Builds the attendance list endpoint path for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String attendanceUrl(long shiftId) {
		return CREATE_SHIFT_URL + "/" + shiftId + "/attendance";
	}

	/**
	 * Overrides joinedAt so sorting tests can use deterministic timestamps and tie-breaks.
	 *
	 * @param attendanceId attendance row to update
	 * @param joinedAt timestamp to persist
	 */
	private void setJoinedAt(long attendanceId, OffsetDateTime joinedAt) {
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		attendance.setJoinedAt(joinedAt);
		shiftAttendanceRepository.saveAndFlush(attendance);
	}

	/**
	 * Moves actualStartTime backward to create deterministic closed-shift salary data.
	 *
	 * @param shiftId shift to update
	 * @param actualStartTime timestamp to persist
	 */
	private void setActualStartTime(long shiftId, OffsetDateTime actualStartTime) {
		ShiftSession shiftSession = shiftSessionRepository.findById(shiftId).orElseThrow();
		shiftSession.setActualStartTime(actualStartTime);
		shiftSessionRepository.saveAndFlush(shiftSession);
	}

	/**
	 * Overrides payableStartTime so response mapping tests can exercise legacy/null storage.
	 *
	 * @param attendanceId attendance row to update
	 * @param payableStartTime effective worker payable start to persist
	 */
	private void setPayableStartTime(long attendanceId, OffsetDateTime payableStartTime) {
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		attendance.setPayableStartTime(payableStartTime);
		shiftAttendanceRepository.saveAndFlush(attendance);
	}

	private void approveStoredAttendance(long attendanceId) {
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		attendance.setStatus(AttendanceStatus.APPROVED);
		attendance.setApprovedAt(OffsetDateTime.now(ZoneOffset.UTC));
		shiftAttendanceRepository.saveAndFlush(attendance);
	}

	private void assertPersistedSnapshotsWithSegments(long... attendanceIds) {
		String placeholders = String.join(", ", java.util.Collections.nCopies(attendanceIds.length, "?"));
		Object[] parameters = new Object[attendanceIds.length];
		for (int index = 0; index < attendanceIds.length; index++) {
			parameters[index] = attendanceIds[index];
		}

		assertThat(jdbcTemplate.queryForObject(
				"select count(*) from pay_calculations where attendance_id in (" + placeholders + ")",
				Integer.class,
				parameters
		)).isEqualTo(attendanceIds.length);
		assertThat(jdbcTemplate.queryForObject("""
				select count(distinct calculation.attendance_id)
				from pay_calculations calculation
				join pay_segments segment on segment.pay_calculation_id = calculation.id
				where calculation.attendance_id in (%s)
				""".formatted(placeholders), Integer.class, parameters)).isEqualTo(attendanceIds.length);
	}

	private void assertOwnerForemanManagedStaleSnapshotIsOmitted(StaleSnapshotState state) throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		StaleSnapshotFixture fixture = createFinalizedSnapshotThenMakeIneligible(foremanToken, workerToken, state);

		sqlStatementCollector.clear();

		ResultActions response = mockMvc.perform(get(attendanceUrl(fixture.shift().id()))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].attendanceId").value(fixture.attendanceId()))
				.andExpect(jsonPath("$[0].status").value(state.expectedAttendanceStatus()))
				.andExpect(jsonPath("$[0].hourlyRate").isNumber());
		assertExpectedCalculatedSalary(response, state);
		response.andExpect(jsonPath("$[0].payCalculation").doesNotExist());

		assertNoSnapshotSql(state);
	}

	private void assertWorkerHistoryStaleSnapshotIsOmitted(StaleSnapshotState state) throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		StaleSnapshotFixture fixture = createFinalizedSnapshotThenMakeIneligible(foremanToken, workerToken, state);

		sqlStatementCollector.clear();

		ResultActions response = getMyShiftHistory(workerToken)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].shiftId").value(fixture.shift().id()))
				.andExpect(jsonPath("$[0].attendanceId").value(fixture.attendanceId()))
				.andExpect(jsonPath("$[0].status").value(state.expectedShiftStatus()))
				.andExpect(jsonPath("$[0].attendanceStatus").value(state.expectedAttendanceStatus()))
				.andExpect(jsonPath("$[0].hourlyRate").isNumber());
		assertExpectedCalculatedSalary(response, state);
		response.andExpect(jsonPath("$[0].payCalculation").doesNotExist());

		assertNoSnapshotSql(state);
	}

	private StaleSnapshotFixture createFinalizedSnapshotThenMakeIneligible(
			String foremanToken,
			String workerToken,
			StaleSnapshotState state
	) throws Exception {
		CreatedShift shift = createShift(foremanToken, "Stale snapshot " + state.displayName());
		long attendanceId = joinAndGetAttendanceId(workerToken, shift.joinCode());
		approveAttendance(foremanToken, shift.id(), attendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shift.id());
		closeShift(foremanToken, shift.id());

		makeSnapshotIneligible(state, shift.id(), attendanceId);
		assertPersistedSnapshotsWithSegments(attendanceId);
		return new StaleSnapshotFixture(shift, attendanceId);
	}

	private void makeSnapshotIneligible(StaleSnapshotState state, long shiftId, long attendanceId) {
		switch (state) {
			case OPEN_SHIFT -> jdbcTemplate.update("update shift_sessions set status = 'OPEN' where id = ?", shiftId);
			case ACTIVE_SHIFT -> jdbcTemplate.update("update shift_sessions set status = 'ACTIVE' where id = ?", shiftId);
			case CANCELLED_SHIFT -> jdbcTemplate.update("update shift_sessions set status = 'CANCELLED' where id = ?", shiftId);
			case DISCARDED_SHIFT -> jdbcTemplate.update("""
					update shift_sessions
					set status = 'DISCARDED',
						discarded_at = current_timestamp,
						discarded_by = created_by,
						discard_reason = 'STALE_SNAPSHOT_TEST'
					where id = ?
					""", shiftId);
			case CLOSED_NON_APPROVED_ATTENDANCE -> jdbcTemplate.update(
					"update shift_attendance set status = 'JOINED' where id = ?", attendanceId
			);
			case CLOSED_NULL_CALCULATED_SALARY -> jdbcTemplate.update(
					"update shift_attendance set calculated_salary = null where id = ?", attendanceId
			);
		}
	}

	private void assertExpectedCalculatedSalary(ResultActions response, StaleSnapshotState state) throws Exception {
		if (state.hasPersistedCalculatedSalary()) {
			response.andExpect(jsonPath("$[0].calculatedSalary").isNumber());
		}
		else {
			response.andExpect(jsonPath("$[0].calculatedSalary").value((Object) null));
		}
	}

	private void assertNoSnapshotSql(StaleSnapshotState state) {
		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_calculations"))
				.as("%s must not query pay_calculations".formatted(state.displayName()))
				.isZero();
		assertThat(sqlStatementCollector.countContainingIgnoreCase("pay_segments"))
				.as("%s must not query pay_segments".formatted(state.displayName()))
				.isZero();
	}

	/**
	 * Seeds an attendance row for any user, including FOREMAN or ADMIN, to exercise /me/shifts history filtering.
	 *
	 * @param shift created shift metadata
	 * @param worker user to store as the attendance worker
	 * @param joinedAt join timestamp to persist
	 * @return created attendance id
	 */
	private long createAttendanceForUser(CreatedShift shift, User worker, OffsetDateTime joinedAt) {
		ShiftSession shiftSession = shiftSessionRepository.findById(shift.id()).orElseThrow();
		ShiftAttendance attendance = new ShiftAttendance();
		attendance.setShiftSession(shiftSession);
		attendance.setWorker(worker);
		attendance.setStatus(AttendanceStatus.JOINED);
		attendance.setHourlyRate(shiftSession.getDefaultHourlyRate());
		attendance.setBreakMinutes(shiftSession.getDefaultBreakMinutes());
		attendance.setJoinedAt(joinedAt);
		return shiftAttendanceRepository.saveAndFlush(attendance).getId();
	}

	/**
	 * Builds a join request body for a supplied join code.
	 *
	 * @param joinCode join code value
	 * @return JSON request body
	 */
	private String joinPayload(String joinCode) {
		return """
				{
				  "joinCode": "%s"
				}
				""".formatted(joinCode);
	}

	/**
	 * Extracts a numeric value from a JSON response using a focused regex.
	 *
	 * @param response response body
	 * @param pattern regex with the numeric value in group one
	 * @return parsed long value
	 */
	private long extractLong(String response, Pattern pattern) {
		Matcher matcher = pattern.matcher(response);
		assertThat(matcher.find()).isTrue();
		return Long.parseLong(matcher.group(1));
	}

	/**
	 * Extracts a string value from a JSON response using a focused regex.
	 *
	 * @param response response body
	 * @param pattern regex with the string value in group one
	 * @return extracted string value
	 */
	private String extractString(String response, Pattern pattern) {
		Matcher matcher = pattern.matcher(response);
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class SqlStatementCaptureConfiguration {

		@Bean
		SqlStatementCollector sqlStatementCollector() {
			return new SqlStatementCollector();
		}

		@Bean
		HibernatePropertiesCustomizer statementInspectorCustomizer(SqlStatementCollector sqlStatementCollector) {
			return properties -> properties.put(JdbcSettings.STATEMENT_INSPECTOR, sqlStatementCollector);
		}
	}

	/**
	 * Small setup value object carrying the fields tests need after creating a shift.
	 *
	 * @param id created shift id
	 * @param joinCode generated join code for worker joins
	 */
	private record CreatedShift(long id, String joinCode) {
	}

	private record StaleSnapshotFixture(CreatedShift shift, long attendanceId) {
	}

	private enum StaleSnapshotState {
		OPEN_SHIFT("OPEN shift", "OPEN", "APPROVED", true),
		ACTIVE_SHIFT("ACTIVE shift", "ACTIVE", "APPROVED", true),
		CANCELLED_SHIFT("CANCELLED shift", "CANCELLED", "APPROVED", true),
		DISCARDED_SHIFT("DISCARDED shift", "DISCARDED", "APPROVED", true),
		CLOSED_NON_APPROVED_ATTENDANCE("CLOSED non-approved attendance", "CLOSED", "JOINED", true),
		CLOSED_NULL_CALCULATED_SALARY("CLOSED attendance with null calculated salary", "CLOSED", "APPROVED", false);

		private final String displayName;
		private final String expectedShiftStatus;
		private final String expectedAttendanceStatus;
		private final boolean hasPersistedCalculatedSalary;

		StaleSnapshotState(
				String displayName,
				String expectedShiftStatus,
				String expectedAttendanceStatus,
				boolean hasPersistedCalculatedSalary
		) {
			this.displayName = displayName;
			this.expectedShiftStatus = expectedShiftStatus;
			this.expectedAttendanceStatus = expectedAttendanceStatus;
			this.hasPersistedCalculatedSalary = hasPersistedCalculatedSalary;
		}

		String displayName() {
			return displayName;
		}

		String expectedShiftStatus() {
			return expectedShiftStatus;
		}

		String expectedAttendanceStatus() {
			return expectedAttendanceStatus;
		}

		boolean hasPersistedCalculatedSalary() {
			return hasPersistedCalculatedSalary;
		}
	}
}
