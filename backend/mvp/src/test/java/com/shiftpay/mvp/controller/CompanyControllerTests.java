package com.shiftpay.mvp.controller;

import com.shiftpay.mvp.TestDataCleaner;
import com.shiftpay.mvp.entity.Company;
import com.shiftpay.mvp.entity.Role;
import com.shiftpay.mvp.entity.User;
import com.shiftpay.mvp.repository.CompanyRepository;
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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller integration tests for company onboarding endpoints.
 *
 * <p>The class covers foreman company creation, worker company join, one-company MVP rules, unknown code handling,
 * current-user company DTOs, and role restrictions.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class CompanyControllerTests {

	private static final String REGISTER_URL = "/api/v1/auth/register";
	private static final String LOGIN_URL = "/api/v1/auth/login";
	private static final String CREATE_COMPANY_URL = "/api/v1/companies";
	private static final String JOIN_COMPANY_URL = "/api/v1/companies/join";
	private static final String COMPANY_SETTINGS_URL = "/api/v1/me/company";
	private static final String CURRENT_USER_URL = "/api/v1/users/me";
	private static final Pattern ACCESS_TOKEN_PATTERN = Pattern.compile("\"accessToken\":\"([^\"]+)\"");
	private static final Pattern JOIN_CODE_PATTERN = Pattern.compile("\"joinCode\":\"([^\"]+)\"");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private CompanyRepository companyRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	/**
	 * Clears persisted data before each company onboarding scenario.
	 */
	@BeforeEach
	void setUp() {
		TestDataCleaner.clean(jdbcTemplate);
	}

	/**
	 * Creates a company as FOREMAN and expects a generated join code plus user assignment.
	 */
	@Test
	void foremanCreatesCompanyAndGetsJoinCode() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");

		MvcResult result = createCompany(foremanToken, "Acme Construction")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").isNumber())
				.andExpect(jsonPath("$.name").value("Acme Construction"))
				.andExpect(jsonPath("$.joinCode").value(matchesPattern("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}")))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.defaultWorkerHourlyRate").value(nullValue()))
				.andExpect(jsonPath("$.defaultForemanHourlyRate").value(nullValue()))
				.andExpect(jsonPath("$.timeZone").value("Europe/Berlin"))
				.andExpect(jsonPath("$.*", hasSize(7)))
				.andReturn();

		String joinCode = extractJoinCode(result);
		User foreman = userRepository.findWithCompanyByEmail("foreman@example.com").orElseThrow();
		assertThat(foreman.getCompany()).isNotNull();
		assertThat(foreman.getCompany().getName()).isEqualTo("Acme Construction");
		assertThat(foreman.getCompany().getJoinCode()).isEqualTo(joinCode);
	}

	/**
	 * Accepts explicit IANA timezone ids and persists them as the company timezone.
	 */
	@Test
	void foremanCreatesCompanyWithValidIanaTimezone() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");

		createCompany(foremanToken, "Acme Construction", "America/New_York")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.timeZone").value("America/New_York"));

		Company company = companyRepository.findAll().getFirst();
		assertThat(company.getTimeZone()).isEqualTo("America/New_York");
	}

	/**
	 * Rejects fixed-offset and GMT-style ids that Java can parse but are not IANA zone ids.
	 */
	@Test
	void foremanCompanyTimezoneRejectsNonIanaZoneIds() throws Exception {
		String offsetForemanToken = registerAndLogin("offset.foreman@example.com", "FOREMAN");
		createCompany(offsetForemanToken, "Offset Company", "+02:00")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("timeZone: must be a valid IANA timezone id"));

		String zForemanToken = registerAndLogin("z.foreman@example.com", "FOREMAN");
		createCompany(zForemanToken, "Z Company", "Z")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("timeZone: must be a valid IANA timezone id"));

		String gmtOffsetForemanToken = registerAndLogin("gmt.foreman@example.com", "FOREMAN");
		createCompany(gmtOffsetForemanToken, "GMT Offset Company", "GMT+02:00")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("timeZone: must be a valid IANA timezone id"));
	}

	/**
	 * Attempts a second company creation for the same foreman and expects 409.
	 */
	@Test
	void foremanCannotCreateSecondCompany() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		createCompany(foremanToken, "Acme Construction").andExpect(status().isCreated());

		createCompany(foremanToken, "Second Company")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Foreman already has a company"))
				.andExpect(jsonPath("$.path").value(CREATE_COMPANY_URL));
	}

	/**
	 * Joins a worker to a company by normalized join code and expects user assignment.
	 */
	@Test
	void workerJoinsCompanyByCode() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		String joinCode = extractJoinCode(createCompany(foremanToken, "Acme Construction").andReturn());
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinCompany(workerToken, "  " + joinCode.toLowerCase() + "  ")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").isNumber())
				.andExpect(jsonPath("$.name").value("Acme Construction"))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.timeZone").value("Europe/Berlin"))
				.andExpect(jsonPath("$.joinCode").doesNotExist())
				.andExpect(jsonPath("$.*", hasSize(4)));

		User worker = userRepository.findWithCompanyByEmail("worker@example.com").orElseThrow();
		assertThat(worker.getCompany()).isNotNull();
		assertThat(worker.getCompany().getJoinCode()).isEqualTo(joinCode);
	}

	/**
	 * Attempts a second company join for the same worker and expects 409.
	 */
	@Test
	void workerCannotJoinSecondCompany() throws Exception {
		String firstForemanToken = registerAndLogin("first.foreman@example.com", "FOREMAN");
		String firstJoinCode = extractJoinCode(createCompany(firstForemanToken, "First Company").andReturn());
		String secondForemanToken = registerAndLogin("second.foreman@example.com", "FOREMAN");
		String secondJoinCode = extractJoinCode(createCompany(secondForemanToken, "Second Company").andReturn());
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		joinCompany(workerToken, firstJoinCode).andExpect(status().isOk());

		joinCompany(workerToken, secondJoinCode)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.error").value("Conflict"))
				.andExpect(jsonPath("$.message").value("Worker already belongs to a company"))
				.andExpect(jsonPath("$.path").value(JOIN_COMPANY_URL));
	}

	/**
	 * Uses an unknown company code and expects 404.
	 */
	@Test
	void unknownCompanyCodeReturnsNotFound() throws Exception {
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinCompany(workerToken, "UNKNOWN")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.error").value("Not Found"))
				.andExpect(jsonPath("$.message").value("Company not found"))
				.andExpect(jsonPath("$.path").value(JOIN_COMPANY_URL));
	}

	/**
	 * Reads current user before and after assignment and expects company summary fields for mobile.
	 */
	@Test
	void currentUserIncludesCompanyInfoAfterAssignment() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");

		mockMvc.perform(get(CURRENT_USER_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.company").value(nullValue()));

		String joinCode = extractJoinCode(createCompany(foremanToken, "Acme Construction").andReturn());
		mockMvc.perform(get(CURRENT_USER_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.company.id").isNumber())
				.andExpect(jsonPath("$.company.name").value("Acme Construction"))
				.andExpect(jsonPath("$.company.joinCode").value(joinCode))
				.andExpect(jsonPath("$.company.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.company.defaultWorkerHourlyRate").doesNotExist())
				.andExpect(jsonPath("$.company.defaultForemanHourlyRate").doesNotExist())
				.andExpect(jsonPath("$.company.timeZone").value("Europe/Berlin"));

		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		joinCompany(workerToken, joinCode).andExpect(status().isOk());
		mockMvc.perform(get(CURRENT_USER_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + workerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.company.id").isNumber())
				.andExpect(jsonPath("$.company.name").value("Acme Construction"))
				.andExpect(jsonPath("$.company.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.company.defaultWorkerHourlyRate").doesNotExist())
				.andExpect(jsonPath("$.company.defaultForemanHourlyRate").doesNotExist())
				.andExpect(jsonPath("$.company.timeZone").value("Europe/Berlin"))
				.andExpect(jsonPath("$.company.joinCode").doesNotExist());
	}

	/**
	 * Verifies role restrictions for company onboarding endpoints.
	 */
	@Test
	void roleRestrictionsForCompanyEndpoints() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		String joinCode = extractJoinCode(createCompany(foremanToken, "Acme Construction").andReturn());
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		String adminToken = createAdminAndLogin();

		createCompany(workerToken, "Worker Company")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(CREATE_COMPANY_URL));

		createCompany(adminToken, "Admin Company")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(CREATE_COMPANY_URL));

		joinCompany(foremanToken, joinCode)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(JOIN_COMPANY_URL));

		joinCompany(adminToken, joinCode)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("Forbidden"))
				.andExpect(jsonPath("$.path").value(JOIN_COMPANY_URL));
	}

	/**
	 * Company Settings exposes mutable defaults only to the owning FOREMAN and preserves read-only company fields.
	 */
	@Test
	void foremanCanReadAndReplaceCompanySettingsWithoutChangingJoinCodeOrTimeZone() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		MvcResult created = mockMvc.perform(post(CREATE_COMPANY_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "name": "Acme Construction",
								  "currencyLabel": "  EUR  ",
								  "defaultWorkerHourlyRate": 20.00,
								  "defaultForemanHourlyRate": 30.00,
								  "timeZone": "America/New_York"
								}
								"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.defaultWorkerHourlyRate").value(20.00))
				.andExpect(jsonPath("$.defaultForemanHourlyRate").value(30.00))
				.andReturn();
		String joinCode = extractJoinCode(created);

		mockMvc.perform(get(COMPANY_SETTINGS_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("Acme Construction"))
				.andExpect(jsonPath("$.joinCode").value(joinCode))
				.andExpect(jsonPath("$.currencyLabel").value("EUR"))
				.andExpect(jsonPath("$.defaultWorkerHourlyRate").value(20.00))
				.andExpect(jsonPath("$.defaultForemanHourlyRate").value(30.00))
				.andExpect(jsonPath("$.timeZone").value("America/New_York"));

		mockMvc.perform(put(COMPANY_SETTINGS_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "name": "Acme Construction GmbH",
								  "currencyLabel": "\u00A0грн\u2009",
								  "defaultWorkerHourlyRate": null,
								  "defaultForemanHourlyRate": 0
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("Acme Construction GmbH"))
				.andExpect(jsonPath("$.joinCode").value(joinCode))
				.andExpect(jsonPath("$.currencyLabel").value("грн"))
				.andExpect(jsonPath("$.defaultWorkerHourlyRate").value(nullValue()))
				.andExpect(jsonPath("$.defaultForemanHourlyRate").value(0))
				.andExpect(jsonPath("$.timeZone").value("America/New_York"));
	}

	/**
	 * The endpoint rejects non-FOREMAN principals and applies the exact server-side label validation.
	 */
	@Test
	void companySettingsAreForemanOnlyAndRejectBoundaryWhitespaceOnlyLabels() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		createCompany(foremanToken, "Acme Construction").andExpect(status().isCreated());
		String workerToken = registerAndLogin("worker@example.com", "WORKER");
		String adminToken = createAdminAndLogin();

		for (String accessToken : new String[]{workerToken, adminToken}) {
			mockMvc.perform(get(COMPANY_SETTINGS_URL)
							.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
					.andExpect(status().isForbidden());
			mockMvc.perform(put(COMPANY_SETTINGS_URL)
							.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"name\":\"No access\",\"currencyLabel\":\"EUR\"}"))
					.andExpect(status().isForbidden());
		}

		mockMvc.perform(put(COMPANY_SETTINGS_URL)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + foremanToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"Acme Construction\",\"currencyLabel\":\"\\u00A0\\u2009\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("currencyLabel: must not be blank"));
	}

	/**
	 * Migrated company labels remain an explicit nullable compact response field rather than being inferred on join.
	 */
	@Test
	void companyJoinSerializesLegacyNullCurrencyLabel() throws Exception {
		String foremanToken = registerAndLogin("foreman@example.com", "FOREMAN");
		String joinCode = extractJoinCode(createCompany(foremanToken, "Acme Construction").andReturn());
		Company company = companyRepository.findAll().getFirst();
		company.setCurrencyLabel(null);
		companyRepository.saveAndFlush(company);
		String workerToken = registerAndLogin("worker@example.com", "WORKER");

		joinCompany(workerToken, joinCode)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.currencyLabel").value(nullValue()));
	}

	/**
	 * Registers a user and returns a JWT.
	 *
	 * @param email email address used for registration and login
	 * @param role role sent to public registration
	 * @return JWT access token
	 */
	private String registerAndLogin(String email, String role) throws Exception {
		mockMvc.perform(post(REGISTER_URL)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "email": "%s",
								  "password": "password123",
								  "firstName": "Test",
								  "lastName": "User",
								  "role": "%s"
								}
								""".formatted(email, role)))
				.andExpect(status().isCreated());
		TestDataCleaner.verifyRegisteredUser(jdbcTemplate, email);

		return login(email);
	}

	/**
	 * Inserts an ADMIN directly because public registration rejects ADMIN accounts.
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
	 * Sends the create company request.
	 *
	 * @param accessToken JWT for the caller
	 * @param companyName company name
	 * @return MockMvc result actions
	 */
	private org.springframework.test.web.servlet.ResultActions createCompany(
			String accessToken,
			String companyName
	) throws Exception {
		return createCompany(accessToken, companyName, null);
	}

	/**
	 * Sends the create company request with an optional timezone.
	 *
	 * @param accessToken JWT for the caller
	 * @param companyName company name
	 * @param timeZone optional timezone id
	 * @return MockMvc result actions
	 */
	private org.springframework.test.web.servlet.ResultActions createCompany(
			String accessToken,
			String companyName,
			String timeZone
	) throws Exception {
		String timezoneJson = timeZone == null ? "" : """
				,
						  "timeZone": "%s"
				""".formatted(timeZone);
		return mockMvc.perform(post(CREATE_COMPANY_URL)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{
						  "name": "%s",
						  "currencyLabel": "EUR"%s
						}
						""".formatted(companyName, timezoneJson)));
	}

	/**
	 * Sends the join company request.
	 *
	 * @param accessToken JWT for the caller
	 * @param joinCode company join code
	 * @return MockMvc result actions
	 */
	private org.springframework.test.web.servlet.ResultActions joinCompany(
			String accessToken,
			String joinCode
	) throws Exception {
		return mockMvc.perform(post(JOIN_COMPANY_URL)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{
						  "joinCode": "%s"
						}
						""".formatted(joinCode)));
	}

	/**
	 * Logs in an existing user and extracts the access token.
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
	 * Extracts a company join code from a JSON response.
	 *
	 * @param result MockMvc result containing joinCode
	 * @return join code
	 */
	private String extractJoinCode(MvcResult result) throws Exception {
		Matcher matcher = JOIN_CODE_PATTERN.matcher(result.getResponse().getContentAsString());
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}
}
