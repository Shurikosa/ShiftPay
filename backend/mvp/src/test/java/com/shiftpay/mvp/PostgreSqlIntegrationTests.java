package com.shiftpay.mvp;

import com.shiftpay.mvp.dto.ConfirmMyEmailChangeRequest;
import com.shiftpay.mvp.dto.PayPolicyUpdateRequest;
import com.shiftpay.mvp.dto.ConfirmPasswordResetRequest;
import com.shiftpay.mvp.dto.RequestPasswordResetResponse;
import com.shiftpay.mvp.dto.RegisterRequest;
import com.shiftpay.mvp.dto.UserResponse;
import com.shiftpay.mvp.dto.UpdateMyPasswordRequest;
import com.shiftpay.mvp.dto.StartMyEmailChangeRequest;
import com.shiftpay.mvp.entity.CredentialSecurityEvent;
import com.shiftpay.mvp.entity.CredentialSecurityEventType;
import com.shiftpay.mvp.entity.AttendanceStatus;
import com.shiftpay.mvp.entity.Company;
import com.shiftpay.mvp.entity.PayPolicyStackingStrategy;
import com.shiftpay.mvp.entity.PaymentStatus;
import com.shiftpay.mvp.entity.PendingEmailChange;
import com.shiftpay.mvp.entity.Role;
import com.shiftpay.mvp.entity.ShiftAttendance;
import com.shiftpay.mvp.entity.ShiftSession;
import com.shiftpay.mvp.entity.ShiftStatus;
import com.shiftpay.mvp.entity.User;
import com.shiftpay.mvp.exception.ApiErrorException;
import com.shiftpay.mvp.repository.CredentialSecurityEventRepository;
import com.shiftpay.mvp.repository.CompanyRepository;
import com.shiftpay.mvp.repository.EmailIdentityLockRepository;
import com.shiftpay.mvp.repository.PendingEmailChangeRepository;
import com.shiftpay.mvp.repository.ShiftAttendanceRepository;
import com.shiftpay.mvp.repository.ShiftSessionRepository;
import com.shiftpay.mvp.repository.UserRepository;
import com.shiftpay.mvp.security.AuthenticatedUserPrincipal;
import com.shiftpay.mvp.security.JwtService;
import com.shiftpay.mvp.service.EmailChangeDelivery;
import com.shiftpay.mvp.service.RegistrationEmailDelivery;
import com.shiftpay.mvp.service.RegistrationEmailVerificationService;
import com.shiftpay.mvp.service.AuthService;
import com.shiftpay.mvp.service.EmailChangeService;
import com.shiftpay.mvp.service.EmailIdentityLockInitializer;
import com.shiftpay.mvp.service.PasswordResetDelivery;
import com.shiftpay.mvp.service.PasswordResetService;
import com.shiftpay.mvp.service.PayPolicyService;
import com.shiftpay.mvp.service.UserService;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.time.DayOfWeek;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgreSqlIntegrationTests.DeliveryConfiguration.class, WeeklySummaryClock.Configuration.class})
class PostgreSqlIntegrationTests {
	private static final OffsetDateTime HISTORY_JOINED_AT = OffsetDateTime.of(
			2026, 10, 1, 10, 0, 0, 0, ZoneOffset.UTC);

	@Container
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
			.withDatabaseName("shiftpay_gate")
			.withUsername("shiftpay")
			.withPassword("shiftpay");

	@DynamicPropertySource
	static void postgresProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
		registry.add("spring.flyway.user", POSTGRES::getUsername);
		registry.add("spring.flyway.password", POSTGRES::getPassword);
	}

	@Autowired JdbcTemplate jdbcTemplate;
	@Autowired MockMvc mockMvc;
	@Autowired CompanyRepository companyRepository;
	@Autowired JwtService jwtService;
	@Autowired UserRepository userRepository;
	@Autowired ShiftAttendanceRepository shiftAttendanceRepository;
	@Autowired ShiftSessionRepository shiftSessionRepository;
	@Autowired PendingEmailChangeRepository pendingRepository;
	@Autowired CredentialSecurityEventRepository eventRepository;
	@Autowired EmailIdentityLockRepository identityLockRepository;
	@Autowired EmailIdentityLockInitializer identityLockInitializer;
	@Autowired EmailChangeService emailChangeService;
	@Autowired PasswordEncoder passwordEncoder;
	@Autowired PlatformTransactionManager transactionManager;
	@Autowired CapturingDelivery delivery;
	@Autowired CapturingRegistrationDelivery registrationDelivery;
	@Autowired CapturingPasswordResetDelivery resetDelivery;
	@Autowired PasswordResetService passwordResetService;
	@Autowired AuthService authService;
	@Autowired RegistrationEmailVerificationService registrationEmailVerificationService;
	@Autowired UserService userService;
	@Autowired WeeklySummaryClock summaryClock;
	@Autowired PayPolicyService payPolicies;

	@BeforeEach
	void cleanApplicationSchema() {
		summaryClock.set(null);
		TestDataCleaner.clean(jdbcTemplate);
		delivery.accept.set(true);
		delivery.acceptedDeliveries.set(0);
		delivery.deliveredCodes.clear();
		resetDelivery.deliveredCodes.clear();
		resetDelivery.release = null;
		registrationDelivery.deliveredCodes.clear();
		registrationDelivery.deliveryCounts.clear();
	}

	@Test
	void weeklySummaryReadsOneSnapshotAcrossConcurrentPolicyAndPaymentChanges() throws Exception {
		Company company = createCompany("Weekly", "WEEKLY");
		User worker = createUser("weekly.worker@example.com", Role.WORKER, company);
		User foreman = createUser("weekly.foreman@example.com", Role.FOREMAN, company);
		payPolicies.initializeDefaultPolicy(company, foreman);
		ShiftSession shift = createHistoryShift(1, company, foreman);
		shift.setStatus(ShiftStatus.CLOSED);
		shift.setActualEndTime(OffsetDateTime.parse("2026-12-29T12:00:00Z"));
		shiftSessionRepository.saveAndFlush(shift);
		ShiftAttendance row = createHistoryAttendance(shift, worker, HISTORY_JOINED_AT);
		row.setStatus(AttendanceStatus.APPROVED);
		row.setWorkedMinutes(467);
		row.setCalculatedSalary(new BigDecimal("116.75"));
		shiftAttendanceRepository.saveAndFlush(row);
		String token = "Bearer " + jwtService.generateAccessToken(worker);
		summaryClock.set(Instant.parse("2026-12-30T12:00:00Z"));

		// Commit on a separate connection after policy selection and before the attendance query.
		try (ExecutorService writer = Executors.newSingleThreadExecutor()) {
			summaryClock.onNextRead(() -> {
				Future<?> committed = writer.submit(() -> new TransactionTemplate(transactionManager)
						.executeWithoutResult(status -> {
							payPolicies.updateMyPayPolicy(
									new PayPolicyUpdateRequest(DayOfWeek.SUNDAY, PayPolicyStackingStrategy.ADD, List.of()),
									new AuthenticatedUserPrincipal(foreman.getId(), foreman.getEmail(), foreman.getRole()));
							row.setPaymentStatus(PaymentStatus.PAID);
							shiftAttendanceRepository.saveAndFlush(row);
						}));
				try {
					committed.get(10, TimeUnit.SECONDS);
				}
				catch (Exception exception) {
					throw new AssertionError("Concurrent writer did not commit", exception);
				}
			});
			mockMvc.perform(get("/api/v1/me/weekly-summary").header(HttpHeaders.AUTHORIZATION, token))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.weekStart").value("2026-12-27T23:00:00Z"))
					.andExpect(jsonPath("$.workedMinutes").value(467))
					.andExpect(jsonPath("$.amounts[0].unpaid").value(116.75));
		}
		mockMvc.perform(get("/api/v1/me/weekly-summary").header(HttpHeaders.AUTHORIZATION, token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.weekStart").value("2026-12-26T23:00:00Z"))
				.andExpect(jsonPath("$.amounts[0].earnings").value(116.75))
				.andExpect(jsonPath("$.amounts[0].unpaid").value(0));
	}

	@Test
	void firstHistoryPagesBindNullCursorOnPostgreSql() {
		User worker = createUser("first-page-repro@example.com");
		assertThat(shiftAttendanceRepository.findMyHistoryPageByWorkerId(
				worker.getId(), false, null, null, PageRequest.of(0, 6))).isEmpty();
		assertThat(shiftSessionRepository.findManagedShiftsPageByCreatedById(
				worker.getId(), false, null, null, PageRequest.of(0, 6))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = {5, 20})
	void personalAndManagedEndpointsTraversePostgreSqlPagesWithoutGaps(int limit) throws Exception {
		Company company = createCompany("Page Co", "PAGECO");
		Company otherCompany = createCompany("Other Co", "OTHERCO");
		User worker = createUser("page.worker@example.com", Role.WORKER, company);
		User foreman = createUser("page.foreman@example.com", Role.FOREMAN, company);
		User anotherWorker = createUser("another.worker@example.com", Role.WORKER, company);
		User anotherForeman = createUser("another.foreman@example.com", Role.FOREMAN, company);
		User foreignWorker = createUser("foreign.worker@example.com", Role.WORKER, otherCompany);
		User foreignForeman = createUser("foreign.foreman@example.com", Role.FOREMAN, otherCompany);

		List<Long> shiftIds = new ArrayList<>();
		List<Long> attendanceIds = new ArrayList<>();
		for (int index = 1; index <= 23; index++) {
			ShiftSession shift = createHistoryShift(index, company, foreman);
			shiftIds.add(shift.getId());
			attendanceIds.add(createHistoryAttendance(shift, worker, HISTORY_JOINED_AT).getId());
		}
		ShiftSession sameCompanyOtherOwner = createHistoryShift(24, company, anotherForeman);
		createHistoryAttendance(sameCompanyOtherOwner, anotherWorker, HISTORY_JOINED_AT);
		ShiftSession foreignShift = createHistoryShift(25, otherCompany, foreignForeman);
		createHistoryAttendance(foreignShift, foreignWorker, HISTORY_JOINED_AT);
		jdbcTemplate.update("update shift_sessions set created_at = ?",
				Timestamp.from(HISTORY_JOINED_AT.toInstant()));
		Collections.reverse(shiftIds);
		Collections.reverse(attendanceIds);

		String workerToken = jwtService.generateAccessToken(worker);
		String foremanToken = jwtService.generateAccessToken(foreman);
		JsonNode firstPersonal = getHistoryPage("/api/v1/me/shifts/page", limit, null, workerToken);
		JsonNode firstManaged = getHistoryPage("/api/v1/me/managed-shifts/page", limit, null, foremanToken);
		assertThat(ids(firstPersonal, "attendanceId")).isEqualTo(attendanceIds.subList(0, limit));
		assertThat(ids(firstManaged, "id")).isEqualTo(shiftIds.subList(0, limit));
		assertThat(firstPersonal.path("hasMore").asBoolean()).isTrue();
		assertThat(firstManaged.path("hasMore").asBoolean()).isTrue();

		// An insertion after the first page must not displace or reappear in older pages.
		ShiftSession newer = createHistoryShift(26, company, foreman);
		ShiftAttendance newerAttendance = createHistoryAttendance(newer, worker, HISTORY_JOINED_AT.plusDays(1));
		assertThat(newer.getId()).isNotIn(shiftIds);
		assertThat(newerAttendance.getId()).isNotIn(attendanceIds);

		assertTraversal("/api/v1/me/shifts/page", limit, workerToken,
				firstPersonal, "attendanceId", attendanceIds);
		assertTraversal("/api/v1/me/managed-shifts/page", limit, foremanToken,
				firstManaged, "id", shiftIds);

		assertThat(ids(getHistoryPage("/api/v1/me/shifts/page", 5, null,
				jwtService.generateAccessToken(anotherWorker)), "attendanceId")).hasSize(1);
		assertThat(ids(getHistoryPage("/api/v1/me/managed-shifts/page", 5, null,
				jwtService.generateAccessToken(anotherForeman)), "id"))
				.containsExactly(sameCompanyOtherOwner.getId());
		assertThat(ids(getHistoryPage("/api/v1/me/managed-shifts/page", 5, null,
				jwtService.generateAccessToken(foreignForeman)), "id"))
				.containsExactly(foreignShift.getId());
		mockMvc.perform(get("/api/v1/me/managed-shifts/page")
					.param("limit", Integer.toString(limit))
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + workerToken))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/me/shifts/page").param("limit", Integer.toString(limit)))
				.andExpect(status().isUnauthorized());
	}

	private void assertTraversal(
			String path, int limit, String token, JsonNode firstPage,
			String idField, List<Long> expectedIds
	) throws Exception {
		List<Long> visited = new ArrayList<>(ids(firstPage, idField));
		JsonNode page = firstPage;
		while (page.path("hasMore").asBoolean()) {
			String cursor = page.path("nextCursor").asString();
			assertThat(cursor).isNotBlank();
			page = getHistoryPage(path, limit, cursor, token);
			assertThat(ids(page, idField)).hasSizeLessThanOrEqualTo(limit);
			visited.addAll(ids(page, idField));
		}
		assertThat(page.path("nextCursor").isNull()).isTrue();
		assertThat(page.path("hasMore").asBoolean()).isFalse();
		assertThat(new HashSet<>(visited)).hasSize(visited.size());
		assertThat(visited).isEqualTo(expectedIds);
	}

	private JsonNode getHistoryPage(String path, int limit, String cursor, String token) throws Exception {
		var request = get(path).param("limit", Integer.toString(limit))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		if (cursor != null) {
			request.param("cursor", cursor);
		}
		var result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();
		return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
	}

	private List<Long> ids(JsonNode page, String field) {
		List<Long> result = new ArrayList<>();
		for (JsonNode item : page.path("items")) {
			result.add(item.path(field).asLong());
		}
		return result;
	}

	private Company createCompany(String name, String joinCode) {
		Company company = new Company();
		company.setName(name);
		company.setJoinCode(joinCode);
		company.setTimeZone("Europe/Berlin");
		company.setCurrencyLabel("EUR");
		company.setDefaultWorkerHourlyRate(new BigDecimal("20.00"));
		company.setDefaultForemanHourlyRate(new BigDecimal("30.00"));
		return companyRepository.saveAndFlush(company);
	}

	private User createUser(String email, Role role, Company company) {
		User user = new User();
		user.setEmail(email);
		user.setPasswordHash(passwordEncoder.encode("password123"));
		user.setFirstName("Postgres");
		user.setLastName("Page");
		user.setRole(role);
		user.setCompany(company);
		return userRepository.saveAndFlush(user);
	}

	private ShiftSession createHistoryShift(int index, Company company, User foreman) {
		ShiftSession shift = new ShiftSession();
		shift.setCompany(company);
		shift.setCreatedBy(foreman);
		shift.setTitle("Page shift " + index);
		shift.setJoinCode("PAGE" + index);
		shift.setStatus(ShiftStatus.OPEN);
		shift.setDefaultBreakMinutes(0);
		shift.setDefaultHourlyRate(new BigDecimal("20.00"));
		shift.setForemanHourlyRate(new BigDecimal("30.00"));
		shift.setCurrencyLabel("EUR");
		return shiftSessionRepository.saveAndFlush(shift);
	}

	private ShiftAttendance createHistoryAttendance(ShiftSession shift, User worker, OffsetDateTime joinedAt) {
		ShiftAttendance attendance = new ShiftAttendance();
		attendance.setShiftSession(shift);
		attendance.setWorker(worker);
		attendance.setStatus(AttendanceStatus.JOINED);
		attendance.setHourlyRate(new BigDecimal("20.00"));
		attendance.setBreakMinutes(0);
		attendance.setJoinedAt(joinedAt);
		return shiftAttendanceRepository.saveAndFlush(attendance);
	}

	@Test
	void cleanPostgreSqlMigratesFromV1ThroughV18() {
		String schema = "clean_v1_to_v16";
		Flyway flyway = flyway(schema, null);

		assertThat(flyway.migrate().migrationsExecuted).isEqualTo(18);
		JdbcTemplate isolated = isolatedJdbc(schema);
		assertThat(isolated.queryForObject(
				"select version from flyway_schema_history where success order by installed_rank desc limit 1",
				String.class)).isEqualTo("18");
		assertThat(isolated.queryForObject(
				"select count(*) from information_schema.columns where table_schema = ? and table_name = 'users' and column_name = 'credential_version'",
				Long.class, schema)).isEqualTo(1);
	}

	@Test
	void normalizedEmailCollisionStopsMigrationWithAccountIdsAndCanBeResolvedManually() {
		String schema = "normalized_email_collision";
		Flyway v16 = flyway(schema, MigrationVersion.fromVersion("16"));
		v16.migrate();
		JdbcTemplate isolated = isolatedJdbc(schema);
		Long first = isolated.queryForObject("""
				insert into users (email, password_hash, first_name, last_name, role)
				values (?, 'hash', 'First', 'Worker', 'WORKER') returning id
				""", Long.class, "\tCollision@Example.com\u001f");
		Long second = isolated.queryForObject("""
				insert into users (email, password_hash, first_name, last_name, role)
				values (?, 'hash', 'Second', 'Worker', 'WORKER') returning id
				""", Long.class, "collision@example.com");

		assertThatThrownBy(() -> flyway(schema, null).migrate())
				.satisfies(failure -> {
					Throwable root = failure;
					while (root.getCause() != null) root = root.getCause();
					assertThat(root.getMessage()).contains(first.toString(), second.toString());
				});
		assertThat(isolated.queryForObject("select count(*) from users", Long.class)).isEqualTo(2);
		assertThat(isolated.queryForObject("select email from users where id = ?", String.class, first))
				.isEqualTo("\tCollision@Example.com\u001f");
		assertThat(isolated.queryForObject("select email from users where id = ?", String.class, second))
				.isEqualTo("collision@example.com");

		isolated.update("delete from users where id = ?", second);
		assertThat(flyway(schema, null).migrate().migrationsExecuted).isEqualTo(1);
		assertThat(isolated.queryForObject("select email from users where id = ?", String.class, first))
				.isEqualTo("collision@example.com");
	}

	@Test
	void representativeV14DataSurvivesUpgradeToV18() {
		String schema = "upgrade_v14_to_v16";
		Flyway v14 = flyway(schema, MigrationVersion.fromVersion("14"));
		v14.migrate();
		JdbcTemplate isolated = isolatedJdbc(schema);

		Long companyId = isolated.queryForObject("""
				insert into companies (name, join_code, time_zone, currency_label)
				values ('Existing Co', 'EXIST1', 'Europe/Berlin', 'EUR') returning id
				""", Long.class);
		Long userId = isolated.queryForObject("""
				insert into users (email, password_hash, first_name, last_name, role, company_id)
				values ('Existing@Example.com', 'bcrypt-hash', 'Existing', 'Worker', 'WORKER', ?) returning id
				""", Long.class, companyId);
		Long foremanId = isolated.queryForObject("""
				insert into users (email, password_hash, first_name, last_name, role, company_id)
				values ('existing.foreman@example.com', 'bcrypt-hash', 'Existing', 'Foreman', 'FOREMAN', ?) returning id
				""", Long.class, companyId);
		Long shiftId = isolated.queryForObject("""
				insert into shift_sessions (
					company_id, title, join_code, status, default_break_minutes,
					created_by, default_hourly_rate, foreman_hourly_rate, currency_label)
				values (?, 'Existing shift', 'SHIFT1', 'OPEN', 0, ?, 20.00, 30.00, 'EUR') returning id
				""", Long.class, companyId, foremanId);
		isolated.update("""
				insert into shift_attendance (shift_session_id, worker_id, status, hourly_rate, break_minutes)
				values (?, ?, 'JOINED', 20.00, 0)
				""", shiftId, userId);

		assertThat(flyway(schema, null).migrate().migrationsExecuted).isEqualTo(4);
		assertThat(isolated.queryForObject("select count(*) from users", Long.class)).isEqualTo(2);
		assertThat(isolated.queryForObject("select email from users where id = ?", String.class, userId))
				.isEqualTo("existing@example.com");
		assertThat(isolated.queryForObject("select email_verified_at is not null from users where id = ?", Boolean.class, userId))
				.isTrue();
		assertThatThrownBy(() -> isolated.update("""
				insert into users (email, password_hash, first_name, last_name, role)
				values ('existing@example.com', 'hash', 'Duplicate', 'Worker', 'WORKER')
				""")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
		assertThat(isolated.queryForObject("select count(*) from shift_sessions", Long.class)).isEqualTo(1);
		assertThat(isolated.queryForObject("select count(*) from shift_attendance", Long.class)).isEqualTo(1);
		assertThat(isolated.queryForObject(
				"select credential_version from users where id = ?", Long.class, userId)).isZero();
		assertThat(isolated.queryForObject(
				"select count(*) from email_identity_locks where normalized_email = 'existing@example.com'",
				Long.class)).isEqualTo(1);
		assertThat(isolated.queryForObject("select count(*) from password_reset_requests", Long.class)).isZero();
	}

	@Test
	void concurrentNormalizedRegistrationsHaveOnePostgreSqlWinner() throws Exception {
		List<Outcome> outcomes = runConcurrently(
				() -> authService.register(new RegisterRequest("Race@Example.com", "password123", "Race", "One",
						Role.WORKER), "192.0.2.41"),
				() -> authService.register(new RegisterRequest("race@example.com", "password123", "Race", "Two",
						Role.FOREMAN), "192.0.2.42"));
		assertThat(outcomes).filteredOn(Outcome::success).hasSize(1);
		assertThat(outcomes).filteredOn(outcome -> "EMAIL_ALREADY_IN_USE".equals(outcome.errorCode())).hasSize(1);
		assertThat(jdbcTemplate.queryForObject("select count(*) from users where email = 'race@example.com'", Integer.class))
				.isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("select count(*) from registration_email_verifications", Integer.class))
				.isEqualTo(1);
	}

	@Test
	void reRegistrationAfterEmailChangeHonorsRecentRegistrationDeliveryAndCanResendLater() throws Exception {
		String reclaimedAddress = "reused-registration@example.com";
		UserResponse firstResponse = authService.register(new RegisterRequest(reclaimedAddress, "password123",
				"First", "Owner", Role.WORKER), "192.0.2.51");
		assertThat(firstResponse.email()).isEqualTo(reclaimedAddress);
		String initialCode = awaitRegistrationCode(reclaimedAddress);
		awaitRegistrationAccepted(reclaimedAddress);
		registrationEmailVerificationService.confirm(reclaimedAddress, initialCode, "192.0.2.51");
		User firstOwner = userRepository.findByEmail(reclaimedAddress).orElseThrow();
		AuthenticatedUserPrincipal firstPrincipal = principal(firstOwner);

		emailChangeService.start(new StartMyEmailChangeRequest("password123", "moved-away@example.com"), firstPrincipal);
		String moveCode = delivery.deliveredCodes.get("moved-away@example.com");
		assertThat(moveCode).matches("[0-9]{6}");
		emailChangeService.confirm(new ConfirmMyEmailChangeRequest(moveCode), firstPrincipal);
		assertThat(userRepository.existsByEmail(reclaimedAddress)).isFalse();
		assertThat(registrationDelivery.deliveredCodes.get(reclaimedAddress)).isEqualTo(initialCode);
		assertThat(registrationDelivery.deliveryCounts.get(reclaimedAddress).get()).isEqualTo(1);

		UserResponse secondResponse = authService.register(new RegisterRequest(reclaimedAddress, "password123",
				"Second", "Owner", Role.FOREMAN), "192.0.2.52");
		assertThat(secondResponse.email()).isEqualTo(reclaimedAddress);
		assertThat(registrationDelivery.deliveredCodes.get(reclaimedAddress)).isEqualTo(initialCode);
		assertThat(jdbcTemplate.queryForObject("select code_digest is null and not delivery_accepted "
				+ "from registration_email_verifications v join users u on u.id = v.user_id where u.email = ?",
				Boolean.class, reclaimedAddress)).isTrue();
		assertThat(jdbcTemplate.queryForObject("select count(*) from registration_verification_events "
				+ "where event_type = 'MESSAGE'", Integer.class)).isEqualTo(1);

		jdbcTemplate.update("update registration_verification_events set occurred_at = ? "
				+ "where event_type = 'MESSAGE'", Timestamp.from(Instant.now().minusSeconds(61)));
		registrationEmailVerificationService.resend(reclaimedAddress, "192.0.2.53");
		String resentCode = awaitDifferentRegistrationCode(reclaimedAddress, initialCode);
		awaitRegistrationAccepted(reclaimedAddress);
		assertThat(resentCode).isNotEqualTo(initialCode);
		assertThat(registrationDelivery.deliveryCounts.get(reclaimedAddress).get()).isEqualTo(2);
		assertThat(jdbcTemplate.queryForObject("select code_digest is not null and delivery_accepted "
				+ "from registration_email_verifications v join users u on u.id = v.user_id where u.email = ?",
				Boolean.class, reclaimedAddress)).isTrue();
	}

	@Test
	void resetAndAuthenticatedPasswordChangeSerializeOnPostgreSql() throws Exception {
		User user = createUser("reset-race@example.com");
		String oldToken = jwtService.generateAccessToken(user);
		RequestPasswordResetResponse request = passwordResetService.request(user.getEmail(), "192.0.2.11");
		String code = awaitResetCode(user.getEmail());
		AuthenticatedUserPrincipal principal = principal(user);
		List<Outcome> outcomes = runConcurrently(
				() -> { passwordResetService.confirm(new ConfirmPasswordResetRequest(
						request.requestId(), code, "reset-password-456")); return null; },
				() -> userService.updateMyPassword(
						new UpdateMyPasswordRequest("password123", "auth-password-456"), principal));
		assertThat(outcomes).filteredOn(Outcome::success).hasSize(1);
		assertThat(outcomes.get(0).success() ? outcomes.get(1).errorCode() : outcomes.get(0).errorCode())
				.isEqualTo(outcomes.get(0).success()
						? "CREDENTIAL_VERSION_CONFLICT" : "PASSWORD_RESET_REQUEST_EXPIRED");
		assertThat(userRepository.findById(user.getId()).orElseThrow().getCredentialVersion()).isEqualTo(1);
		mockMvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + oldToken))
				.andExpect(status().isUnauthorized());
		assertThat(jdbcTemplate.queryForObject(
				"select code_digest from password_reset_requests where request_id = ?", String.class,
				request.requestId())).doesNotContain(code);
	}

	@Test
	void resetAndConfirmedEmailChangeSerializeOnPostgreSql() throws Exception {
		User user = createUser("reset-email-race@example.com");
		PendingEmailChange pending = pending(user, "reset-email-new@example.com", "483921");
		pendingRepository.saveAndFlush(pending);
		RequestPasswordResetResponse request = passwordResetService.request(user.getEmail(), "192.0.2.12");
		String resetCode = awaitResetCode(user.getEmail());
		AuthenticatedUserPrincipal principal = principal(user);
		List<Outcome> outcomes = runConcurrently(
				() -> { passwordResetService.confirm(new ConfirmPasswordResetRequest(
						request.requestId(), resetCode, "reset-password-456")); return null; },
				() -> emailChangeService.confirm(new ConfirmMyEmailChangeRequest("483921"), principal));
		assertThat(outcomes).filteredOn(Outcome::success).hasSize(1);
		assertThat(outcomes.get(0).success() ? outcomes.get(1).errorCode() : outcomes.get(0).errorCode())
				.isEqualTo(outcomes.get(0).success()
						? "CREDENTIAL_VERSION_CONFLICT" : "PASSWORD_RESET_REQUEST_EXPIRED");
		User stored = userRepository.findById(user.getId()).orElseThrow();
		assertThat(stored.getCredentialVersion()).isEqualTo(1);
		if (outcomes.get(0).success()) {
			assertThat(stored.getEmail()).isEqualTo("reset-email-race@example.com");
			assertThat(pendingRepository.findByUserId(user.getId())).isPresent();
		}
		else {
			assertThat(stored.getEmail()).isEqualTo("reset-email-new@example.com");
			assertThat(passwordEncoder.matches("password123", stored.getPasswordHash())).isTrue();
		}
	}

	@Test
	void confirmationWaitingOnCredentialRowCannotCommitAfterExpiry() throws Exception {
		User user = createUser("reset-expiry-lock@example.com");
		RequestPasswordResetResponse request = passwordResetService.request(user.getEmail(), "192.0.2.13");
		String code = awaitResetCode(user.getEmail());
		jdbcTemplate.update("update password_reset_requests set expires_at = ? where request_id = ?",
				java.sql.Timestamp.from(Instant.now().plusMillis(900)), request.requestId());
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<?> holder = executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
				jdbcTemplate.queryForObject("select id from users where id = ? for update", Long.class, user.getId());
				locked.countDown();
				await(release);
				return null;
			}));
			assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
			Future<String> confirmation = executor.submit(() -> {
				try {
					passwordResetService.confirm(new ConfirmPasswordResetRequest(
							request.requestId(), code, "new-password-456"));
					return "success";
				}
				catch (ApiErrorException exception) {
					return exception.getCode();
				}
			});
			Thread.sleep(1200);
			release.countDown();
			holder.get(5, TimeUnit.SECONDS);
			assertThat(confirmation.get(5, TimeUnit.SECONDS)).isEqualTo("PASSWORD_RESET_REQUEST_EXPIRED");
		}
		assertThat(passwordEncoder.matches("password123",
				userRepository.findById(user.getId()).orElseThrow().getPasswordHash())).isTrue();
	}

	@Test
	void correctCodeWaitsForPendingDeliveryOnPostgreSqlWithoutUsingLastAttempt() throws Exception {
		User user = createUser("postgres-pending-reset@example.com");
		CountDownLatch release = new CountDownLatch(1);
		resetDelivery.release = release;
		RequestPasswordResetResponse request = passwordResetService.request(user.getEmail(), "192.0.2.14");
		String code = awaitResetCode(user.getEmail());
		jdbcTemplate.update("update password_reset_requests set failed_attempts = 4 where request_id = ?",
				request.requestId());
		ExecutorService executor = Executors.newSingleThreadExecutor();
		try {
			Future<Outcome> confirmation = executor.submit(() -> {
				try {
					passwordResetService.confirm(new ConfirmPasswordResetRequest(
							request.requestId(), code, "new-password-456"));
					return new Outcome(true, null);
				}
				catch (ApiErrorException exception) {
					return new Outcome(false, exception.getCode());
				}
			});
			assertThatThrownBy(() -> confirmation.get(200, TimeUnit.MILLISECONDS))
					.isInstanceOf(TimeoutException.class);
			assertThat(jdbcTemplate.queryForObject(
					"select failed_attempts from password_reset_requests where request_id = ?",
					Integer.class, request.requestId())).isEqualTo(4);
			release.countDown();
			assertThat(confirmation.get(5, TimeUnit.SECONDS).success()).isTrue();
		}
		finally {
			release.countDown();
			executor.shutdownNow();
		}
		assertThat(userRepository.findById(user.getId()).orElseThrow().getCredentialVersion()).isEqualTo(1);
	}

	private String awaitResetCode(String email) throws Exception {
		for (int attempt = 0; attempt < 100; attempt++) {
			String code = resetDelivery.deliveredCodes.get(email);
			if (code != null) return code;
			Thread.sleep(10);
		}
		throw new AssertionError("Password reset delivery not observed");
	}

	@Test
	void directStartReusesExpiredPendingRowWithoutUniqueConstraintFailure() {
		User user = createUser("expired-owner@example.com");
		PendingEmailChange expired = pending(user, "old-target@example.com", "111111");
		expired.setExpiresAt(Instant.now().minusSeconds(30));
		expired.setCodeExpiresAt(Instant.now().minusSeconds(60));
		expired.setResendAvailableAt(Instant.now().minusSeconds(90));
		expired.setResendCount(3);
		expired.setFailedAttemptCount(5);
		expired = pendingRepository.saveAndFlush(expired);
		Long expiredId = expired.getId();
		Instant startedAfter = Instant.now();

		var response = emailChangeService.start(
				new StartMyEmailChangeRequest("password123", "replacement@example.com"),
				principal(user));

		List<PendingEmailChange> stored = pendingRepository.findAll();
		assertThat(stored).hasSize(1);
		PendingEmailChange restarted = stored.getFirst();
		assertThat(restarted.getId()).isEqualTo(expiredId);
		assertThat(restarted.getNormalizedNewEmail()).isEqualTo("replacement@example.com");
		assertThat(restarted.getResendCount()).isZero();
		assertThat(restarted.getFailedAttemptCount()).isZero();
		assertThat(restarted.getExpiresAt()).isAfter(startedAfter.plusSeconds(29 * 60));
		assertThat(restarted.getCodeExpiresAt()).isAfter(startedAfter.plusSeconds(9 * 60));
		assertThat(restarted.getResendAvailableAt()).isAfterOrEqualTo(startedAfter.plusSeconds(60));
		assertThat(response.resendsRemaining()).isEqualTo(3);
		assertThat(response.attemptsRemaining()).isEqualTo(5);
		assertThat(response.expiresAt()).isCloseTo(restarted.getExpiresAt(), within(1, ChronoUnit.MICROS));
		assertThat(response.codeExpiresAt()).isCloseTo(restarted.getCodeExpiresAt(), within(1, ChronoUnit.MICROS));
		assertThat(response.resendAvailableAt())
				.isCloseTo(restarted.getResendAvailableAt(), within(1, ChronoUnit.MICROS));

		String deliveredCode = delivery.deliveredCodes.get("replacement@example.com");
		assertThat(deliveredCode).matches("[0-9]{6}");
		assertThat(passwordEncoder.matches(deliveredCode, restarted.getVerificationCodeHash())).isTrue();
		assertThat(passwordEncoder.matches("111111", restarted.getVerificationCodeHash())).isFalse();

		assertThatThrownBy(() -> emailChangeService.resend(principal(user)))
				.isInstanceOfSatisfying(ApiErrorException.class, exception -> {
					assertThat(exception.getCode()).isEqualTo("EMAIL_CHANGE_RATE_LIMITED");
					assertThat(exception.getRetryAfterSeconds()).isPositive();
				});

		restarted.setResendAvailableAt(Instant.now().minusSeconds(1));
		pendingRepository.saveAndFlush(restarted);
		var resendResponse = emailChangeService.resend(principal(user));
		assertThat(resendResponse.resendsRemaining()).isEqualTo(2);
		assertThat(delivery.acceptedDeliveries.get()).isEqualTo(2);
		String resentCode = delivery.deliveredCodes.get("replacement@example.com");
		PendingEmailChange afterResend = pendingRepository.findAll().getFirst();
		assertThat(resentCode).isNotEqualTo(deliveredCode);
		assertThat(passwordEncoder.matches(resentCode, afterResend.getVerificationCodeHash())).isTrue();
		assertThat(passwordEncoder.matches(deliveredCode, afterResend.getVerificationCodeHash())).isFalse();
	}

	@Test
	void failedDeliveryLeavesExpiredPendingInactiveAndRecordsNoAcceptedEvents() {
		User user = createUser("failed-delivery-owner@example.com");
		PendingEmailChange expired = pending(user, "old-failed-target@example.com", "222222");
		expired.setExpiresAt(Instant.now().minusSeconds(30));
		expired.setCodeExpiresAt(Instant.now().minusSeconds(60));
		expired.setResendAvailableAt(Instant.now().minusSeconds(90));
		expired.setResendCount(3);
		expired.setFailedAttemptCount(5);
		expired = pendingRepository.saveAndFlush(expired);
		Long expiredId = expired.getId();
		String oldHash = expired.getVerificationCodeHash();
		Instant oldExpiresAt = expired.getExpiresAt();
		Instant oldCodeExpiresAt = expired.getCodeExpiresAt();
		Instant oldResendAvailableAt = expired.getResendAvailableAt();
		delivery.accept.set(false);

		assertThatThrownBy(() -> emailChangeService.start(
				new StartMyEmailChangeRequest("password123", "undeliverable@example.com"),
				principal(user)))
				.isInstanceOfSatisfying(ApiErrorException.class, exception -> {
					assertThat(exception.getStatus().value()).isEqualTo(503);
					assertThat(exception.getCode()).isEqualTo("EMAIL_DELIVERY_UNAVAILABLE");
				});

		List<PendingEmailChange> stored = pendingRepository.findAll();
		assertThat(stored).hasSize(1);
		PendingEmailChange unchanged = stored.getFirst();
		assertThat(unchanged.getId()).isEqualTo(expiredId);
		assertThat(unchanged.getNormalizedNewEmail()).isEqualTo("old-failed-target@example.com");
		assertThat(unchanged.getVerificationCodeHash()).isEqualTo(oldHash);
		assertThat(unchanged.getExpiresAt())
				.isCloseTo(oldExpiresAt, within(1, ChronoUnit.MICROS))
				.isBefore(Instant.now());
		assertThat(unchanged.getCodeExpiresAt()).isCloseTo(oldCodeExpiresAt, within(1, ChronoUnit.MICROS));
		assertThat(unchanged.getResendAvailableAt())
				.isCloseTo(oldResendAvailableAt, within(1, ChronoUnit.MICROS));
		assertThat(unchanged.getResendCount()).isEqualTo(3);
		assertThat(unchanged.getFailedAttemptCount()).isEqualTo(5);
		assertThat(delivery.acceptedDeliveries.get()).isZero();
		assertThat(delivery.deliveredCodes).isEmpty();
		assertThat(eventRepository.findAll()).noneMatch(event ->
				event.getEventType() == CredentialSecurityEventType.EMAIL_CHANGE_START
						|| event.getEventType() == CredentialSecurityEventType.EMAIL_VERIFICATION_DELIVERY);
	}

	@Test
	void requiresNewIdentityInitializationSurvivesOuterRollback() {
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			identityLockInitializer.insertIfMissing("requires-new@example.com");
			throw new IllegalStateException("force outer rollback");
		})).isInstanceOf(IllegalStateException.class);

		assertThat(identityLockRepository.existsById("requires-new@example.com")).isTrue();
	}

	@Test
	void postgresPessimisticIdentityLockBlocksAConcurrentHolder() throws Exception {
		String target = "locked@example.com";
		identityLockInitializer.insertIfMissing(target);
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		CountDownLatch firstLocked = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);

		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<?> first = executor.submit(() -> transaction.executeWithoutResult(status -> {
				identityLockRepository.findByEmailForUpdate(target).orElseThrow();
				firstLocked.countDown();
				await(releaseFirst);
			}));
			assertThat(firstLocked.await(5, TimeUnit.SECONDS)).isTrue();
			Future<?> second = executor.submit(() -> transaction.executeWithoutResult(status ->
					identityLockRepository.findByEmailForUpdate(target).orElseThrow()));

			assertThatThrownBy(() -> second.get(300, TimeUnit.MILLISECONDS))
					.isInstanceOf(TimeoutException.class);
			releaseFirst.countDown();
			first.get(5, TimeUnit.SECONDS);
			second.get(5, TimeUnit.SECONDS);
		}
		finally {
			releaseFirst.countDown();
		}
	}

	@Test
	void twoAccountsConcurrentlyClaimingOneNormalizedEmailHaveOneWinner() throws Exception {
		String target = "shared@example.com";
		User first = createUser("first@example.com");
		User second = createUser("second@example.com");
		pendingRepository.saveAndFlush(pending(first, target, "111111"));
		pendingRepository.saveAndFlush(pending(second, target, "222222"));
		identityLockInitializer.insertIfMissing(target);

		List<Outcome> outcomes = runConcurrently(
				() -> emailChangeService.confirm(new ConfirmMyEmailChangeRequest("111111"), principal(first)),
				() -> emailChangeService.confirm(new ConfirmMyEmailChangeRequest("222222"), principal(second)));

		assertThat(outcomes).filteredOn(Outcome::success).hasSize(1);
		assertThat(outcomes).filteredOn(outcome -> "EMAIL_ALREADY_IN_USE".equals(outcome.errorCode())).hasSize(1);
		assertThat(userRepository.findAll()).filteredOn(user -> target.equals(user.getEmail())).hasSize(1);
		assertThat(userRepository.findAll()).filteredOn(user -> user.getCredentialVersion() == 1).hasSize(1);
	}

	@Test
	void concurrentDeliveriesCannotBothPassTheFifthTargetLimit() throws Exception {
		String target = "limited@example.com";
		User eventOwner = createUser("event-owner@example.com");
		for (int index = 0; index < 4; index++) {
			CredentialSecurityEvent event = new CredentialSecurityEvent();
			event.setUser(eventOwner);
			event.setEventType(CredentialSecurityEventType.EMAIL_VERIFICATION_DELIVERY);
			event.setNormalizedTargetEmail(target);
			event.setOccurredAt(Instant.now().minusSeconds(index));
			eventRepository.save(event);
		}
		eventRepository.flush();
		User first = createUser("limit-first@example.com");
		User second = createUser("limit-second@example.com");
		identityLockInitializer.insertIfMissing(target);

		List<Outcome> outcomes = runConcurrently(
				() -> emailChangeService.start(new StartMyEmailChangeRequest("password123", target), principal(first)),
				() -> emailChangeService.start(new StartMyEmailChangeRequest("password123", target), principal(second)));

		assertThat(outcomes).filteredOn(Outcome::success).hasSize(1);
		assertThat(outcomes).filteredOn(outcome -> "EMAIL_CHANGE_RATE_LIMITED".equals(outcome.errorCode())).hasSize(1);
		assertThat(delivery.acceptedDeliveries.get()).isEqualTo(1);
		assertThat(eventRepository.countByNormalizedTargetEmailAndEventTypeAndOccurredAtGreaterThanEqual(
				target, CredentialSecurityEventType.EMAIL_VERIFICATION_DELIVERY, Instant.now().minusSeconds(86_400)))
				.isEqualTo(5);
		assertThat(pendingRepository.findAll()).hasSize(1);
	}

	private Flyway flyway(String schema, MigrationVersion target) {
		var configuration = Flyway.configure()
				.dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.schemas(schema)
				.defaultSchema(schema)
				.placeholders(Map.of("default_timezone", "Europe/Berlin"));
		if (target != null) {
			configuration.target(target);
		}
		return configuration.load();
	}

	private JdbcTemplate isolatedJdbc(String schema) {
		DriverManagerDataSource dataSource = new DriverManagerDataSource();
		dataSource.setDriverClassName(POSTGRES.getDriverClassName());
		String separator = POSTGRES.getJdbcUrl().contains("?") ? "&" : "?";
		dataSource.setUrl(POSTGRES.getJdbcUrl() + separator + "currentSchema=" + schema);
		dataSource.setUsername(POSTGRES.getUsername());
		dataSource.setPassword(POSTGRES.getPassword());
		return new JdbcTemplate(dataSource);
	}

	private User createUser(String email) {
		User user = new User();
		user.setEmail(email);
		user.setPasswordHash(passwordEncoder.encode("password123"));
		user.setFirstName("Postgres");
		user.setLastName("Gate");
		user.setRole(Role.WORKER);
		return userRepository.saveAndFlush(user);
	}

	private String awaitRegistrationCode(String email) throws InterruptedException {
		for (int attempt = 0; attempt < 100; attempt++) {
			String code = registrationDelivery.deliveredCodes.get(email);
			if (code != null) return code;
			Thread.sleep(20);
		}
		throw new AssertionError("Registration verification mail was not delivered");
	}

	private String awaitDifferentRegistrationCode(String email, String oldCode) throws InterruptedException {
		for (int attempt = 0; attempt < 100; attempt++) {
			String code = registrationDelivery.deliveredCodes.get(email);
			if (code != null && !code.equals(oldCode)) return code;
			Thread.sleep(20);
		}
		throw new AssertionError("Registration resend code was not delivered");
	}

	private void awaitRegistrationAccepted(String email) throws InterruptedException {
		for (int attempt = 0; attempt < 100; attempt++) {
			Boolean accepted = jdbcTemplate.queryForObject("select v.delivery_accepted from registration_email_verifications v "
					+ "join users u on u.id = v.user_id where u.email = ?", Boolean.class, email);
			if (Boolean.TRUE.equals(accepted)) return;
			Thread.sleep(20);
		}
		throw new AssertionError("Registration delivery acceptance was not persisted");
	}

	private PendingEmailChange pending(User user, String target, String code) {
		PendingEmailChange pending = new PendingEmailChange();
		pending.setUser(user);
		pending.setNormalizedNewEmail(target);
		pending.setVerificationCodeHash(passwordEncoder.encode(code));
		pending.setCodeExpiresAt(Instant.now().plusSeconds(600));
		pending.setExpiresAt(Instant.now().plusSeconds(1_800));
		pending.setResendAvailableAt(Instant.now().plusSeconds(60));
		return pending;
	}

	private AuthenticatedUserPrincipal principal(User user) {
		return new AuthenticatedUserPrincipal(user.getId(), user.getEmail(), user.getRole(), user.getCredentialVersion());
	}

	private List<Outcome> runConcurrently(Callable<?> firstMutation, Callable<?> secondMutation) throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<Outcome> first = executor.submit(() -> outcome(firstMutation, ready, start));
			Future<Outcome> second = executor.submit(() -> outcome(secondMutation, ready, start));
			assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
			start.countDown();
			return List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
		}
	}

	private Outcome outcome(Callable<?> mutation, CountDownLatch ready, CountDownLatch start) throws Exception {
		ready.countDown();
		start.await(5, TimeUnit.SECONDS);
		try {
			mutation.call();
			return new Outcome(true, null);
		}
		catch (ApiErrorException exception) {
			return new Outcome(false, exception.getCode());
		}
	}

	private void await(CountDownLatch latch) {
		try {
			if (!latch.await(5, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Timed out waiting for concurrent PostgreSQL test");
			}
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted during concurrent PostgreSQL test", exception);
		}
	}

	private record Outcome(boolean success, String errorCode) { }

	@TestConfiguration
	static class DeliveryConfiguration {

		@Bean
		@Primary
		CapturingDelivery postgresGateDelivery() {
			return new CapturingDelivery();
		}

		@Bean
		@Primary
		CapturingPasswordResetDelivery postgresResetDelivery() {
			return new CapturingPasswordResetDelivery();
		}

		@Bean
		@Primary
		CapturingRegistrationDelivery postgresRegistrationDelivery() {
			return new CapturingRegistrationDelivery();
		}
	}

	static final class CapturingRegistrationDelivery implements RegistrationEmailDelivery {
		private final Map<String, String> deliveredCodes = new ConcurrentHashMap<>();
		private final Map<String, AtomicInteger> deliveryCounts = new ConcurrentHashMap<>();
		@Override public boolean deliver(Message message) {
			deliveredCodes.put(message.recipient(), message.code());
			deliveryCounts.computeIfAbsent(message.recipient(), ignored -> new AtomicInteger()).incrementAndGet();
			return true;
		}
	}

	static final class CapturingDelivery implements EmailChangeDelivery {
		private final AtomicBoolean accept = new AtomicBoolean(true);
		private final AtomicInteger acceptedDeliveries = new AtomicInteger();
		private final Map<String, String> deliveredCodes = new ConcurrentHashMap<>();

		@Override
		public boolean deliver(VerificationMessage message) {
			if (!accept.get()) {
				return false;
			}
			deliveredCodes.put(message.recipient(), message.code());
			acceptedDeliveries.incrementAndGet();
			return true;
		}
	}

	static final class CapturingPasswordResetDelivery implements PasswordResetDelivery {
		private final Map<String, String> deliveredCodes = new ConcurrentHashMap<>();
		private volatile CountDownLatch release;
		@Override
		public boolean deliver(Message message) {
			deliveredCodes.put(message.recipient(), message.code());
			if (release != null) {
				try {
					if (!release.await(5, TimeUnit.SECONDS)) return false;
				}
				catch (InterruptedException exception) {
					Thread.currentThread().interrupt();
					return false;
				}
			}
			return true;
		}
	}
}
