package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

/** The shipped application.yml points the SMS gateway at textit.biz (not Notify.lk). */
class TextitBaseUrlContractTest {

	// Given the application.yml on the classpath
	// When lactoledger.textit.base-url is read
	// Then it is exactly https://api.textit.biz/
	@Test
	void reqFuncSms7_givenClasspathApplicationYml_whenBaseUrlRead_thenTextitBiz() {
		YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
		yaml.setResources(new ClassPathResource("application.yml"));
		Properties properties = yaml.getObject();

		assertThat(properties).isNotNull();
		assertThat(properties.getProperty("lactoledger.textit.base-url")).isEqualTo("https://api.textit.biz/");
	}
}
