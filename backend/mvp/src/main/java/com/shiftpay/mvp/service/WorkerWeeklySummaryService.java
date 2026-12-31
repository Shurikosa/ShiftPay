package com.shiftpay.mvp.service;

import com.shiftpay.mvp.dto.WorkerWeeklySummaryResponse;
import com.shiftpay.mvp.dto.WorkerWeeklySummaryResponse.Amount;
import com.shiftpay.mvp.entity.Company;
import com.shiftpay.mvp.entity.Role;
import com.shiftpay.mvp.entity.User;
import com.shiftpay.mvp.exception.ApiErrorException;
import com.shiftpay.mvp.exception.BadRequestException;
import com.shiftpay.mvp.exception.ForbiddenException;
import com.shiftpay.mvp.exception.PayPolicyRequiredException;
import com.shiftpay.mvp.repository.PayPolicyRepository;
import com.shiftpay.mvp.repository.ShiftAttendanceRepository;
import com.shiftpay.mvp.repository.UserRepository;
import com.shiftpay.mvp.repository.readmodel.WeeklyAttendanceReadRow;
import com.shiftpay.mvp.security.AuthenticatedUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Service
@RequiredArgsConstructor
public class WorkerWeeklySummaryService {
	private final UserRepository userRepository;
	private final PayPolicyRepository payPolicyRepository;
	private final ShiftAttendanceRepository attendanceRepository;
	private final CompanyTimeZoneService timeZones;
	private final Clock clock;

	// PostgreSQL keeps the membership, policy pointer and attendance on the first read's snapshot.
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public WorkerWeeklySummaryResponse getMyWeeklySummary(AuthenticatedUserPrincipal principal) {
		if (principal.role() != Role.WORKER) {
			throw new ForbiddenException();
		}
		User worker = userRepository.findWithCompanyById(principal.id())
				.filter(user -> user.getRole() == principal.role()
						&& user.getCredentialVersion() == principal.credentialVersion())
				.orElseThrow(() -> new ApiErrorException(HttpStatus.UNAUTHORIZED, "SESSION_REVOKED", "Session revoked"));
		Company company = worker.getCompany();
		if (company == null) {
			throw new ApiErrorException(HttpStatus.CONFLICT, "COMPANY_REQUIRED", "Worker must belong to a company");
		}

		String storedDay = payPolicyRepository.findCurrentWeekStart(company.getId())
				.orElseThrow(() -> new PayPolicyRequiredException("Current pay policy is required for weekly summary"));
		ZoneId zone = companyZone(company.getTimeZone());
		DayOfWeek firstDay;
		try {
			firstDay = DayOfWeek.valueOf(storedDay);
		}
		catch (IllegalArgumentException exception) {
			throw unavailable("Invalid pay policy week start");
		}
		LocalDate startDate = clock.instant().atZone(zone).toLocalDate()
				.with(TemporalAdjusters.previousOrSame(firstDay));
		OffsetDateTime start = startDate.atStartOfDay(zone).toOffsetDateTime();
		OffsetDateTime end = startDate.plusWeeks(1).atStartOfDay(zone).toOffsetDateTime();
		List<WeeklyAttendanceReadRow> rows = attendanceRepository.findWeeklyAttendance(
				worker.getId(), company.getId(), start, end);
		return summarize(zone, start, end, rows);
	}

	private ZoneId companyZone(String storedZone) {
		try {
			String validated = timeZones.validateTimeZone(storedZone, "timeZone");
			if (!validated.equals(storedZone)) {
				throw unavailable("Invalid company time zone");
			}
			return ZoneId.of(validated);
		}
		catch (BadRequestException exception) {
			throw unavailable("Invalid company time zone");
		}
	}

	private WorkerWeeklySummaryResponse summarize(
			ZoneId zone, OffsetDateTime start, OffsetDateTime end, List<WeeklyAttendanceReadRow> rows
	) {
		Long minutes = 0L;
		boolean unknownCurrency = false;
		// String.compareTo uses UTF-16 units, which order supplementary characters differently.
		Map<String, Totals> groups = new TreeMap<>((left, right) ->
				Arrays.compare(left.codePoints().toArray(), right.codePoints().toArray()));
		for (WeeklyAttendanceReadRow row : rows) {
			if (row.missingEndTime()) {
				throw unavailable("Approved attendance on a closed shift is missing the shift end time");
			}
			if (row.workedMinutes() == null) {
				minutes = null;
			}
			else if (minutes != null) {
				minutes += row.workedMinutes();
			}
			if (row.currencyLabel() == null) {
				unknownCurrency = true;
				continue;
			}
			groups.computeIfAbsent(row.currencyLabel(), label -> new Totals()).add(row);
		}
		List<Amount> amounts = groups.entrySet().stream()
				.map(entry -> new Amount(entry.getKey(), entry.getValue().earnings, entry.getValue().unpaid))
				.toList();
		return new WorkerWeeklySummaryResponse(zone.getId(), start.toInstant(), end.toInstant(),
				minutes, amounts, unknownCurrency);
	}

	private static ApiErrorException unavailable(String message) {
		return new ApiErrorException(HttpStatus.CONFLICT, "WEEKLY_SUMMARY_UNAVAILABLE", message);
	}

	private static final class Totals {
		private BigDecimal earnings = BigDecimal.ZERO.setScale(2);
		private BigDecimal unpaid = BigDecimal.ZERO.setScale(2);

		void add(WeeklyAttendanceReadRow row) {
			earnings = addSalary(earnings, row.calculatedSalary());
			unpaid = switch (row.paymentStatus()) {
				case "PAID" -> unpaid;
				case "UNPAID", "PAYMENT_REQUESTED" -> addSalary(unpaid, row.calculatedSalary());
				case null, default -> null;
			};
		}

		private BigDecimal addSalary(BigDecimal total, BigDecimal salary) {
			return total == null || salary == null ? null : total.add(salary);
		}
	}
}
