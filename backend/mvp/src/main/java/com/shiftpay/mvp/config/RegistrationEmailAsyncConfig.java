package com.shiftpay.mvp.config;

import com.shiftpay.mvp.service.RegistrationEmailExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class RegistrationEmailAsyncConfig {
	@Bean
	RegistrationEmailExecutor registrationEmailExecutor() {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setThreadNamePrefix("registration-email-");
		executor.setCorePoolSize(2);
		executor.setMaxPoolSize(4);
		executor.setQueueCapacity(100);
		executor.initialize();
		return executor::execute;
	}
}
