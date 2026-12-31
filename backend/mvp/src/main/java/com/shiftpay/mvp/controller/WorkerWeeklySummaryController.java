package com.shiftpay.mvp.controller;

import com.shiftpay.mvp.dto.ApiErrorResponse;
import com.shiftpay.mvp.dto.ErrorResponse;
import com.shiftpay.mvp.dto.WorkerWeeklySummaryResponse;
import com.shiftpay.mvp.security.AuthenticatedUserPrincipal;
import com.shiftpay.mvp.service.WorkerWeeklySummaryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.persistence.PersistenceException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@Slf4j
@RestController
@RequiredArgsConstructor
public class WorkerWeeklySummaryController {
	private final WorkerWeeklySummaryService summaryService;

	@GetMapping(value = "/api/v1/me/weekly-summary", produces = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "Get the authenticated worker's current company week", responses = {
			@ApiResponse(responseCode = "200", description = "Finalized attendance totals per historical currency",
					content = @Content(schema = @Schema(implementation = WorkerWeeklySummaryResponse.class))),
			@ApiResponse(responseCode = "401", description = "Missing, invalid, expired or revoked session",
					content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
			@ApiResponse(responseCode = "403", description = "Worker role required",
					content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409", description = "COMPANY_REQUIRED, PAY_POLICY_REQUIRED or WEEKLY_SUMMARY_UNAVAILABLE",
					content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
			@ApiResponse(responseCode = "500", description = "Summary read failed",
					content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	})
	public WorkerWeeklySummaryResponse getMyWeeklySummary(@AuthenticationPrincipal AuthenticatedUserPrincipal principal) {
		return summaryService.getMyWeeklySummary(principal);
	}

	@ExceptionHandler({DataAccessException.class, TransactionException.class, PersistenceException.class})
	@ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
	ErrorResponse handleReadFailure(RuntimeException exception, HttpServletRequest request) {
		log.error("Weekly summary read failed", exception);
		return new ErrorResponse(Instant.now(), 500, "Internal Server Error",
				"Weekly summary read failed", request.getRequestURI());
	}
}
