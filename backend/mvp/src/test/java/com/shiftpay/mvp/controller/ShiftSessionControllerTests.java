package com.shiftpay.mvp.controller;

import com.shiftpay.mvp.TestDataCleaner;
import com.shiftpay.mvp.entity.AttendanceStatus;
import com.shiftpay.mvp.entity.Company;
import com.shiftpay.mvp.entity.PaymentStatus;
import com.shiftpay.mvp.entity.ShiftPauseInterval;
import com.shiftpay.mvp.entity.Role;
import com.shiftpay.mvp.entity.ShiftAttendance;
import com.shiftpay.mvp.entity.ShiftSession;
import com.shiftpay.mvp.entity.ShiftStatus;
import com.shiftpay.mvp.entity.User;
import com.shiftpay.mvp.repository.CompanyRepository;
import com.shiftpay.mvp.repository.ShiftAttendanceRepository;
import com.shiftpay.mvp.repository.ShiftPauseIntervalRepository;
import com.shiftpay.mvp.repository.ShiftSessionRepository;
import com.shiftpay.mvp.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller integration tests for shift session endpoints.
 *
 * <p>The class covers create, get, start, cancel, close, and summary APIs with MockMvc. It verifies role access,
 * foreman ownership, shift lifecycle conflicts, salary persistence on close, summary response rules, and DTO fields
 * that must not expose entities or internal timestamps.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ShiftSessionControllerTests {

	private static final String REGISTER_URL = "/api/v1/auth/register";
	private static final String LOGIN_URL = "/api/v1/auth/login";
	private static final String CREATE_COMPANY_URL = "/api/v1/companies";
	private static final String JOIN_COMPANY_URL = "/api/v1/companies/join";
	private static final String CREATE_SHIFT_URL = "/api/v1/shifts";
	private static final String JOIN_SHIFT_URL = "/api/v1/shifts/join";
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
	private ShiftPauseIntervalRepository shiftPauseIntervalRepository;

	@Autowired
	private ShiftSessionRepository shiftSessionRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	/**
	 * Clears data before each API scenario so generated ids, join codes, and ownership checks do not leak between
	 * tests.
	 */
	@BeforeEach
	void setUp() {
		TestDataCleaner.clean(jdbcTemplate);
	}

	/**
	 * Creates a shift as a FOREMAN without title or planned times and expects generated shift metadata.
	 */
	@Test
	void foremanCanCreateShift() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		mockMvc.perform(post(CREATE_SHIFT_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content(validCreateShiftPayload("Foreman shift")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").isNumber())
				.andExpect(jsonPath("$.companyId").isNumber())
				.andExpect(jsonPath("$.companyName").value("Acme Construction"))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.title").value(matchesPattern("[A-Za-z]+ \\d{2}:\\d{2} - Acme Construction")))
				.andExpect(jsonPath("$.title").value(containsString("Acme Construction")))
				.andExpect(jsonPath("$.location").value("Cologne"))
				.andExpect(jsonPath("$.joinCode").isString())
				.andExpect(jsonPath("$.status").value("OPEN"))
				.andExpect(jsonPath("$.actualStartTime").value(nullValue()))
				.andExpect(jsonPath("$.actualEndTime").value(nullValue()))
				.andExpect(jsonPath("$.defaultBreakMinutes").value(60))
				.andExpect(jsonPath("$.defaultHourlyRate").value(15.25))
				.andExpect(jsonPath("$.foremanHourlyRate").value(25.00))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.payPolicyVersionId").value((Object) null))
				.andExpect(jsonPath("$.createdBy").isNumber())
				.andExpect(jsonPath("$.plannedStartTime").doesNotExist())
				.andExpect(jsonPath("$.plannedEndTime").doesNotExist())
				.andExpect(jsonPath("$.*", hasSize(15)));

		assertThat(shiftSessionRepository.count()).isEqualTo(1);
		ShiftSession createdShift = shiftSessionRepository.findAll().getFirst();
		Long foremanCompanyId = jdbcTemplate.queryForObject(
				"select company_id from users where email = ?",
				Long.class,
				"foreman@example.com"
		);
		Long shiftCompanyId = jdbcTemplate.queryForObject(
				"select company_id from shift_sessions where id = ?",
				Long.class,
				createdShift.getId()
		);
		assertThat(shiftCompanyId).isEqualTo(foremanCompanyId);
		assertThat(createdShift.getTitle()).contains("Acme Construction");
		assertThat(createdShift.getPlannedStartTime()).isNull();
		assertThat(createdShift.getPlannedEndTime()).isNull();
		assertThat(createdShift.getActualStartTime()).isNull();
		assertThat(createdShift.getActualEndTime()).isNull();
		assertThat(createdShift.getDefaultHourlyRate()).isEqualByComparingTo("15.25");
		assertThat(createdShift.getForemanHourlyRate()).isEqualByComparingTo("25.00");
	}

	/**
	 * Omitted and explicit-null shift rates resolve independently from company defaults, while zero remains an override.
	 */
	@Test
	void createShiftResolvesCompanyDefaultsIndependentlyAndPreservesZeroOverrides() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		Company company = companyRepository.findAll().getFirst();
		company.setDefaultWorkerHourlyRate(new BigDecimal("20.00"));
		company.setDefaultForemanHourlyRate(new BigDecimal("30.00"));
		companyRepository.saveAndFlush(company);

		createShiftWithPayload(accessToken, "{\"location\":\"Defaults\"}")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.defaultHourlyRate").value(20.00))
				.andExpect(jsonPath("$.foremanHourlyRate").value(30.00))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"));

		createShiftWithPayload(accessToken, """
				{
				  "location": "Explicit null defaults",
				  "defaultHourlyRate": null,
				  "foremanHourlyRate": null
				}
				""")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.defaultHourlyRate").value(20.00))
				.andExpect(jsonPath("$.foremanHourlyRate").value(30.00));

		createShiftWithPayload(accessToken, """
				{
				  "location": "Zero overrides",
				  "defaultHourlyRate": 0,
				  "foremanHourlyRate": 0
				}
				""")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.defaultHourlyRate").value(0))
				.andExpect(jsonPath("$.foremanHourlyRate").value(0));
	}

	/**
	 * Shift creation identifies the independently unresolved rate and refuses a migrated company with no label.
	 */
	@Test
	void createShiftRejectsMissingResolvedRatesAndUnknownCompanyCurrencyLabel() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		Company company = companyRepository.findAll().getFirst();

		createShiftWithPayload(accessToken, "{\"foremanHourlyRate\": 30.00}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("defaultHourlyRate: must not be null"));

		createShiftWithPayload(accessToken, "{\"defaultHourlyRate\": 20.00}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("foremanHourlyRate: must not be null"));

		company.setCurrencyLabel(null);
		companyRepository.saveAndFlush(company);
		createShiftWithPayload(accessToken, "{\"defaultHourlyRate\": 20.00, \"foremanHourlyRate\": 30.00}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message")
						.value("Company currency label must be configured before creating a shift"));
	}

	/**
	 * Currency and rate snapshots remain on the shift after later mutable Company Settings changes.
	 */
	@Test
	void createShiftSnapshotsCompanyRatesAndCurrencyLabelForFutureSettingsChanges() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		Company company = companyRepository.findAll().getFirst();
		company.setDefaultWorkerHourlyRate(new BigDecimal("20.00"));
		company.setDefaultForemanHourlyRate(new BigDecimal("30.00"));
		company.setCurrencyLabel("EUR");
		companyRepository.saveAndFlush(company);

		long shiftId = extractShiftId(createShiftWithPayload(accessToken, "{\"location\":\"Snapshot shift\"}")
				.andExpect(status().isCreated())
				.andReturn());
		company.setDefaultWorkerHourlyRate(new BigDecimal("22.00"));
		company.setDefaultForemanHourlyRate(new BigDecimal("33.00"));
		company.setCurrencyLabel("USD");
		companyRepository.saveAndFlush(company);

		mockMvc.perform(get(CREATE_SHIFT_URL + "/" + shiftId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.defaultHourlyRate").value(20.00))
				.andExpect(jsonPath("$.foremanHourlyRate").value(30.00))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"));
	}

	/**
	 * Attempts shift creation as ADMIN and expects the mobile MVP REST contract to reject lifecycle writes.
	 */
	@Test
	void adminCannotCreateShift() throws Exception {
		String accessToken = createAdminAndLogin();

		mockMvc.perform(post(CREATE_SHIFT_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content(validCreateShiftPayload("Admin shift")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Attempts shift creation as a WORKER and expects role-based authorization to return 403.
	 */
	@Test
	void workerCannotCreateShift() throws Exception {
		String accessToken = registerAndLogin("worker@example.com", "WORKER");

		mockMvc.perform(post(CREATE_SHIFT_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content(validCreateShiftPayload("Worker shift")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Calls the protected create endpoint without JWT and expects the shared 401 error response.
	 */
	@Test
	void missingTokenReturnsUnauthorized() throws Exception {
		mockMvc.perform(post(CREATE_SHIFT_URL)
						.contentType(MediaType.APPLICATION_JSON)
						.content(validCreateShiftPayload("Missing token shift")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Sends a negative default break value and expects request validation to reject the create request.
	 */
	@Test
	void invalidBreakMinutesReturnsBadRequest() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		mockMvc.perform(post(CREATE_SHIFT_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "location": "Cologne",
								  "defaultBreakMinutes": -1,
								  "defaultHourlyRate": 15.25,
								  "foremanHourlyRate": 25.00
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.error").value("Bad Request"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Attempts shift creation before company onboarding and expects the MVP company requirement to return 409.
	 */
	@Test
	void foremanCannotCreateShiftWithoutCompany() throws Exception {
		String accessToken = registerAndLoginWithoutCompany("foreman@example.com", "FOREMAN");

		mockMvc.perform(post(CREATE_SHIFT_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content(validCreateShiftPayload("No company shift")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message")
						.value("Foreman must create a company before creating shifts"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Sends legacy title and planned fields and expects create to ignore them for the MVP contract.
	 */
	@Test
	void plannedFieldsAreNotUsedByCreateContract() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		MvcResult result = createShiftWithPayload(accessToken, """
				{
				  "title": "Client supplied title",
				  "location": "Cologne",
				  "plannedStartTime": "2026-07-01T17:00:00",
				  "plannedEndTime": "2026-07-01T08:00:00",
				  "defaultBreakMinutes": 60,
				  "defaultHourlyRate": 15.25,
				  "foremanHourlyRate": 25.00
				}
				""")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.title").value(containsString("Acme Construction")))
				.andExpect(jsonPath("$.title").value(not("Client supplied title")))
				.andExpect(jsonPath("$.plannedStartTime").doesNotExist())
				.andExpect(jsonPath("$.plannedEndTime").doesNotExist())
				.andReturn();

		ShiftSession shift = shiftSessionRepository.findById(extractShiftId(result)).orElseThrow();
		assertThat(shift.getTitle()).isNotEqualTo("Client supplied title");
		assertThat(shift.getPlannedStartTime()).isNull();
		assertThat(shift.getPlannedEndTime()).isNull();
	}

	/**
	 * Creates several shifts and checks each generated join code is six characters and unique within the sample.
	 */
	@Test
	void joinCodeGeneratedAndUniqueForTestedCases() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		Set<String> joinCodes = new HashSet<>();

		for (int index = 0; index < 5; index++) {
			MvcResult result = mockMvc.perform(post(CREATE_SHIFT_URL)
							.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
							.contentType(MediaType.APPLICATION_JSON)
							.content(validCreateShiftPayload("Shift " + index)))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.joinCode").isString())
					.andReturn();

			String joinCode = extractJoinCode(result);
			assertThat(joinCode).hasSize(6);
			assertThat(joinCodes.add(joinCode)).isTrue();
		}
	}

	/**
	 * Reads a shift as its creator FOREMAN and verifies public shift fields while internal entity fields are hidden.
	 */
	@Test
	void ownerForemanGetsShift() throws Exception {
		String accessToken = registerAndLogin("owner@example.com", "FOREMAN");
		long shiftId = createShift(accessToken, "Owner shift");

		mockMvc.perform(get(shiftUrl(shiftId))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(shiftId))
				.andExpect(jsonPath("$.companyId").isNumber())
				.andExpect(jsonPath("$.companyName").value("Acme Construction"))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.title").value(containsString("Acme Construction")))
				.andExpect(jsonPath("$.location").value("Cologne"))
				.andExpect(jsonPath("$.status").value("OPEN"))
				.andExpect(jsonPath("$.joinCode").isString())
				.andExpect(jsonPath("$.actualStartTime").value(nullValue()))
				.andExpect(jsonPath("$.actualEndTime").value(nullValue()))
				.andExpect(jsonPath("$.discardedAt").value(nullValue()))
				.andExpect(jsonPath("$.discardedBy").value(nullValue()))
				.andExpect(jsonPath("$.discardReason").value(nullValue()))
				.andExpect(jsonPath("$.defaultBreakMinutes").value(60))
				.andExpect(jsonPath("$.defaultHourlyRate").value(15.25))
				.andExpect(jsonPath("$.foremanHourlyRate").value(25.00))
				.andExpect(jsonPath("$.payPolicyVersionId").value((Object) null))
				.andExpect(jsonPath("$.pauseState.allPaused").value(false))
				.andExpect(jsonPath("$.pauseState.personallyPaused").value(false))
				.andExpect(jsonPath("$.createdBy").isNumber())
				.andExpect(jsonPath("$.plannedStartTime").doesNotExist())
				.andExpect(jsonPath("$.plannedEndTime").doesNotExist())
				.andExpect(jsonPath("$.*", hasSize(19)))
				.andExpect(jsonPath("$.company").doesNotExist())
				.andExpect(jsonPath("$.createdAt").doesNotExist())
				.andExpect(jsonPath("$.updatedAt").doesNotExist());
	}

	/**
	 * Tries to read a shift as a different FOREMAN and expects owner-only access to return 403.
	 */
	@Test
	void anotherForemanGetsForbidden() throws Exception {
		String ownerToken = registerAndLogin("owner@example.com", "FOREMAN");
		long shiftId = createShift(ownerToken, "Owner shift");
		String anotherForemanToken = registerAndLogin("another@example.com", "FOREMAN");

		mockMvc.perform(get(shiftUrl(shiftId))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + anotherForemanToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(shiftUrl(shiftId)));
	}

	/**
	 * Reads a foreman-created shift as ADMIN and expects cross-shift admin access to succeed.
	 */
	@Test
	void adminGetsAnyShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Foreman shift");
		String adminToken = createAdminAndLogin();

		mockMvc.perform(get(shiftUrl(shiftId))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(shiftId))
				.andExpect(jsonPath("$.companyName").value("Acme Construction"))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.title").value(containsString("Acme Construction")))
				.andExpect(jsonPath("$.foremanHourlyRate").doesNotExist())
				.andExpect(jsonPath("$.pauseState.allPaused").value(false))
				.andExpect(jsonPath("$.discardedAt").value(nullValue()))
				.andExpect(jsonPath("$.discardedBy").value(nullValue()))
				.andExpect(jsonPath("$.discardReason").value(nullValue()))
				.andExpect(jsonPath("$.payPolicyVersionId").value((Object) null))
				.andExpect(jsonPath("$.*", hasSize(18)));
	}

	/**
	 * Tries to read shift management details as a WORKER and expects role-based denial.
	 */
	@Test
	void workerCannotGetShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Foreman shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		mockMvc.perform(get(shiftUrl(shiftId))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + workerToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(shiftUrl(shiftId)));
	}

	/**
	 * Calls shift details without JWT and expects the security entry point to return 401.
	 */
	@Test
	void missingTokenCannotGetShift() throws Exception {
		mockMvc.perform(get(shiftUrl(1)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(shiftUrl(1)));
	}

	/**
	 * Calls shift details with an invalid JWT and expects token validation to return 401.
	 */
	@Test
	void invalidTokenCannotGetShift() throws Exception {
		mockMvc.perform(get(shiftUrl(1))
						.header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(shiftUrl(1)));
	}

	/**
	 * Requests a missing shift as an allowed role and expects a 404 rather than an authorization error.
	 */
	@Test
	void unknownShiftReturnsNotFoundForAllowedRole() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		mockMvc.perform(get(shiftUrl(999999))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Shift not found"))
				.andExpect(jsonPath("$.path").value(shiftUrl(999999)));
	}

	/**
	 * Starts an OPEN shift as the owner FOREMAN and expects ACTIVE status with an actual start timestamp.
	 */
	@Test
	void ownerForemanStartsShift() throws Exception {
		String accessToken = registerAndLogin("owner@example.com", "FOREMAN");
		long shiftId = createShift(accessToken, "Owner shift");

		mockMvc.perform(post(startShiftUrl(shiftId))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(shiftId))
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.actualStartTime").isString())
				.andExpect(jsonPath("$.payPolicyVersionId").isNumber())
				.andExpect(jsonPath("$.*", hasSize(4)));
	}

	/**
	 * Attempts to start a shift as another FOREMAN and expects ownership checks to return 403.
	 */
	@Test
	void anotherForemanCannotStartShift() throws Exception {
		String ownerToken = registerAndLogin("owner@example.com", "FOREMAN");
		long shiftId = createShift(ownerToken, "Owner shift");
		String anotherForemanToken = registerAndLogin("another@example.com", "FOREMAN");

		mockMvc.perform(post(startShiftUrl(shiftId))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + anotherForemanToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(startShiftUrl(shiftId)));
	}

	/**
	 * Attempts to start a shift as ADMIN and expects the mobile MVP REST contract to reject lifecycle writes.
	 */
	@Test
	void adminCannotStartShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Foreman shift");
		String adminToken = createAdminAndLogin();

		mockMvc.perform(post(startShiftUrl(shiftId))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(startShiftUrl(shiftId)));
	}

	/**
	 * Attempts to start a shift as WORKER and expects role-based authorization to reject the request.
	 */
	@Test
	void workerCannotStartShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Foreman shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		mockMvc.perform(post(startShiftUrl(shiftId))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + workerToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(startShiftUrl(shiftId)));
	}

	/**
	 * Calls the start endpoint without JWT and expects 401 before service logic runs.
	 */
	@Test
	void missingTokenCannotStartShift() throws Exception {
		mockMvc.perform(post(startShiftUrl(1)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(startShiftUrl(1)));
	}

	/**
	 * Calls the start endpoint with a malformed JWT and expects 401.
	 */
	@Test
	void invalidTokenCannotStartShift() throws Exception {
		mockMvc.perform(post(startShiftUrl(1))
						.header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(startShiftUrl(1)));
	}

	/**
	 * Attempts to start a missing shift as an allowed role and expects a 404 shift-not-found response.
	 */
	@Test
	void unknownShiftCannotBeStarted() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		mockMvc.perform(post(startShiftUrl(999999))
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Shift not found"))
				.andExpect(jsonPath("$.path").value(startShiftUrl(999999)));
	}

	/**
	 * Starts the same shift twice and expects the second call to fail because only OPEN shifts can start.
	 */
	@Test
	void repeatedStartReturnsConflict() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(accessToken, "Foreman shift");

		startShift(accessToken, shiftId).andExpect(status().isOk());

		startShift(accessToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift can only be started when status is OPEN"))
				.andExpect(jsonPath("$.path").value(startShiftUrl(shiftId)));
	}

	/**
	 * Checks that start persists ACTIVE status and records actualStartTime in the expected time window.
	 */
	@Test
	void startPersistsActiveStatusAndActualStartTime() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(accessToken, "Foreman shift");
		OffsetDateTime beforeStart = OffsetDateTime.now(ZoneOffset.UTC);

		startShift(accessToken, shiftId).andExpect(status().isOk());

		ShiftSession persistedShift = shiftSessionRepository.findById(shiftId).orElseThrow();
		assertThat(persistedShift.getStatus()).isEqualTo(ShiftStatus.ACTIVE);
		assertThat(persistedShift.getActualStartTime())
				.isNotNull()
				.isAfterOrEqualTo(beforeStart)
				.isBeforeOrEqualTo(OffsetDateTime.now(ZoneOffset.UTC));
	}

	/**
	 * Cancels an OPEN shift as owner FOREMAN and expects a CANCELLED shift without actual times.
	 */
	@Test
	void ownerForemanCanCancelOpenShift() throws Exception {
		String accessToken = registerAndLogin("owner@example.com", "FOREMAN");
		long shiftId = createShift(accessToken, "Owner shift");

		cancelShift(accessToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(shiftId))
				.andExpect(jsonPath("$.companyId").isNumber())
				.andExpect(jsonPath("$.companyName").value("Acme Construction"))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.status").value("CANCELLED"))
				.andExpect(jsonPath("$.actualStartTime").value(nullValue()))
				.andExpect(jsonPath("$.actualEndTime").value(nullValue()))
				.andExpect(jsonPath("$.discardedAt").value(nullValue()))
				.andExpect(jsonPath("$.discardedBy").value(nullValue()))
				.andExpect(jsonPath("$.discardReason").value(nullValue()))
				.andExpect(jsonPath("$.foremanHourlyRate").value(25.00))
				.andExpect(jsonPath("$.payPolicyVersionId").value((Object) null))
				.andExpect(jsonPath("$.pauseState.allPaused").value(false))
				.andExpect(jsonPath("$.*", hasSize(19)));

		ShiftSession persistedShift = shiftSessionRepository.findById(shiftId).orElseThrow();
		assertThat(persistedShift.getStatus()).isEqualTo(ShiftStatus.CANCELLED);
		assertThat(persistedShift.getActualStartTime()).isNull();
		assertThat(persistedShift.getActualEndTime()).isNull();
		assertThat(persistedShift.getForemanWorkedMinutes()).isNull();
		assertThat(persistedShift.getForemanCalculatedSalary()).isNull();
	}

	/**
	 * Attempts to cancel a shift as WORKER and expects role-based authorization to reject the request.
	 */
	@Test
	void workerCannotCancelShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Foreman shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		cancelShift(workerToken, shiftId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(cancelShiftUrl(shiftId)));
	}

	/**
	 * Attempts to cancel a shift as ADMIN and expects the mobile MVP REST contract to reject lifecycle writes.
	 */
	@Test
	void adminCannotCancelShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Foreman shift");
		String adminToken = createAdminAndLogin();

		cancelShift(adminToken, shiftId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(cancelShiftUrl(shiftId)));
	}

	/**
	 * Attempts to cancel another foreman's shift and expects ownership checks to return 403.
	 */
	@Test
	void anotherForemanCannotCancelShift() throws Exception {
		String ownerToken = registerAndLogin("owner@example.com", "FOREMAN");
		long shiftId = createShift(ownerToken, "Owner shift");
		String anotherForemanToken = registerAndLogin("another@example.com", "FOREMAN");

		cancelShift(anotherForemanToken, shiftId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(cancelShiftUrl(shiftId)));
	}

	/**
	 * Attempts to cancel an ACTIVE shift and expects a lifecycle conflict.
	 */
	@Test
	void cannotCancelStartedShift() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createActiveShift(accessToken, "Active shift");

		cancelShift(accessToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift can only be cancelled before it starts"))
				.andExpect(jsonPath("$.path").value(cancelShiftUrl(shiftId)));
	}

	/**
	 * Attempts to cancel a CLOSED shift and expects a lifecycle conflict.
	 */
	@Test
	void cannotCancelClosedShift() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createActiveShift(accessToken, "Closed shift");
		closeShift(accessToken, shiftId).andExpect(status().isOk());

		cancelShift(accessToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift can only be cancelled before it starts"))
				.andExpect(jsonPath("$.path").value(cancelShiftUrl(shiftId)));
	}

	/**
	 * Cancels the same shift twice and expects the second call to fail because cancel is not idempotent.
	 */
	@Test
	void repeatedCancelReturnsConflict() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(accessToken, "Cancelled shift");

		cancelShift(accessToken, shiftId).andExpect(status().isOk());

		cancelShift(accessToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift can only be cancelled before it starts"))
				.andExpect(jsonPath("$.path").value(cancelShiftUrl(shiftId)));
	}

	/**
	 * Cancels an OPEN shift, then expects start to reject the terminal CANCELLED state.
	 */
	@Test
	void cannotStartCancelledShift() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(accessToken, "Cancelled shift");

		cancelShift(accessToken, shiftId).andExpect(status().isOk());

		startShift(accessToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift can only be started when status is OPEN"))
				.andExpect(jsonPath("$.path").value(startShiftUrl(shiftId)));
	}

	/**
	 * Cancels an OPEN shift, then expects close to reject the terminal CANCELLED state.
	 */
	@Test
	void cannotCloseCancelledShift() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(accessToken, "Cancelled shift");

		cancelShift(accessToken, shiftId).andExpect(status().isOk());

		closeShift(accessToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift can only be closed when status is ACTIVE"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(shiftId)));
	}

	/**
	 * Cancels a shift with approved attendance and expects no salary persistence and no summary availability.
	 */
	@Test
	void cancelledShiftDoesNotCalculateSalaryAndSummaryIsUnavailable() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Cancelled summary shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{}").andExpect(status().isOk());

		cancelShift(foremanToken, shiftId).andExpect(status().isOk());

		ShiftSession persistedShift = shiftSessionRepository.findById(shiftId).orElseThrow();
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		assertThat(persistedShift.getStatus()).isEqualTo(ShiftStatus.CANCELLED);
		assertThat(persistedShift.getForemanWorkedMinutes()).isNull();
		assertThat(persistedShift.getForemanCalculatedSalary()).isNull();
		assertThat(attendance.getStatus()).isEqualTo(AttendanceStatus.APPROVED);
		assertThat(attendance.getWorkedMinutes()).isNull();
		assertThat(attendance.getCalculatedSalary()).isNull();

		getSummary(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift summary is available only for CLOSED shifts"))
				.andExpect(jsonPath("$.path").value(summaryUrl(shiftId)));
	}

	/**
	 * Closes an ACTIVE shift as owner FOREMAN and expects CLOSED status plus an actual end timestamp.
	 */
	@Test
	void ownerForemanClosesActiveShift() throws Exception {
		String accessToken = registerAndLogin("owner@example.com", "FOREMAN");
		long shiftId = createActiveShift(accessToken, "Owner shift");

		closeShift(accessToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(shiftId))
				.andExpect(jsonPath("$.status").value("CLOSED"))
				.andExpect(jsonPath("$.actualEndTime").isString())
				.andExpect(jsonPath("$.payPolicyVersionId").isNumber())
				.andExpect(jsonPath("$.*", hasSize(4)));
	}

	/**
	 * Attempts to close another foreman's shift and expects ownership enforcement to return 403.
	 */
	@Test
	void anotherForemanCannotCloseShift() throws Exception {
		String ownerToken = registerAndLogin("owner@example.com", "FOREMAN");
		long shiftId = createActiveShift(ownerToken, "Owner shift");
		String anotherForemanToken = registerAndLogin("another@example.com", "FOREMAN");

		closeShift(anotherForemanToken, shiftId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(shiftId)));
	}

	/**
	 * Attempts to close a shift as ADMIN and expects the mobile MVP REST contract to reject lifecycle writes.
	 */
	@Test
	void adminCannotCloseShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createActiveShift(foremanToken, "Foreman shift");
		String adminToken = createAdminAndLogin();

		closeShift(adminToken, shiftId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(shiftId)));
	}

	/**
	 * Attempts to close a shift as WORKER and expects role-based authorization to return 403.
	 */
	@Test
	void workerCannotCloseShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createActiveShift(foremanToken, "Foreman shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		closeShift(workerToken, shiftId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(shiftId)));
	}

	/**
	 * Calls close without JWT and expects the security layer to return Unauthorized.
	 */
	@Test
	void missingTokenCannotCloseShift() throws Exception {
		mockMvc.perform(post(closeShiftUrl(1)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(1)));
	}

	/**
	 * Calls close with an invalid JWT and expects token validation to reject the request.
	 */
	@Test
	void invalidTokenCannotCloseShift() throws Exception {
		mockMvc.perform(post(closeShiftUrl(1))
						.header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(1)));
	}

	/**
	 * Attempts to close a missing shift as an allowed role and expects a 404 response.
	 */
	@Test
	void unknownShiftCannotBeClosed() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		closeShift(accessToken, 999999)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Shift not found"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(999999)));
	}

	/**
	 * Attempts to close a shift that is still OPEN and expects the lifecycle conflict message.
	 */
	@Test
	void closingOpenShiftReturnsConflict() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(accessToken, "Open shift");

		closeShift(accessToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift can only be closed when status is ACTIVE"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(shiftId)));
	}

	/**
	 * Closes an ACTIVE shift once, then expects a second close attempt to fail because the shift is already CLOSED.
	 */
	@Test
	void repeatedCloseReturnsConflict() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createActiveShift(accessToken, "Active shift");

		closeShift(accessToken, shiftId).andExpect(status().isOk());

		closeShift(accessToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift can only be closed when status is ACTIVE"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(shiftId)));
	}

	/**
	 * Requires an explicit save/discard decision before closing an active shift shorter than 15 minutes.
	 */
	@Test
	void shortActiveShiftCloseWithoutDecisionReturnsConflictAndDoesNotMutate() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShortActiveShift(foremanToken, "Short decision shift");
		startMyPause(foremanToken, shiftId).andExpect(status().isOk());

		closeShift(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message")
						.value("Shift duration is less than 15 minutes; confirm whether to save or discard"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(shiftId)))
				.andExpect(jsonPath("$.code").value("SHORT_SHIFT_REQUIRES_DECISION"))
				.andExpect(jsonPath("$.actualDurationMinutes").isNumber())
				.andExpect(jsonPath("$.minimumDurationMinutes").value(15));

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		assertThat(shift.getStatus()).isEqualTo(ShiftStatus.ACTIVE);
		assertThat(shift.getActualEndTime()).isNull();
		assertThat(shift.getForemanWorkedMinutes()).isNull();
		assertThat(shift.getForemanCalculatedSalary()).isNull();
		assertThat(activePauseCount(shiftId)).isEqualTo(1);
	}

	/**
	 * Saves a short active shift when the foreman explicitly confirms it.
	 */
	@Test
	void shortActiveShiftCloseWithSaveShortShiftSucceeds() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Saved short shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(10));

		closeShift(foremanToken, shiftId, "{\"saveShortShift\": true}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CLOSED"))
				.andExpect(jsonPath("$.actualEndTime").isString());

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		assertThat(shift.getStatus()).isEqualTo(ShiftStatus.CLOSED);
		assertThat(shift.getForemanWorkedMinutes()).isNotNull();
		assertThat(shift.getForemanCalculatedSalary()).isNotNull();
		assertThat(attendance.getWorkedMinutes()).isNotNull();
		assertThat(attendance.getCalculatedSalary()).isNotNull();
		assertThat(attendance.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
	}

	/**
	 * Keeps normal-duration close behavior unchanged when saveShortShift is omitted.
	 */
	@Test
	void normalDurationCloseWithoutSaveShortShiftSucceeds() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createActiveShift(accessToken, "Normal close shift");

		closeShift(accessToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CLOSED"));

		assertThat(shiftSessionRepository.findById(shiftId).orElseThrow().getStatus())
				.isEqualTo(ShiftStatus.CLOSED);
	}

	/**
	 * Discards a short active shift and records audit fields without calculating payroll.
	 */
	@Test
	void discardShortActiveShiftSucceedsAndClearsPayroll() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Discarded short shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(10));

		discardShift(foremanToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("DISCARDED"))
				.andExpect(jsonPath("$.actualEndTime").isString())
				.andExpect(jsonPath("$.discardedAt").isString())
				.andExpect(jsonPath("$.discardedBy").isNumber())
				.andExpect(jsonPath("$.discardReason").value("SHORT_SHIFT_NOT_SAVED"));

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		assertThat(shift.getStatus()).isEqualTo(ShiftStatus.DISCARDED);
		assertThat(shift.getDiscardedAt()).isEqualTo(shift.getActualEndTime());
		assertThat(shift.getDiscardedBy()).isNotNull();
		assertThat(shift.getDiscardReason()).isEqualTo("SHORT_SHIFT_NOT_SAVED");
		assertThat(shift.getForemanWorkedMinutes()).isNull();
		assertThat(shift.getForemanPauseMinutes()).isNull();
		assertThat(shift.getForemanCalculatedSalary()).isNull();
		assertThat(attendance.getWorkedMinutes()).isNull();
		assertThat(attendance.getPauseMinutes()).isNull();
		assertThat(attendance.getCalculatedSalary()).isNull();
		assertThat(attendance.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
	}

	/**
	 * Rejects discard once an active shift reaches the normal-duration threshold.
	 */
	@Test
	void discardNormalDurationActiveShiftReturnsConflict() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createActiveShift(foremanToken, "Normal duration discard shift");

		discardShift(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.message").value("Only shifts shorter than 15 minutes can be discarded"))
				.andExpect(jsonPath("$.path").value(discardShiftUrl(shiftId)));

		assertThat(shiftSessionRepository.findById(shiftId).orElseThrow().getStatus())
				.isEqualTo(ShiftStatus.ACTIVE);
	}

	/**
	 * Allows discard only for ACTIVE shifts.
	 */
	@Test
	void cannotDiscardOpenClosedCancelledOrDiscardedShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long openShiftId = createShift(foremanToken, "Open discard shift");
		long closedShiftId = createActiveShift(foremanToken, "Closed discard shift");
		closeShift(foremanToken, closedShiftId).andExpect(status().isOk());
		long cancelledShiftId = createShift(foremanToken, "Cancelled discard shift");
		cancelShift(foremanToken, cancelledShiftId).andExpect(status().isOk());
		long discardedShiftId = createShortActiveShift(foremanToken, "Discarded repeat shift");
		discardShift(foremanToken, discardedShiftId).andExpect(status().isOk());

		discardShift(foremanToken, openShiftId).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Shift can only be discarded when status is ACTIVE"));
		discardShift(foremanToken, closedShiftId).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Shift can only be discarded when status is ACTIVE"));
		discardShift(foremanToken, cancelledShiftId).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Shift can only be discarded when status is ACTIVE"));
		discardShift(foremanToken, discardedShiftId).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Shift can only be discarded when status is ACTIVE"));
	}

	/**
	 * Enforces terminal DISCARDED lifecycle restrictions on start, close, cancel, join, pause, and summary.
	 */
	@Test
	void discardedShiftCannotStartCloseCancelJoinPauseOrReturnSummary() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShortActiveShift(foremanToken, "Discarded terminal shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		discardShift(foremanToken, shiftId).andExpect(status().isOk());

		startShift(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Shift can only be started when status is OPEN"))
				.andExpect(jsonPath("$.path").value(startShiftUrl(shiftId)));
		closeShift(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Shift can only be closed when status is ACTIVE"))
				.andExpect(jsonPath("$.path").value(closeShiftUrl(shiftId)));
		cancelShift(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Shift can only be cancelled before it starts"))
				.andExpect(jsonPath("$.path").value(cancelShiftUrl(shiftId)));
		joinShift(workerToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Workers can only join shifts with status OPEN or ACTIVE"))
				.andExpect(jsonPath("$.path").value(JOIN_SHIFT_URL));
		startMyPause(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Pause is available only while shift status is ACTIVE"))
				.andExpect(jsonPath("$.path").value(myPauseStartUrl(shiftId)));
		endMyPause(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Pause is available only while shift status is ACTIVE"))
				.andExpect(jsonPath("$.path").value(myPauseEndUrl(shiftId)));
		startAllPause(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Pause is available only while shift status is ACTIVE"))
				.andExpect(jsonPath("$.path").value(allPauseStartUrl(shiftId)));
		endAllPause(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Pause is available only while shift status is ACTIVE"))
				.andExpect(jsonPath("$.path").value(allPauseEndUrl(shiftId)));
		getSummary(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Shift summary is available only for CLOSED shifts"))
				.andExpect(jsonPath("$.path").value(summaryUrl(shiftId)));
	}

	/**
	 * Ends active pause intervals when a short shift is discarded.
	 */
	@Test
	void discardAutoEndsActivePausesForAudit() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShortActiveShift(foremanToken, "Discarded paused shift");
		startMyPause(foremanToken, shiftId).andExpect(status().isOk());
		startAllPause(foremanToken, shiftId).andExpect(status().isOk());
		assertThat(activePauseCount(shiftId)).isEqualTo(2);

		discardShift(foremanToken, shiftId).andExpect(status().isOk());

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		assertThat(activePauseCount(shiftId)).isZero();
		assertThat(shiftPauseIntervalsFor(shiftId))
				.allSatisfy((pauseInterval) -> assertThat(pauseInterval.getEndedAt()).isEqualTo(shift.getDiscardedAt()));
	}

	/**
	 * Keeps discarded joined shifts renderable in worker history without salary fields.
	 */
	@Test
	void workerHistoryIncludesDiscardedShiftWithoutSalaryFields() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Discarded worker history shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(10));
		discardShift(foremanToken, shiftId).andExpect(status().isOk());

		mockMvc.perform(get("/api/v1/me/shifts")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + workerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].shiftId").value(shiftId))
				.andExpect(jsonPath("$[0].status").value("DISCARDED"))
				.andExpect(jsonPath("$[0].attendanceId").value(attendanceId))
				.andExpect(jsonPath("$[0].pauseMinutes").value(nullValue()))
				.andExpect(jsonPath("$[0].workedMinutes").value(nullValue()))
				.andExpect(jsonPath("$[0].calculatedSalary").value(nullValue()));
	}

	/**
	 * Verifies close persists CLOSED status and records actualEndTime after actualStartTime.
	 */
	@Test
	void closePersistsStatusAndChronologicalActualEndTime() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createActiveShift(accessToken, "Active shift");
		OffsetDateTime beforeClose = OffsetDateTime.now(ZoneOffset.UTC);

		closeShift(accessToken, shiftId).andExpect(status().isOk());

		ShiftSession persistedShift = shiftSessionRepository.findById(shiftId).orElseThrow();
		assertThat(persistedShift.getStatus()).isEqualTo(ShiftStatus.CLOSED);
		assertThat(persistedShift.getActualEndTime())
				.isNotNull()
				.isAfterOrEqualTo(beforeClose)
				.isBeforeOrEqualTo(OffsetDateTime.now(ZoneOffset.UTC))
				.isAfterOrEqualTo(persistedShift.getActualStartTime());
	}

	/**
	 * Closes a shift with APPROVED attendance and expects worked minutes and salary to be persisted from shift time,
	 * break, and attendance rate.
	 */
	@Test
	void closeCalculatesSalaryForApprovedAttendance() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Salary shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(540));

		closeShift(foremanToken, shiftId).andExpect(status().isOk());

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		int expectedWorkedMinutes = expectedWorkedMinutes(shift, attendance);
		assertThat(attendance.getStatus()).isEqualTo(AttendanceStatus.APPROVED);
		assertThat(attendance.getWorkedMinutes()).isEqualTo(expectedWorkedMinutes);
		assertThat(attendance.getCalculatedSalary())
				.isEqualByComparingTo(expectedSalary(expectedWorkedMinutes, attendance.getHourlyRate()));
	}

	/**
	 * Closes a shift with a late ACTIVE approval and expects worker salary to start from the attendance payable start,
	 * not the global shift actualStartTime.
	 */
	@Test
	void closeCalculatesLateApprovedWorkerSalaryFromPayableStart() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Late salary shift");
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		OffsetDateTime actualStart = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(180);
		setActualStartTime(shiftId, actualStart);
		String workerToken = registerAndLogin("late.worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{}").andExpect(status().isOk());
		OffsetDateTime payableStart = actualStart.plusMinutes(60);
		setAttendanceBreakMinutes(attendanceId, 0);
		setPayableStartTime(attendanceId, payableStart);

		closeShift(foremanToken, shiftId).andExpect(status().isOk());

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		long fullShiftDuration = Duration.between(shift.getActualStartTime(), shift.getActualEndTime()).toMinutes();
		long workerDuration = Duration.between(payableStart, shift.getActualEndTime()).toMinutes();
		assertThat(workerDuration).isLessThan(fullShiftDuration);
		assertThat(attendance.getWorkedMinutes()).isEqualTo(Math.toIntExact(workerDuration));
		assertThat(attendance.getCalculatedSalary())
				.isEqualByComparingTo(expectedSalary(Math.toIntExact(workerDuration), attendance.getHourlyRate()));
	}

	/**
	 * Closes a shift with a late approved worker whose static break is longer than the payable window and expects
	 * paid worker minutes and salary to clamp to zero.
	 */
	@Test
	void closeClampsLateApprovedWorkerStaticBreakGreaterThanPayableWindow() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Late clamped salary shift");
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		OffsetDateTime actualStart = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(120);
		setActualStartTime(shiftId, actualStart);
		String workerToken = registerAndLogin("late.clamped.worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{}").andExpect(status().isOk());
		OffsetDateTime payableStart = actualStart.plusMinutes(100);
		setPayableStartTime(attendanceId, payableStart);

		closeShift(foremanToken, shiftId).andExpect(status().isOk());

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		long workerDuration = Duration.between(payableStart, shift.getActualEndTime()).toMinutes();
		assertThat(workerDuration).isLessThan(attendance.getBreakMinutes());
		assertThat(attendance.getPauseMinutes()).isZero();
		assertThat(attendance.getWorkedMinutes()).isZero();
		assertThat(attendance.getCalculatedSalary()).isEqualByComparingTo("0.00");
		assertThat(attendance.getCalculatedSalary().scale()).isEqualTo(2);
	}

	/**
	 * Closes a shift and expects private foreman salary fields to be persisted on the shift, not attendance.
	 */
	@Test
	void closeCalculatesAndPersistsForemanSalaryWithoutForemanAttendance() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Foreman salary shift");
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(540));
		long attendanceCountBeforeClose = shiftAttendanceRepository.count();

		closeShift(foremanToken, shiftId).andExpect(status().isOk());

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		int expectedForemanWorkedMinutes = expectedForemanWorkedMinutes(shift);
		assertThat(shift.getForemanWorkedMinutes()).isEqualTo(expectedForemanWorkedMinutes);
		assertThat(shift.getForemanCalculatedSalary())
				.isEqualByComparingTo(expectedSalary(expectedForemanWorkedMinutes, shift.getForemanHourlyRate()));
		assertThat(shift.getForemanCalculatedSalary().scale()).isEqualTo(2);
		assertThat(shiftAttendanceRepository.count()).isEqualTo(attendanceCountBeforeClose);
	}

	/**
	 * Approves attendance with a rate override and expects close-time salary to use the attendance override.
	 */
	@Test
	void closeUsesAttendanceOverrideHourlyRateForSalary() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Override salary shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{\"hourlyRate\": 18.50}")
				.andExpect(status().isOk());
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(180));

		closeShift(foremanToken, shiftId).andExpect(status().isOk());

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		int expectedWorkedMinutes = expectedWorkedMinutes(shift, attendance);
		assertThat(attendance.getHourlyRate()).isEqualByComparingTo("18.50");
		assertThat(attendance.getWorkedMinutes()).isEqualTo(expectedWorkedMinutes);
		assertThat(attendance.getCalculatedSalary())
				.isEqualByComparingTo(expectedSalary(expectedWorkedMinutes, new BigDecimal("18.50")));
	}

	/**
	 * Leaves attendance in JOINED state, closes the shift, and expects salary/payment fields to reset.
	 */
	@Test
	void closeLeavesJoinedAttendanceWithoutSalary() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Joined attendance shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		ShiftAttendance attendanceBeforeClose = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		attendanceBeforeClose.setWorkedMinutes(30);
		attendanceBeforeClose.setPauseMinutes(0);
		attendanceBeforeClose.setCalculatedSalary(new BigDecimal("7.50"));
		attendanceBeforeClose.setPaymentStatus(PaymentStatus.PAID);
		attendanceBeforeClose.setPaidAt(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5));
		shiftAttendanceRepository.saveAndFlush(attendanceBeforeClose);
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(120));

		closeShift(foremanToken, shiftId).andExpect(status().isOk());

		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		assertThat(attendance.getStatus()).isEqualTo(AttendanceStatus.JOINED);
		assertThat(attendance.getWorkedMinutes()).isNull();
		assertThat(attendance.getPauseMinutes()).isNull();
		assertThat(attendance.getCalculatedSalary()).isNull();
		assertThat(attendance.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
		assertThat(attendance.getPaidAt()).isNull();
	}

	/**
	 * Makes the payable window shorter than the attendance break and expects close to persist zero paid minutes.
	 */
	@Test
	void breakGreaterThanDurationClampsAttendanceSalaryAndClosesShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Clamped break salary shift");
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{}").andExpect(status().isOk());
		ShiftSession shiftBeforeClose = shiftSessionRepository.findById(shiftId).orElseThrow();
		shiftBeforeClose.setDefaultBreakMinutes(0);
		shiftSessionRepository.saveAndFlush(shiftBeforeClose);
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(10));

		closeShift(foremanToken, shiftId, "{\"saveShortShift\": true}").andExpect(status().isOk());

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		assertThat(shift.getStatus()).isEqualTo(ShiftStatus.CLOSED);
		assertThat(shift.getActualEndTime()).isNotNull();
		assertThat(shift.getForemanWorkedMinutes()).isPositive();
		assertThat(shift.getForemanCalculatedSalary()).isPositive();
		assertThat(attendance.getWorkedMinutes()).isZero();
		assertThat(attendance.getCalculatedSalary()).isEqualByComparingTo("0.00");
	}

	/**
	 * Makes the shift duration shorter than the default break and expects private foreman salary to clamp to zero.
	 */
	@Test
	void defaultBreakGreaterThanDurationClampsForemanSalaryAndKeepsItPrivate() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Clamped foreman break salary shift");
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(10));

		closeShift(foremanToken, shiftId, "{\"saveShortShift\": true}").andExpect(status().isOk());

		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();
		assertThat(shift.getStatus()).isEqualTo(ShiftStatus.CLOSED);
		assertThat(shift.getForemanWorkedMinutes()).isZero();
		assertThat(shift.getForemanCalculatedSalary()).isEqualByComparingTo("0.00");

		getSummary(foremanToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.foremanWorkedMinutes").value(0))
				.andExpect(jsonPath("$.foremanPauseMinutes").value(0))
				.andExpect(jsonPath("$.foremanHourlyRate").value(25.00))
				.andExpect(jsonPath("$.foremanSalary").value(0.00));

		String adminToken = createAdminAndLogin();
		getSummary(adminToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.foremanWorkedMinutes").doesNotExist())
				.andExpect(jsonPath("$.foremanPauseMinutes").doesNotExist())
				.andExpect(jsonPath("$.foremanHourlyRate").doesNotExist())
				.andExpect(jsonPath("$.foremanSalary").doesNotExist());
	}

	/**
	 * Builds a closed shift with two approved workers and one unapproved worker, then expects the summary to include
	 * only approved persisted salary rows ordered by worker name without user entity fields.
	 */
	@Test
	void ownerForemanGetsClosedShiftSummary() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Summary shift");
		String firstWorkerToken = registerAndLogin(
				"first.worker@example.com",
				"WORKER",
				"Bob",
				"Alpha"
		);
		String secondWorkerToken = registerAndLogin(
				"second.worker@example.com",
				"WORKER",
				"Anna",
				"Zulu"
		);
		String joinedWorkerToken = registerAndLogin(
				"joined.worker@example.com",
				"WORKER",
				"Charlie",
				"Beta"
		);
		long firstAttendanceId = joinAndGetAttendanceId(firstWorkerToken, shiftId);
		long secondAttendanceId = joinAndGetAttendanceId(secondWorkerToken, shiftId);
		long joinedAttendanceId = joinAndGetAttendanceId(joinedWorkerToken, shiftId);
		approveAttendance(foremanToken, shiftId, secondAttendanceId, "{\"hourlyRate\": 18.50}")
				.andExpect(status().isOk());
		approveAttendance(foremanToken, shiftId, firstAttendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(540));
		closeShift(foremanToken, shiftId).andExpect(status().isOk());

		ShiftAttendance firstAttendance = shiftAttendanceRepository.findById(firstAttendanceId).orElseThrow();
		ShiftAttendance secondAttendance = shiftAttendanceRepository.findById(secondAttendanceId).orElseThrow();
		ShiftAttendance joinedAttendance = shiftAttendanceRepository.findById(joinedAttendanceId).orElseThrow();
		BigDecimal totalSalary = firstAttendance.getCalculatedSalary()
				.add(secondAttendance.getCalculatedSalary())
				.setScale(2, RoundingMode.HALF_UP);
		BigDecimal totalBaseAmount = jdbcTemplate.queryForObject(
				"select sum(total_base_amount) from pay_calculations where shift_session_id = ?",
				BigDecimal.class,
				shiftId
		).setScale(8, RoundingMode.HALF_UP);
		BigDecimal totalPremiumAmount = jdbcTemplate.queryForObject(
				"select sum(total_premium_amount) from pay_calculations where shift_session_id = ?",
				BigDecimal.class,
				shiftId
		).setScale(8, RoundingMode.HALF_UP);
		BigDecimal firstCalculationTotal = jdbcTemplate.queryForObject(
				"select total_amount from pay_calculations where attendance_id = ?",
				BigDecimal.class,
				firstAttendanceId
		);
		ShiftSession shift = shiftSessionRepository.findById(shiftId).orElseThrow();

		getSummary(foremanToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.shiftId").value(shiftId))
				.andExpect(jsonPath("$.status").value("CLOSED"))
				.andExpect(jsonPath("$.totalWorkers").value(2))
				.andExpect(jsonPath("$.totalSalary").value(totalSalary.doubleValue()))
				.andExpect(jsonPath("$.totalBaseAmount").value(totalBaseAmount.doubleValue()))
				.andExpect(jsonPath("$.totalPremiumAmount").value(totalPremiumAmount.doubleValue()))
				.andExpect(jsonPath("$.foremanWorkedMinutes").value(shift.getForemanWorkedMinutes()))
				.andExpect(jsonPath("$.foremanPauseMinutes").value(shift.getForemanPauseMinutes()))
				.andExpect(jsonPath("$.foremanHourlyRate").value(25.00))
				.andExpect(jsonPath("$.foremanSalary").value(shift.getForemanCalculatedSalary().doubleValue()))
				.andExpect(jsonPath("$.workers", hasSize(2)))
				.andExpect(jsonPath("$.workers[0].attendanceId").value(firstAttendanceId))
				.andExpect(jsonPath("$.workers[0].workerId").isNumber())
				.andExpect(jsonPath("$.workers[0].firstName").value("Bob"))
				.andExpect(jsonPath("$.workers[0].lastName").value("Alpha"))
				.andExpect(jsonPath("$.workers[0].workedMinutes").value(firstAttendance.getWorkedMinutes()))
				.andExpect(jsonPath("$.workers[0].pauseMinutes").value(firstAttendance.getPauseMinutes()))
				.andExpect(jsonPath("$.workers[0].hourlyRate").value(15.25))
				.andExpect(jsonPath("$.workers[0].salary")
						.value(firstAttendance.getCalculatedSalary().doubleValue()))
				.andExpect(jsonPath("$.workers[0].payCalculation.totalAmount")
						.value(firstCalculationTotal.doubleValue()))
				.andExpect(jsonPath("$.workers[0].*", hasSize(9)))
				.andExpect(jsonPath("$.workers[0].passwordHash").doesNotExist())
				.andExpect(jsonPath("$.workers[0].user").doesNotExist())
				.andExpect(jsonPath("$.workers[0].email").doesNotExist())
				.andExpect(jsonPath("$.workers[1].attendanceId").value(secondAttendanceId))
				.andExpect(jsonPath("$.workers[1].firstName").value("Anna"))
				.andExpect(jsonPath("$.workers[1].lastName").value("Zulu"))
				.andExpect(jsonPath("$.workers[1].pauseMinutes").value(secondAttendance.getPauseMinutes()))
				.andExpect(jsonPath("$.workers[1].hourlyRate").value(18.50))
				.andExpect(jsonPath("$.workers[1].salary")
						.value(secondAttendance.getCalculatedSalary().doubleValue()))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.*", hasSize(12)))
				.andExpect(jsonPath("$.workers[?(@.attendanceId == %d)]".formatted(joinedAttendanceId))
						.isEmpty());
		assertThat(joinedAttendance.getCalculatedSalary()).isNull();
	}

	/**
	 * Reads a closed shift summary as ADMIN and expects cross-shift summary access to succeed.
	 */
	@Test
	void adminGetsSummaryForAnyClosedShift() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createClosedShiftWithApprovedAttendance(foremanToken);
		String adminToken = createAdminAndLogin();

		getSummary(adminToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.shiftId").value(shiftId))
				.andExpect(jsonPath("$.status").value("CLOSED"))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.totalWorkers").value(1))
				.andExpect(jsonPath("$.foremanWorkedMinutes").doesNotExist())
				.andExpect(jsonPath("$.foremanPauseMinutes").doesNotExist())
				.andExpect(jsonPath("$.foremanHourlyRate").doesNotExist())
				.andExpect(jsonPath("$.foremanSalary").doesNotExist())
				.andExpect(jsonPath("$.workers[0].payCalculation").doesNotExist())
				.andExpect(jsonPath("$.*", hasSize(8)));
	}

	/**
	 * Uses legacy fallback totals when an otherwise complete historical close has no persisted pay calculation. The
	 * read-only summary path must neither recreate the snapshot nor resolve a newer policy.
	 */
	@Test
	void summaryUsesLegacySalaryFallbackWhenPayCalculationSnapshotIsAbsent() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createClosedShiftWithApprovedAttendance(foremanToken);
		ShiftAttendance attendance = shiftAttendanceRepository
				.findApprovedByShiftSessionIdWithWorkerOrderByWorkerName(shiftId)
				.getFirst();
		jdbcTemplate.update("delete from pay_segments where pay_calculation_id in (select id from pay_calculations where attendance_id = ?)",
				attendance.getId());
		jdbcTemplate.update("delete from pay_calculations where attendance_id = ?", attendance.getId());

		getSummary(foremanToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalSalary").value(attendance.getCalculatedSalary().doubleValue()))
				.andExpect(jsonPath("$.totalBaseAmount").value(attendance.getCalculatedSalary().doubleValue()))
				.andExpect(jsonPath("$.totalPremiumAmount").value(0.00))
				.andExpect(jsonPath("$.workers[0].salary").value(attendance.getCalculatedSalary().doubleValue()))
				.andExpect(jsonPath("$.workers[0].payCalculation").doesNotExist());
		assertThat(jdbcTemplate.queryForObject(
				"select count(*) from pay_calculations where attendance_id = ?", Integer.class, attendance.getId()
		)).isZero();
	}

	/**
	 * Makes a persisted segment rule snapshot malformed and verifies that response consumers receive an explicit
	 * unavailable signal, preserving monetary values without falsely reporting an empty rule list.
	 */
	@Test
	void malformedAppliedRuleSnapshotIsExplicitlyUnavailable() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createClosedShiftWithApprovedAttendance(foremanToken);
		Long segmentId = jdbcTemplate.queryForObject(
				"select id from pay_segments order by id fetch first 1 rows only", Long.class
		);
		jdbcTemplate.update("update pay_segments set applied_rules_snapshot = ? where id = ?", "{bad-json", segmentId);
		BigDecimal persistedCalculationTotal = jdbcTemplate.queryForObject(
				"select total_amount from pay_calculations order by id fetch first 1 rows only", BigDecimal.class
		);

		getSummary(foremanToken, shiftId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.workers[0].payCalculation.snapshotStatus").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.workers[0].payCalculation.segments[0].snapshotStatus").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.workers[0].payCalculation.segments[0].appliedRules").value((Object) null))
				.andExpect(jsonPath("$.workers[0].payCalculation.totalAmount")
						.value(persistedCalculationTotal.doubleValue()));
	}

	/**
	 * Attempts to read a shift summary as WORKER and expects role-based denial.
	 */
	@Test
	void workerCannotGetSummary() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createClosedShiftWithApprovedAttendance(foremanToken);
		String workerToken = registerAndLogin("other.worker@example.com", "WORKER");

		getSummary(workerToken, shiftId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(summaryUrl(shiftId)));
	}

	/**
	 * Attempts to read another foreman's summary and expects ownership enforcement to return 403.
	 */
	@Test
	void nonOwnerForemanCannotGetSummary() throws Exception {
		String ownerToken = registerAndLogin("owner@example.com", "FOREMAN");
		long shiftId = createClosedShiftWithApprovedAttendance(ownerToken);
		String anotherForemanToken = registerAndLogin("another@example.com", "FOREMAN");

		getSummary(anotherForemanToken, shiftId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.error").value("Forbidden"))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(summaryUrl(shiftId)));
	}

	/**
	 * Calls summary without JWT and expects a 401 response.
	 */
	@Test
	void missingTokenCannotGetSummary() throws Exception {
		mockMvc.perform(get(summaryUrl(1)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(summaryUrl(1)));
	}

	/**
	 * Calls summary with an invalid JWT and expects token validation to return 401.
	 */
	@Test
	void invalidTokenCannotGetSummary() throws Exception {
		mockMvc.perform(get(summaryUrl(1))
						.header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.error").value("Unauthorized"))
				.andExpect(jsonPath("$.message").value("Unauthorized"))
				.andExpect(jsonPath("$.path").value(summaryUrl(1)));
	}

	/**
	 * Requests summary for a missing shift and expects the allowed role to receive a 404 response.
	 */
	@Test
	void unknownShiftSummaryReturnsNotFound() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");

		getSummary(foremanToken, 999999)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Shift not found"))
				.andExpect(jsonPath("$.path").value(summaryUrl(999999)));
	}

	/**
	 * Requests summary before close and expects the CLOSED-only summary rule to return a conflict.
	 */
	@Test
	void nonClosedShiftSummaryReturnsConflict() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createShift(foremanToken, "Open summary shift");

		getSummary(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Shift summary is available only for CLOSED shifts"))
				.andExpect(jsonPath("$.path").value(summaryUrl(shiftId)));
	}

	/**
	 * Corrupts persisted salary data for approved attendance and expects summary to fail rather than recalculate.
	 */
	@Test
	void approvedAttendanceWithMissingSalaryDataReturnsConflict() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		long shiftId = createClosedShiftWithApprovedAttendance(foremanToken);
		ShiftAttendance attendance = shiftAttendanceRepository.findAll().stream()
				.filter((candidate) -> candidate.getShiftSession().getId().equals(shiftId))
				.findFirst()
				.orElseThrow();
		attendance.setWorkedMinutes(null);
		shiftAttendanceRepository.saveAndFlush(attendance);

		getSummary(foremanToken, shiftId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Approved attendance has incomplete salary calculation"))
				.andExpect(jsonPath("$.path").value(summaryUrl(shiftId)));
	}

	/**
	 * Omits defaultHourlyRate during shift creation and expects request validation to reject the payload.
	 */
	@Test
	void missingDefaultHourlyRateReturnsBadRequest() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		createShiftWithPayload(accessToken, """
				{
				  "location": "Cologne",
				  "defaultBreakMinutes": 60,
				  "foremanHourlyRate": 25.00
				}
				""")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.error").value("Bad Request"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Omits foremanHourlyRate during shift creation and expects request validation to reject the payload.
	 */
	@Test
	void missingForemanHourlyRateReturnsBadRequest() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		createShiftWithPayload(accessToken, """
				{
				  "location": "Cologne",
				  "defaultBreakMinutes": 60,
				  "defaultHourlyRate": 15.25
				}
				""")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.error").value("Bad Request"))
				.andExpect(jsonPath("$.message").value("foremanHourlyRate: must not be null"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Sends a negative default hourly rate and expects validation to reject salary input before persistence.
	 */
	@Test
	void negativeDefaultHourlyRateReturnsBadRequest() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		createShiftWithPayload(accessToken, validCreateShiftPayload("Negative rate shift", "-0.01"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.error").value("Bad Request"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Sends a default hourly rate with more than two decimal places and expects validation to return 400.
	 */
	@Test
	void defaultHourlyRateWithTooManyDecimalPlacesReturnsBadRequest() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		createShiftWithPayload(accessToken, validCreateShiftPayload("Invalid rate shift", "15.123"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.error").value("Bad Request"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Sends a negative foreman hourly rate and expects validation to reject private salary input before persistence.
	 */
	@Test
	void negativeForemanHourlyRateReturnsBadRequest() throws Exception {
		String accessToken = registerAndLogin("foreman@example.com", "FOREMAN");

		createShiftWithPayload(accessToken, validCreateShiftPayload(
				"Negative foreman rate shift",
				"15.25",
				"-0.01"
		))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.error").value("Bad Request"))
				.andExpect(jsonPath("$.path").value(CREATE_SHIFT_URL));
	}

	/**
	 * Registers a user with the default test name and returns a JWT for authenticated controller requests.
	 *
	 * @param email email address used for registration and login
	 * @param role role sent to the public registration endpoint
	 * @return JWT access token for the created user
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
	 * Registers a named user and logs in with the shared test password.
	 *
	 * @param email email address used for the account
	 * @param role role sent to registration
	 * @param firstName first name stored on the user
	 * @param lastName last name stored on the user
	 * @return JWT access token for the account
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
	 * @return JWT access token for the account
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
	 * @return JWT access token for the account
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
	 * Inserts an ADMIN directly because public registration intentionally disallows ADMIN accounts.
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
		return extractJoinCode(result);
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
		mockMvc.perform(post(JOIN_COMPANY_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "joinCode": "%s"
								}
								""".formatted(company.getJoinCode())))
				.andExpect(status().isOk());
	}

	/**
	 * Logs in an existing test user and extracts the JWT access token from the response body.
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
	 * Builds a valid shift creation request with the default worker and foreman hourly rates used by most tests.
	 *
	 * @param title ignored legacy shift title kept so callers document scenario names
	 * @return JSON request body
	 */
	private String validCreateShiftPayload(String title) {
		return validCreateShiftPayload(title, "15.25", "25.00");
	}

	/**
	 * Builds a shift creation request while allowing tests to vary worker hourly-rate validation input.
	 *
	 * @param title ignored legacy shift title
	 * @param defaultHourlyRate literal JSON number for defaultHourlyRate
	 * @return JSON request body
	 */
	private String validCreateShiftPayload(String title, String defaultHourlyRate) {
		return validCreateShiftPayload(title, defaultHourlyRate, "25.00");
	}

	/**
	 * Builds a shift creation request while allowing tests to vary worker and foreman hourly-rate validation input.
	 *
	 * @param title ignored legacy shift title
	 * @param defaultHourlyRate literal JSON number for defaultHourlyRate
	 * @param foremanHourlyRate literal JSON number for foremanHourlyRate
	 * @return JSON request body
	 */
	private String validCreateShiftPayload(
			String title,
			String defaultHourlyRate,
			String foremanHourlyRate
	) {
		return """
				{
				  "location": "Cologne",
				  "defaultBreakMinutes": 60,
				  "defaultHourlyRate": %s,
				  "foremanHourlyRate": %s
				}
				""".formatted(defaultHourlyRate, foremanHourlyRate);
	}

	/**
	 * Creates a valid shift through the API and extracts its generated id.
	 *
	 * @param accessToken JWT for a FOREMAN
	 * @param title shift title
	 * @return created shift id
	 */
	private long createShift(String accessToken, String title) throws Exception {
		MvcResult result = createShiftWithPayload(accessToken, validCreateShiftPayload(title))
				.andExpect(status().isCreated())
				.andReturn();

		return extractShiftId(result);
	}

	/**
	 * Sends a raw shift creation payload so validation tests can control invalid fields.
	 *
	 * @param accessToken JWT for the caller
	 * @param payload JSON request body
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions createShiftWithPayload(String accessToken, String payload) throws Exception {
		return mockMvc.perform(post(CREATE_SHIFT_URL)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload));
	}

	/**
	 * Creates a shift and starts it, returning an ACTIVE shift id for close and summary setup.
	 *
	 * @param accessToken JWT for a shift manager
	 * @param title shift title
	 * @return active shift id
	 */
	private long createActiveShift(String accessToken, String title) throws Exception {
		long shiftId = createShift(accessToken, title);
		startShift(accessToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(120));
		return shiftId;
	}

	/**
	 * Creates a short ACTIVE shift by adjusting actualStartTime inside the discard threshold.
	 *
	 * @param accessToken JWT for a shift manager
	 * @param title shift title
	 * @return short active shift id
	 */
	private long createShortActiveShift(String accessToken, String title) throws Exception {
		long shiftId = createShift(accessToken, title);
		startShift(accessToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(10));
		return shiftId;
	}

	/**
	 * Builds the shift details URL for the supplied id.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String shiftUrl(long shiftId) {
		return CREATE_SHIFT_URL + "/" + shiftId;
	}

	/**
	 * Builds the start endpoint URL for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String startShiftUrl(long shiftId) {
		return shiftUrl(shiftId) + "/start";
	}

	/**
	 * Sends a start request for a shift as the given caller.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions startShift(String accessToken, long shiftId) throws Exception {
		return mockMvc.perform(post(startShiftUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Builds the cancel endpoint URL for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String cancelShiftUrl(long shiftId) {
		return shiftUrl(shiftId) + "/cancel";
	}

	/**
	 * Builds the discard endpoint URL for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String discardShiftUrl(long shiftId) {
		return shiftUrl(shiftId) + "/discard";
	}

	/**
	 * Sends a cancel request for a shift as the given caller.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions cancelShift(String accessToken, long shiftId) throws Exception {
		return mockMvc.perform(post(cancelShiftUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Sends a discard request for a shift as the given caller.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions discardShift(String accessToken, long shiftId) throws Exception {
		return mockMvc.perform(post(discardShiftUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Builds the personal pause-start endpoint URL for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String myPauseStartUrl(long shiftId) {
		return shiftUrl(shiftId) + "/pauses/me/start";
	}

	/**
	 * Builds the personal pause-end endpoint URL for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String myPauseEndUrl(long shiftId) {
		return shiftUrl(shiftId) + "/pauses/me/end";
	}

	/**
	 * Builds the all-participant pause-start endpoint URL for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String allPauseStartUrl(long shiftId) {
		return shiftUrl(shiftId) + "/pauses/all/start";
	}

	/**
	 * Builds the all-participant pause-end endpoint URL for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String allPauseEndUrl(long shiftId) {
		return shiftUrl(shiftId) + "/pauses/all/end";
	}

	/**
	 * Sends a personal pause-start request for a shift as the given caller.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions startMyPause(String accessToken, long shiftId) throws Exception {
		return mockMvc.perform(post(myPauseStartUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Sends a personal pause-end request for a shift as the given caller.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions endMyPause(String accessToken, long shiftId) throws Exception {
		return mockMvc.perform(post(myPauseEndUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Sends an all-participant pause-start request for a shift as the given caller.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions startAllPause(String accessToken, long shiftId) throws Exception {
		return mockMvc.perform(post(allPauseStartUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Sends an all-participant pause-end request for a shift as the given caller.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions endAllPause(String accessToken, long shiftId) throws Exception {
		return mockMvc.perform(post(allPauseEndUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Builds the close endpoint URL for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String closeShiftUrl(long shiftId) {
		return shiftUrl(shiftId) + "/close";
	}

	/**
	 * Sends a close request for a shift as the given caller.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions closeShift(String accessToken, long shiftId) throws Exception {
		return mockMvc.perform(post(closeShiftUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Sends a close request with an explicit JSON body.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @param body JSON close request body
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions closeShift(String accessToken, long shiftId, String body) throws Exception {
		return mockMvc.perform(post(closeShiftUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body));
	}

	private long activePauseCount(long shiftId) {
		return shiftPauseIntervalsFor(shiftId).stream()
				.filter((pauseInterval) -> pauseInterval.getEndedAt() == null)
				.count();
	}

	private List<ShiftPauseInterval> shiftPauseIntervalsFor(long shiftId) {
		return shiftPauseIntervalRepository.findAll().stream()
				.filter((pauseInterval) -> pauseInterval.getShiftSession().getId().equals(shiftId))
				.toList();
	}

	/**
	 * Creates, approves, starts, adjusts start time, and closes a shift for summary tests.
	 *
	 * @param foremanToken JWT for the owning foreman
	 * @return closed shift id with one approved attendance row
	 */
	private long createClosedShiftWithApprovedAttendance(String foremanToken) throws Exception {
		long shiftId = createShift(foremanToken, "Closed summary shift");
		String workerToken = registerAndLogin("summary.worker." + shiftId + "@example.com", "WORKER");
		long attendanceId = joinAndGetAttendanceId(workerToken, shiftId);
		approveAttendance(foremanToken, shiftId, attendanceId, "{}").andExpect(status().isOk());
		startShift(foremanToken, shiftId).andExpect(status().isOk());
		setActualStartTime(shiftId, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(180));
		closeShift(foremanToken, shiftId).andExpect(status().isOk());
		return shiftId;
	}

	/**
	 * Uses a shift's generated join code to create worker attendance and extract the attendance id.
	 *
	 * @param accessToken worker JWT
	 * @param shiftId shift to join
	 * @return created attendance id
	 */
	private long joinAndGetAttendanceId(String accessToken, long shiftId) throws Exception {
		String joinCode = shiftSessionRepository.findById(shiftId).orElseThrow().getJoinCode();
		MvcResult result = joinShift(accessToken, joinCode)
				.andExpect(status().isOk())
				.andReturn();
		Matcher matcher = ATTENDANCE_ID_PATTERN.matcher(result.getResponse().getContentAsString());
		assertThat(matcher.find()).isTrue();
		return Long.parseLong(matcher.group(1));
	}

	/**
	 * Sends a join-shift request for the target shift as the supplied worker.
	 *
	 * @param accessToken worker JWT
	 * @param shiftId shift to join
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions joinShift(String accessToken, long shiftId) throws Exception {
		String joinCode = shiftSessionRepository.findById(shiftId).orElseThrow().getJoinCode();
		return joinShift(accessToken, joinCode);
	}

	/**
	 * Sends a join-shift request with an explicit join code.
	 *
	 * @param accessToken worker JWT
	 * @param joinCode join code to submit
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions joinShift(String accessToken, String joinCode) throws Exception {
		return mockMvc.perform(post(JOIN_SHIFT_URL)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{
						  "joinCode": "%s"
						}
						""".formatted(joinCode)));
	}

	/**
	 * Sends an attendance approval request with a caller-selected body.
	 *
	 * @param accessToken JWT for a FOREMAN or ADMIN
	 * @param shiftId shift id from the URL
	 * @param attendanceId attendance id from the URL
	 * @param payload approval JSON body
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions approveAttendance(
			String accessToken,
			long shiftId,
			long attendanceId,
			String payload
	) throws Exception {
		return mockMvc.perform(post(shiftUrl(shiftId) + "/attendance/" + attendanceId + "/approve")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload));
	}

	/**
	 * Reads a shift summary as the supplied caller.
	 *
	 * @param accessToken JWT for the caller
	 * @param shiftId target shift id
	 * @return MockMvc result actions for assertions
	 */
	private ResultActions getSummary(String accessToken, long shiftId) throws Exception {
		return mockMvc.perform(get(summaryUrl(shiftId))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
	}

	/**
	 * Moves actualStartTime backward to make salary tests deterministic without waiting in real time.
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
	 * Overrides an attendance static break to isolate salary duration assertions.
	 *
	 * @param attendanceId attendance row to update
	 * @param breakMinutes break minutes to persist
	 */
	private void setAttendanceBreakMinutes(long attendanceId, int breakMinutes) {
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		attendance.setBreakMinutes(breakMinutes);
		shiftAttendanceRepository.saveAndFlush(attendance);
	}

	/**
	 * Overrides payableStartTime so close-time payroll tests can use deterministic late-worker windows.
	 *
	 * @param attendanceId attendance row to update
	 * @param payableStartTime effective worker payable start to persist
	 */
	private void setPayableStartTime(long attendanceId, OffsetDateTime payableStartTime) {
		ShiftAttendance attendance = shiftAttendanceRepository.findById(attendanceId).orElseThrow();
		attendance.setPayableStartTime(payableStartTime);
		shiftAttendanceRepository.saveAndFlush(attendance);
	}

	/**
	 * Mirrors the production worked-minute formula so controller tests can assert persisted salary output.
	 *
	 * @param shift closed shift entity
	 * @param attendance attendance row with break minutes
	 * @return expected worked minutes
	 */
	private int expectedWorkedMinutes(ShiftSession shift, ShiftAttendance attendance) {
		long durationMinutes = Duration.between(shift.getActualStartTime(), shift.getActualEndTime()).toMinutes();
		return Math.toIntExact(Math.max(0, durationMinutes - attendance.getBreakMinutes()));
	}

	/**
	 * Mirrors the private foreman worked-minute formula used on close.
	 *
	 * @param shift closed shift entity
	 * @return expected foreman worked minutes
	 */
	private int expectedForemanWorkedMinutes(ShiftSession shift) {
		long durationMinutes = Duration.between(shift.getActualStartTime(), shift.getActualEndTime()).toMinutes();
		return Math.toIntExact(Math.max(0, durationMinutes - shift.getDefaultBreakMinutes()));
	}

	/**
	 * Mirrors salary rounding used by the service for expected values in close tests.
	 *
	 * @param workedMinutes expected worked minutes
	 * @param hourlyRate attendance hourly rate
	 * @return expected salary rounded to scale two
	 */
	private BigDecimal expectedSalary(int workedMinutes, BigDecimal hourlyRate) {
		return hourlyRate.multiply(BigDecimal.valueOf(workedMinutes))
				.divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
	}

	/**
	 * Builds the summary endpoint URL for a shift.
	 *
	 * @param shiftId shift id
	 * @return endpoint path
	 */
	private String summaryUrl(long shiftId) {
		return shiftUrl(shiftId) + "/summary";
	}

	/**
	 * Extracts the generated join code from a create-shift response.
	 *
	 * @param result MockMvc result containing a create response
	 * @return join code
	 */
	private String extractJoinCode(MvcResult result) throws Exception {
		Matcher matcher = JOIN_CODE_PATTERN.matcher(result.getResponse().getContentAsString());
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	/**
	 * Extracts the shift id from a create-shift response.
	 *
	 * @param result MockMvc result containing a create response
	 * @return created shift id
	 */
	private long extractShiftId(MvcResult result) throws Exception {
		Matcher matcher = SHIFT_ID_PATTERN.matcher(result.getResponse().getContentAsString());
		assertThat(matcher.find()).isTrue();
		return Long.parseLong(matcher.group(1));
	}
}
