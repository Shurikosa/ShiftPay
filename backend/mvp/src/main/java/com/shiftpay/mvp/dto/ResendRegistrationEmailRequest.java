package com.shiftpay.mvp.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResendRegistrationEmailRequest(@NotBlank @Email @Size(max = 255) String email) {
	public ResendRegistrationEmailRequest {
		if (email != null) email = email.trim();
	}
}
