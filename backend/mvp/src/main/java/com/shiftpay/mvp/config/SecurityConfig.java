package com.shiftpay.mvp.config;

import com.shiftpay.mvp.security.AuthenticationErrorWriter;
import com.shiftpay.mvp.security.JwtAuthenticationEntryPoint;
import com.shiftpay.mvp.security.JwtAuthenticationFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Defines HTTP security rules for the stateless JWT-protected backend API.
 *
 * <p>Public routes are limited to health, authentication, and Swagger/OpenAPI endpoints. Business endpoints keep
 * role-based access checks and are authenticated through {@link JwtAuthenticationFilter}.</p>
 */
@Configuration
public class SecurityConfig {

	/**
	 * Creates the Spring Security filter chain for the REST API.
	 *
	 * @param http Spring Security HTTP builder
	 * @param jwtAuthenticationFilter filter that reads and validates Bearer JWT tokens
	 * @param jwtAuthenticationEntryPoint entry point used when authentication is missing or invalid
	 * @param authenticationErrorWriter writer for JSON authentication and authorization errors
	 * @return configured stateless security filter chain
	 * @throws Exception if Spring Security cannot build the filter chain
	 */
	@Bean
	SecurityFilterChain securityFilterChain(
			HttpSecurity http,
			JwtAuthenticationFilter jwtAuthenticationFilter,
			JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint,
			AuthenticationErrorWriter authenticationErrorWriter
	) throws Exception {
		RequestMatcher errorEndpointDispatch = request ->
				request.getDispatcherType() == DispatcherType.ERROR
						&& (request.getContextPath() + "/error").equals(request.getRequestURI());
		RequestMatcher weeklySummary = PathPatternRequestMatcher.withDefaults()
				.matcher("/api/v1/me/weekly-summary");
		return http
				.headers(headers -> headers.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(
						weeklySummary, (request, response) -> response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store"))))
				.csrf(AbstractHttpConfigurer::disable)
				.httpBasic(AbstractHttpConfigurer::disable)
				.formLogin(AbstractHttpConfigurer::disable)
				.sessionManagement((sessions) -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.exceptionHandling((exceptions) -> exceptions
						.authenticationEntryPoint(jwtAuthenticationEntryPoint)
						.accessDeniedHandler((request, response, exception) ->
								authenticationErrorWriter.writeForbidden(request, response, "Forbidden")))
				.authorizeHttpRequests((requests) -> requests
						.requestMatchers(errorEndpointDispatch).permitAll()
						.requestMatchers(HttpMethod.GET, "/api/v1/health").permitAll()
						.requestMatchers(HttpMethod.GET, "/v3/api-docs").permitAll()
						.requestMatchers(HttpMethod.GET, "/v3/api-docs/**").permitAll()
						.requestMatchers(HttpMethod.GET, "/swagger-ui.html").permitAll()
						.requestMatchers(HttpMethod.GET, "/swagger-ui/**").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/v1/auth/register").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/v1/auth/password-reset/request").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/v1/auth/password-reset/confirm").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/v1/auth/email-verification/confirm").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/v1/auth/email-verification/resend").permitAll()
						.requestMatchers(HttpMethod.PUT, "/api/v1/users/me")
						.hasAnyRole("WORKER", "FOREMAN")
						.requestMatchers("/api/v1/users/me/email-change/**")
						.hasAnyRole("WORKER", "FOREMAN")
						.requestMatchers(HttpMethod.GET, "/api/v1/users/me/email-change")
						.hasAnyRole("WORKER", "FOREMAN")
						.requestMatchers(HttpMethod.POST, "/api/v1/users/me/email-change")
						.hasAnyRole("WORKER", "FOREMAN")
						.requestMatchers(HttpMethod.DELETE, "/api/v1/users/me/email-change")
						.hasAnyRole("WORKER", "FOREMAN")
						.requestMatchers(HttpMethod.PUT, "/api/v1/users/me/password")
						.hasAnyRole("WORKER", "FOREMAN")
						.requestMatchers(HttpMethod.POST, "/api/v1/companies").hasRole("FOREMAN")
						.requestMatchers(HttpMethod.POST, "/api/v1/companies/join").hasRole("WORKER")
						.requestMatchers(HttpMethod.GET, "/api/v1/me/company").hasRole("FOREMAN")
						.requestMatchers(HttpMethod.PUT, "/api/v1/me/company").hasRole("FOREMAN")
						.requestMatchers(HttpMethod.GET, "/api/v1/me/pay-policy").hasRole("FOREMAN")
						.requestMatchers(HttpMethod.PUT, "/api/v1/me/pay-policy").hasRole("FOREMAN")
						.requestMatchers(HttpMethod.GET, "/api/v1/me/pay-policy/versions").hasRole("FOREMAN")
						.requestMatchers(weeklySummary).hasRole("WORKER")
						.requestMatchers(HttpMethod.GET, "/api/v1/me/payable-attendances").hasRole("WORKER")
						.requestMatchers(HttpMethod.POST, "/api/v1/me/payout-requests/preview")
						.hasRole("WORKER")
						.requestMatchers(HttpMethod.POST, "/api/v1/me/payout-requests").hasRole("WORKER")
						.requestMatchers(HttpMethod.GET, "/api/v1/me/payout-requests").hasRole("WORKER")
						.requestMatchers(HttpMethod.GET, "/api/v1/me/managed-payout-requests")
						.hasRole("FOREMAN")
						.requestMatchers(HttpMethod.POST,
								"/api/v1/me/managed-payout-requests/{requestId}/approve")
						.hasRole("FOREMAN")
						.requestMatchers(HttpMethod.GET, "/api/v1/me/managed-shifts")
						.hasAnyRole("FOREMAN", "ADMIN")
						.requestMatchers(HttpMethod.GET, "/api/v1/me/managed-shifts/page")
						.hasAnyRole("FOREMAN", "ADMIN")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts/join").hasRole("WORKER")
						.requestMatchers(HttpMethod.POST,
								"/api/v1/shifts/{shiftId}/attendance/{attendanceId}/approve")
						.hasAnyRole("FOREMAN", "ADMIN")
						.requestMatchers(HttpMethod.GET, "/api/v1/shifts/{shiftId}/attendance")
						.hasAnyRole("FOREMAN", "ADMIN")
						.requestMatchers(HttpMethod.GET, "/api/v1/shifts/{shiftId}/summary")
						.hasAnyRole("FOREMAN", "ADMIN")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts").hasRole("FOREMAN")
						.requestMatchers(HttpMethod.GET, "/api/v1/shifts/{shiftId}").hasAnyRole("FOREMAN", "ADMIN")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts/{shiftId}/start")
						.hasRole("FOREMAN")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts/{shiftId}/cancel")
						.hasRole("FOREMAN")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts/{shiftId}/discard")
						.hasRole("FOREMAN")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts/{shiftId}/pauses/me/start")
						.hasAnyRole("FOREMAN", "WORKER")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts/{shiftId}/pauses/me/end")
						.hasAnyRole("FOREMAN", "WORKER")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts/{shiftId}/pauses/all/start")
						.hasRole("FOREMAN")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts/{shiftId}/pauses/all/end")
						.hasRole("FOREMAN")
						.requestMatchers(HttpMethod.POST, "/api/v1/shifts/{shiftId}/close")
						.hasRole("FOREMAN")
						.anyRequest().authenticated())
				.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
				.build();
	}

	/**
	 * Provides BCrypt password hashing for user registration and login checks.
	 *
	 * @return BCrypt password encoder used by authentication services
	 */
	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

}
