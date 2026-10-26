package lk.lactoledger.notification;

import java.net.http.HttpClient;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Wiring for the SMS gateway seam (SRS 4.4). */
@Configuration
@EnableConfigurationProperties({ NotifyProperties.class, SmsCostProperties.class })
public class NotificationConfig {

	private static final Logger log = LoggerFactory.getLogger(NotificationConfig.class);

	@Bean
	SmsCostEstimator smsCostEstimator(SmsCostProperties properties) {
		return new SmsCostEstimator(properties);
	}

	@Bean(destroyMethod = "close")
	SmsGatewayClient smsGatewayClient(NotifyProperties properties, ObjectProvider<RestClient.Builder> builders) {
		if ("NotifyDEMO".equalsIgnoreCase(properties.senderId())) {
			log.warn("Notify.lk sender id is NotifyDEMO, which must not carry OTP or financial content; "
					+ "SMS Receipts contain a balance");
		}
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER) // the api_key is never re-posted
						.connectTimeout(Duration.ofMillis(properties.connectTimeoutMillis())).build());
		requestFactory.setReadTimeout(Duration.ofMillis(properties.readTimeoutMillis()));
		RestClient restClient = builders.getIfAvailable(RestClient::builder).requestFactory(requestFactory).build();
		return new NotifyLkSmsGatewayClient(restClient, properties);
	}
}
