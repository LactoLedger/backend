package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** Pins the executor decision (ADR-0009 D1). */
class NotificationAsyncConfigTest {

	// Given the notification executor bean method
	// When the executor is built
	// Then it has 2 threads, the "sms-" prefix, an unbounded queue (a task is never rejected after commit,
	//      REQ-FUNC-SMS.7) and finishes queued tasks on shutdown
	// TBD-15: placeholder sizing; if this changes, ADR-0009 D1 changes.
	@Test
	void reqFuncSms7_givenExecutorBean_whenBuilt_thenSizingQueueAndShutdownAsDecided() {
		ThreadPoolTaskExecutor executor = new NotificationAsyncConfig().notificationExecutor();
		executor.initialize();
		try {
			assertThat(executor.getCorePoolSize()).isEqualTo(2);
			assertThat(executor.getMaxPoolSize()).isEqualTo(2);
			assertThat(executor.getThreadNamePrefix()).isEqualTo("sms-");
			assertThat(executor.getThreadPoolExecutor().getQueue().remainingCapacity()).isEqualTo(Integer.MAX_VALUE);
			assertThat(executor).hasFieldOrPropertyWithValue("waitForTasksToCompleteOnShutdown", true);
		}
		finally {
			executor.shutdown();
		}
	}
}
