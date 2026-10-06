package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/** ADR-0004: credential columns are read only by the login repositories, and SQL lives only in repositories. */
class CredentialsAccessArchTest {

	private static final Path MAIN_SOURCES = Path.of("src", "main", "java");
	private static final Set<String> LOGIN_REPOSITORIES = Set.of("StaffLoginRepository.java",
			"AggregatorLoginRepository.java", "PortalLoginRepository.java");
	/**
	 * The login repositories, the audit-row repository for farmer_portal_session, the Inquiry read repository, and the
	 * Farmer repository (ADR-0006 D4: JdbcClient for Component 2; it never touches the credential columns, see above).
	 */
	private static final Set<String> JDBC_CLIENT_USERS = Set.of("StaffLoginRepository", "AggregatorLoginRepository",
			"PortalLoginRepository", "PortalSessionRepository", "InquiryRepository", "FarmerRepository");

	private static List<Path> sourcesMentioning(String text) throws IOException {
		try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
			return files.filter(f -> f.toString().endsWith(".java")).filter(f -> contains(f, text)).toList();
		}
	}

	private static boolean contains(Path file, String text) {
		try {
			return Files.readString(file).contains(text);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	// Given the main sources
	// When searching for the credential columns
	// Then only the three login repositories in lk.lactoledger.auth mention them
	@Test
	void reqFuncAuth1_givenMainSources_whenSearchingCredentialColumns_thenOnlyLoginRepositories() throws IOException {
		List<String> mentioning = sourcesMentioning("credentials_hash").stream()
				.map(f -> f.getFileName().toString()).toList();
		assertThat(mentioning).containsExactlyInAnyOrderElementsOf(LOGIN_REPOSITORIES);
		assertThat(sourcesMentioning("credentials_hash")).allMatch(f -> f.toString().replace('\\', '/')
				.contains("lk/lactoledger/auth/"));
	}

	// Given the main classes
	// When looking for users of JdbcClient
	// Then only the login repositories, the portal session, Inquiry and Farmer repositories depend on it
	@Test
	void reqFuncAuth1_givenMainClasses_whenLookingForJdbcClientUsers_thenOnlyAuthRepositories() {
		JavaClasses main = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
		List<String> users = main.stream()
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().isAssignableTo(JdbcClient.class)))
				.map(JavaClass::getSimpleName).filter(n -> !n.isEmpty()).toList();
		assertThat(users).isNotEmpty().allMatch(JDBC_CLIENT_USERS::contains);
	}
}
