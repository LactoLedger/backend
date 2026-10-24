package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.client.RestClient;

/**
 * Opt-in test against the REAL Notify.lk (evidence for ASSUMPTIONS A1 and A3, TBD-14 and TBD-15). Skipped in every
 * normal run and in CI.
 * <p>
 * It costs about LKR 0.90 per SMS (two real SMS) and needs a real sender id: NotifyDEMO must not carry financial
 * content. Run it with {@code NOTIFY_LK_LIVE_TEST=true} plus {@code NOTIFY_LK_USER_ID}, {@code NOTIFY_LK_API_KEY},
 * {@code NOTIFY_LK_SENDER_ID} and {@code NOTIFY_LK_LIVE_TO} (a test number, never committed), all from the
 * environment. It prints only elapsed times, success flags and the failure detail of the wrong-key call. Paste the
 * output into ADR-0009 only after review.
 */
@EnabledIfEnvironmentVariable(named = "NOTIFY_LK_LIVE_TEST", matches = "true")
class NotifyLkLiveGatewayTest {

	private static final String SINHALA = "සුභ දවසක්";

	private static String env(String name) {
		String value = System.getenv(name);
		assertThat(value).as("environment variable " + name + " must be set").isNotBlank();
		return value;
	}

	/** Production base URL and timeouts, read from application.yml (literal values there). */
	private static NotifyProperties properties(String apiKey) {
		YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
		yaml.setResources(new ClassPathResource("application.yml"));
		Properties yml = yaml.getObject();
		return new NotifyProperties(env("NOTIFY_LK_USER_ID"), apiKey, env("NOTIFY_LK_SENDER_ID"),
				yml.getProperty("lactoledger.notify.base-url"),
				Integer.parseInt(yml.getProperty("lactoledger.notify.connect-timeout-millis")),
				Integer.parseInt(yml.getProperty("lactoledger.notify.read-timeout-millis")));
	}

	private static SmsGatewayClient client(NotifyProperties properties) {
		return new NotificationConfig().smsGatewayClient(properties,
				new DefaultListableBeanFactory().getBeanProvider(RestClient.Builder.class));
	}

	private static long elapsedMillis(long startedNanos) {
		return (System.nanoTime() - startedNanos) / 1_000_000;
	}

	// Given the real gateway and real credentials from the environment
	// When an ASCII message, a Sinhala message, and a message with a wrong api key are sent
	// Then the first two succeed, the third fails, and the timings and the real failure shape are printed
	@Test
	void reqFuncSms7_givenRealGateway_whenSent_thenSuccessUnicodeSuccessAndWrongKeyFailureShape() {
		String to = env("NOTIFY_LK_LIVE_TO");
		SmsGatewayClient real = client(properties(env("NOTIFY_LK_API_KEY")));

		long t1 = System.nanoTime();
		SmsDispatchResult ascii = real.send(to, "LactoLedger live test");
		long asciiMs = elapsedMillis(t1);
		long t2 = System.nanoTime();
		SmsDispatchResult sinhala = real.send(to, "LactoLedger: " + SINHALA);
		long sinhalaMs = elapsedMillis(t2);
		long t3 = System.nanoTime();
		SmsDispatchResult wrongKey = client(properties("invalid-key")).send(to, "LactoLedger live test");
		long wrongKeyMs = elapsedMillis(t3);

		System.out.println("LIVE ascii: success=" + ascii.isSuccess() + ", " + asciiMs + " ms");
		System.out.println("LIVE sinhala (type=unicode): success=" + sinhala.isSuccess() + ", " + sinhalaMs + " ms");
		System.out.println("LIVE wrong key: success=" + wrongKey.isSuccess() + ", " + wrongKeyMs + " ms, detail="
				+ wrongKey.detail());
		assertThat(ascii.isSuccess()).isTrue();
		assertThat(sinhala.isSuccess()).isTrue();
		assertThat(wrongKey.isSuccess()).isFalse();
	}
}
