package com.shiftpay.mvp.service;

import java.time.Instant;

/** Transient provider boundary: implementations must not persist or log plaintext codes. */
public interface RegistrationEmailDelivery {
	boolean deliver(Message message);

	record Message(String recipient, String code, Instant expiresAt) { }
}
