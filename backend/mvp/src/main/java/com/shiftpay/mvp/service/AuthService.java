package com.shiftpay.mvp.service;

import com.shiftpay.mvp.dto.LoginRequest;
import com.shiftpay.mvp.dto.LoginResponse;
import com.shiftpay.mvp.dto.RegisterRequest;
import com.shiftpay.mvp.dto.UserResponse;
import com.shiftpay.mvp.entity.Role;
import com.shiftpay.mvp.entity.User;
import com.shiftpay.mvp.exception.BadRequestException;
import com.shiftpay.mvp.exception.DuplicateEmailException;
import com.shiftpay.mvp.exception.ApiErrorException;
import com.shiftpay.mvp.exception.InvalidCredentialsException;
import com.shiftpay.mvp.repository.UserRepository;
import com.shiftpay.mvp.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;

/**
 * Business service for registration and login.
 *
 * <p>It normalizes emails, enforces public registration roles, hashes passwords before storage, verifies credentials,
 * and issues JWT access tokens for successful authentication.</p>
 */
@Service
public class AuthService {

	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;
	private final EmailIdentityLockService emailIdentityLockService;
	private final RegistrationRateLimitService registrationRateLimitService;
	private final RegistrationEmailVerificationService emailVerificationService;

	/**
	 * Creates the service with persistence, password hashing, and JWT dependencies.
	 *
	 * @param userRepository user repository
	 * @param passwordEncoder password hashing and verification component
	 * @param jwtService JWT token service
	 */
	public AuthService(
			UserRepository userRepository,
			PasswordEncoder passwordEncoder,
			JwtService jwtService,
			EmailIdentityLockService emailIdentityLockService,
			RegistrationRateLimitService registrationRateLimitService,
			RegistrationEmailVerificationService emailVerificationService
	) {
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
		this.emailIdentityLockService = emailIdentityLockService;
		this.registrationRateLimitService = registrationRateLimitService;
		this.emailVerificationService = emailVerificationService;
	}

	/**
	 * Registers a new public user account.
	 *
	 * <p>Only WORKER and FOREMAN are accepted through public registration. Email is normalized, duplicate email
	 * conflicts return 409, and the password is stored only as a BCrypt hash.</p>
	 *
	 * @param request registration request
	 * @return public user response for the created account
	 */
	@Transactional
	public UserResponse register(RegisterRequest request, String clientIp) {
		validatePublicRegistrationRole(request.role());
		registrationRateLimitService.recordAttempt(clientIp);

		String normalizedEmail = EmailNormalizer.normalize(request.email());
		emailIdentityLockService.acquire(normalizedEmail);
		if (userRepository.existsByEmail(normalizedEmail)) {
			throw new ApiErrorException(HttpStatus.CONFLICT, "EMAIL_ALREADY_IN_USE",
					"This email address is already registered. Please choose another.");
		}

		User user = new User();
		user.setEmail(normalizedEmail);
		user.setEmailVerifiedAt(null);
		user.setPasswordHash(passwordEncoder.encode(request.password()));
		user.setFirstName(request.firstName().trim());
		user.setLastName(request.lastName().trim());
		user.setRole(request.role());

		userRepository.saveAndFlush(user);
		emailVerificationService.issueInitial(user, clientIp);
		return UserResponse.from(user);
	}

	/**
	 * Authenticates a user by email and password.
	 *
	 * @param request login request
	 * @return JWT access token and public user data
	 */
	@Transactional(readOnly = true)
	public LoginResponse login(LoginRequest request) {
		String normalizedEmail = EmailNormalizer.normalize(request.email());
		User user = userRepository.findWithCompanyByEmail(normalizedEmail)
				.orElseThrow(InvalidCredentialsException::new);

		if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
			throw new InvalidCredentialsException();
		}
		if (user.getEmailVerifiedAt() == null) {
			throw new ApiErrorException(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED",
					"Email address is not verified");
		}

		return new LoginResponse(jwtService.generateAccessToken(user), "Bearer", UserResponse.from(user));
	}

	/**
	 * Enforces which roles may be created through public registration.
	 *
	 * @param role requested registration role
	 */
	private void validatePublicRegistrationRole(Role role) {
		if (role != Role.WORKER && role != Role.FOREMAN) {
			throw new BadRequestException("Public registration supports only WORKER and FOREMAN");
		}
	}

	/**
	 * Normalizes email addresses for lookup and uniqueness checks.
	 *
	 * @param email request email
	 * @return trimmed lowercase email
	 */
}
