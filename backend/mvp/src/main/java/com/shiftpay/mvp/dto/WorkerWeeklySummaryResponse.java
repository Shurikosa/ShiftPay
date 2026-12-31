package com.shiftpay.mvp.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record WorkerWeeklySummaryResponse(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String timeZone,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant weekStart,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant weekEndExclusive,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) Long workedMinutes,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Amount> amounts,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean hasUnknownCurrency
) {
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Amount(
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String currencyLabel,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) BigDecimal earnings,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) BigDecimal unpaid
	) { }
}
