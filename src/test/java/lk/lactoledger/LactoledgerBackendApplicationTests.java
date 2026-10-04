package lk.lactoledger;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "lactoledger.cors.allowed-origins=http://localhost:5173")
class LactoledgerBackendApplicationTests {

	@Test
	void contextLoads() {
	}

}
