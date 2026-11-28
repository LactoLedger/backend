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
 * Opt-in test against the REAL textit.biz (evidence for TBD-14 and TBD-26). Skipped in every normal run and in CI.
 * <p>
 * It costs real credit (two real SMS). Run it with {@code TEXTIT_LIVE_TEST=true} plus {@code TEXTIT_API_KEY} and
 * {@code TEXTIT_LIVE_TO} (a test number, never committed), all from the environment. It prints only elapsed times,
 * success flags and the failure detail of the wrong-key call.
 */
@EnabledIfEnvironmentVariable(named = "TEXTIT_LIVE_TEST", matches = "true")
class TextitLiveGatewayTest {

	private static final String SINHALA = "සුභ දවසක්";

	private static String env(String name) {
		String value = System.getenv(name);
		assertThat(value).as("environment variable " + name + " must be set").isNotBlank();
		return value;
	}

	/** Production base URL and timeouts, read from application.yml (literal values there). */
	private static TextitProperties properties(String apiKey) {
		YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
		yaml.setResources(new ClassPathResource("application.yml"));
		Properties yml = yaml.getObject();
		return new TextitProperties(apiKey, yml.getProperty("lactoledger.textit.base-url"),
				Integer.parseInt(yml.getProperty("lactoledger.textit.connect-timeout-millis")),
				Integer.parseInt(yml.getProperty("lactoledger.textit.read-timeout-millis")));
	}

	private static SmsGatewayClient client(TextitProperties properties) {
		return new NotificationConfig().smsGatewayClient(properties,
				new DefaultListableBeanFactory().getBeanProvider(RestClient.Builder.class));
	}

	private static long elapsedMillis(long startedNanos) {
		return (System.nanoTime() - startedNanos) / 1_000_000;
	}

	// Given the real gateway and a real key from the environment
	// When an ASCII message, a Sinhala message, and a message with a wrong key are sent
	// Then the first two succeed, the third fails, and the timings and the failure detail are printed
	@Test
	void reqFuncSms7_givenRealGateway_whenSent_thenSuccessSinhalaSuccessAndWrongKeyFailure() {
		String to = env("TEXTIT_LIVE_TO");
		SmsGatewayClient real = client(properties(env("TEXTIT_API_KEY")));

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
		System.out.println("LIVE sinhala: success=" + sinhala.isSuccess() + ", " + sinhalaMs + " ms");
		System.out.println("LIVE wrong key: success=" + wrongKey.isSuccess() + ", " + wrongKeyMs + " ms, detail="
				+ wrongKey.detail());
		assertThat(ascii.isSuccess()).isTrue();
		assertThat(sinhala.isSuccess()).isTrue();
		assertThat(wrongKey.isSuccess()).isFalse();
	}
}
