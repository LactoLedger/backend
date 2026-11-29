package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * ADR-0004: credential columns are read only by the login repositories, and SQL lives only in repositories.
 * ADR-0006 addendum 2 and 3 add two exceptions: StaffAccountRepository and BootstrapAdminRepository
 * (lk.lactoledger.collectioncenter) may mention credentials_hash, but only to INSERT it, never to SELECT, UPDATE or
 * DELETE.
 */
class CredentialsAccessArchTest {

	private static final Path MAIN_SOURCES = Path.of("src", "main", "java");
	private static final String COLUMN = "credentials_hash";
	private static final Set<String> LOGIN_REPOSITORIES = Set.of("StaffLoginRepository.java",
			"AggregatorLoginRepository.java", "PortalLoginRepository.java");
	private static final String AUTH_DIR = "lk/lactoledger/auth/";
	private static final String STAFF_ACCOUNT_REPOSITORY = "lk/lactoledger/collectioncenter/StaffAccountRepository.java";
	private static final String BOOTSTRAP_ADMIN_REPOSITORY = "lk/lactoledger/collectioncenter/BootstrapAdminRepository.java";
	/** The INSERT-only writers of credentials_hash (ADR-0006 addendum 2 and 3). */
	private static final Set<String> INSERT_ONLY_WRITERS = Set.of(STAFF_ACCOUNT_REPOSITORY, BOOTSTRAP_ADMIN_REPOSITORY);
	/**
	 * The login repositories, the audit-row repository for farmer_portal_session, the Inquiry read repository, the
	 * Farmer repository (ADR-0006 D4: JdbcClient for Component 2; it never touches the credential columns, see above),
	 * the two Collection Center write repositories (ADR-0006 addendum 2), and the Ledger and Intake repositories
	 * (ADR-0007; they touch no credential column), and the package-private SMS Receipt repository (Epic 7; it
	 * touches no credential column), and the scoped SMS Receipt history repository (ADR-0014 D3; it reads receipt columns only), and the aggregate report repository (ADR-0016 D5; it reads
	 * sums per Collection Center and no credential column).
	 */
	private static final Set<String> JDBC_CLIENT_USERS = Set.of("StaffLoginRepository", "AggregatorLoginRepository",
			"PortalLoginRepository", "PortalSessionRepository", "InquiryRepository", "FarmerRepository",
			"CollectionCenterRepository", "StaffAccountRepository", "BootstrapCenterRepository",
			"BootstrapAdminRepository", "StaffDirectoryRepository", "LedgerRepository",
			"IntakeRepository", "IdempotencyKeyRepository", "DisbursementRepository", "SmsReceiptRepository",
			"SmsReceiptHistoryRepository", "FarmerIntakeTrendRepository", "FarmerDisbursementTrendRepository",
			"InquiryWriteRepository", "DataSubjectRequestRepository", "OpenRequestScanRepository",
			"FarmerIntakeHistoryRepository", "FarmerDisbursementHistoryRepository", "AggregateReportRepository");

	private static Map<String, String> mainSources() throws IOException {
		Map<String, String> sources = new TreeMap<>();
		try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
			for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
				sources.put(MAIN_SOURCES.relativize(file).toString().replace('\\', '/'), Files.readString(file));
			}
		}
		return sources;
	}

	private static List<String> codeLines(String source) {
		return source.lines().filter(l -> {
			String t = l.trim();
			return !(t.startsWith("//") || t.startsWith("/*") || t.startsWith("*"));
		}).toList();
	}

	/** An INSERT-only file: it inserts, and no code line selects, updates or deletes. */
	static boolean onlyInserts(String source) {
		String code = String.join("\n", codeLines(source)).toUpperCase(Locale.ROOT);
		return code.contains("INSERT INTO") && !code.contains("SELECT") && !code.contains("UPDATE ")
				&& !code.contains("DELETE");
	}

	/**
	 * Paths (relative to src/main/java) that mention credentials_hash although they may not: only the three login
	 * repositories in the auth package, and StaffAccountRepository when it only inserts.
	 */
	static List<String> credentialColumnViolations(Map<String, String> sources) {
		return sources.entrySet().stream().filter(e -> e.getValue().contains(COLUMN)).filter(e -> {
			String path = e.getKey();
			String name = path.substring(path.lastIndexOf('/') + 1);
			boolean login = path.contains(AUTH_DIR) && LOGIN_REPOSITORIES.contains(name);
			boolean staffInsert = INSERT_ONLY_WRITERS.contains(path) && onlyInserts(e.getValue());
			return !(login || staffInsert);
		}).map(Map.Entry::getKey).toList();
	}

	// Given fixture sources that read, insert, update and merely mention the column in other places
	// When the rule is applied
	// Then only the disallowed ones are reported (so the rule can fail)
	@Test
	void reqFuncAuth1_givenFixtureSources_whenRuleApplied_thenOnlyDisallowedUsersReported() {
		String insertOnly = "jdbc.sql(\"INSERT INTO collection_center_staff (staff_id, credentials_hash) VALUES (:a, :b)\")";
		String withSelect = insertOnly + "\n jdbc.sql(\"SELECT credentials_hash FROM collection_center_staff\")";
		String withUpdate = insertOnly + "\n jdbc.sql(\"UPDATE collection_center_staff SET credentials_hash = :h\")";
		Map<String, String> sources = new TreeMap<>();
		sources.put("lk/lactoledger/auth/StaffLoginRepository.java", withSelect);
		sources.put(STAFF_ACCOUNT_REPOSITORY, insertOnly);
		sources.put("lk/lactoledger/farmer/FarmerRepository.java", withSelect);
		sources.put("lk/lactoledger/collectioncenter/CollectionCenterService.java", insertOnly);
		sources.put("lk/lactoledger/auth/AuthService.java", insertOnly);
		sources.put("lk/lactoledger/other/Clean.java", "SELECT farmer_id");
		assertThat(credentialColumnViolations(sources)).containsExactly("lk/lactoledger/auth/AuthService.java",
				"lk/lactoledger/collectioncenter/CollectionCenterService.java",
				"lk/lactoledger/farmer/FarmerRepository.java");

		sources.put(STAFF_ACCOUNT_REPOSITORY, withSelect);
		assertThat(credentialColumnViolations(sources)).contains(STAFF_ACCOUNT_REPOSITORY);
		sources.put(STAFF_ACCOUNT_REPOSITORY, withUpdate);
		assertThat(credentialColumnViolations(sources)).contains(STAFF_ACCOUNT_REPOSITORY);
		sources.put(STAFF_ACCOUNT_REPOSITORY, "// SELECT credentials_hash is never read here\n" + insertOnly);
		assertThat(credentialColumnViolations(sources)).doesNotContain(STAFF_ACCOUNT_REPOSITORY);

		sources.put(BOOTSTRAP_ADMIN_REPOSITORY, insertOnly);
		assertThat(credentialColumnViolations(sources)).doesNotContain(BOOTSTRAP_ADMIN_REPOSITORY);
		sources.put(BOOTSTRAP_ADMIN_REPOSITORY, withSelect);
		assertThat(credentialColumnViolations(sources)).contains(BOOTSTRAP_ADMIN_REPOSITORY);
	}

	// Given the main sources
	// When searching for the credential columns
	// Then only the three login repositories (auth) and the two INSERT-only writers mention them
	@Test
	void reqFuncAuth1_givenMainSources_whenSearchingCredentialColumns_thenOnlyLoginRepositoriesAndStaffInsert()
			throws IOException {
		Map<String, String> sources = mainSources();
		assertThat(credentialColumnViolations(sources)).isEmpty();
		assertThat(sources.entrySet().stream().filter(e -> e.getValue().contains(COLUMN)).map(Map.Entry::getKey)
				.map(k -> k.substring(k.lastIndexOf('/') + 1)).toList())
				.containsExactlyInAnyOrder("StaffLoginRepository.java", "AggregatorLoginRepository.java",
						"PortalLoginRepository.java", "StaffAccountRepository.java", "BootstrapAdminRepository.java");
	}

	// Given the main classes
	// When looking for users of JdbcClient
	// Then only the login repositories, the portal session, Inquiry, Farmer and Collection Center repositories depend on it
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
