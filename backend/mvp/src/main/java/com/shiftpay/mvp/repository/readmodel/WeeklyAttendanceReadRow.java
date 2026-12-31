package com.shiftpay.mvp.repository.readmodel;

import java.math.BigDecimal;

public record WeeklyAttendanceReadRow(
		Integer workedMinutes,
		BigDecimal calculatedSalary,
		String paymentStatus,
		String currencyLabel,
		Boolean missingEndTime
) { }
