package lk.lactoledger.notification;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Wiring for the SMS gateway seam (SRS 4.4). */
@Configuration
@EnableConfigurationProperties({ TextitProperties.class, SmsCostProperties.class })
public class NotificationConfig {

	@Bean
	SmsCostEstimator smsCostEstimator(SmsCostProperties properties) {
		return new SmsCostEstimator(properties);
	}

	@Bean(destroyMethod = "close")
	SmsGatewayClient smsGatewayClient(TextitProperties properties, ObjectProvider<RestClient.Builder> builders) {
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER) // the API key is never re-sent
						.connectTimeout(Duration.ofMillis(properties.connectTimeoutMillis())).build());
		requestFactory.setReadTimeout(Duration.ofMillis(properties.readTimeoutMillis()));
		RestClient restClient = builders.getIfAvailable(RestClient::builder).requestFactory(requestFactory).build();
		return new TextitSmsGatewayClient(restClient, properties);
	}
}
