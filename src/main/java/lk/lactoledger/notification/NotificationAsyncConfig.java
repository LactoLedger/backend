package lk.lactoledger.notification;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * The executor that keeps SMS dispatch off the request threads (REQ-FUNC-SMS.3, REQ-NF-PERF-1.2, REQ-NF-SCAL-6.3).
 * The queue is unbounded on purpose: a rejected task after the Intake committed could surface as a 500 on a committed
 * Intake (REQ-FUNC-SMS.7).
 * ASSUMPTION A1, TBD-15: the sizing (2 threads) is a placeholder until the morning-rush target is decided.
 */
@Configuration
@EnableAsync
public class NotificationAsyncConfig {

	@Bean(name = "notificationExecutor")
	ThreadPoolTaskExecutor notificationExecutor() {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(2);
		executor.setMaxPoolSize(2);
		executor.setThreadNamePrefix("sms-");
		executor.setWaitForTasksToCompleteOnShutdown(true);
		executor.setAwaitTerminationSeconds(30);
		return executor;
	}
}
