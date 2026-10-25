package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.StaffRole;
import lk.lactoledger.auth.UsernameLoginRequest;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** No Spring context, no database: repositories are mocks, the encoder is a recording fake (role annotations not exercised). Traceability (SRS Appendix F): TC-BB-FARMCC-05, TC-BB-FARMCC-06. */
class CollectionCenterServiceTest {

	private static final String PASSWORD = "Correct-Horse-9";

	/** Records every call, and whether a transaction was active when it ran. */
	static class RecordingEncoder implements PasswordEncoder {
		final List<String> encoded = new ArrayList<>();
		final List<Boolean> transactionActive = new ArrayList<>();

		@Override
		public String encode(CharSequence raw) {
			encoded.add(raw.toString());
			transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
			return "encoded-hash";
		}

		@Override
		public boolean matches(CharSequence raw, String encodedPassword) {
			return false;
		}
	}

	private final CallerScope scope = new CenterScope("center-X");
	private CollectionCenterRepository centers;
	private StaffAccountRepository staffAccounts;
	private RecordingEncoder encoder;
	private CollectionCenterService service;

	@BeforeEach
	void setUp() {
		centers = mock(CollectionCenterRepository.class);
		staffAccounts = mock(StaffAccountRepository.class);
		encoder = new RecordingEncoder();
		service = new CollectionCenterService(centers, staffAccounts, mock(StaffDirectoryRepository.class), encoder);
		when(staffAccounts.insert(any(), any())).thenReturn("staff-1");
	}

	private StaffAccountView create(String centerId, String username, String password, StaffRole role) {
		return service.createStaffAccount(scope, centerId, username, password, role);
	}

	// ---- FARMCC.5 / TC-BB-FARMCC-05 -----------------------------------------------------------------------------------------

	// Given name and region boundaries (150/151 and 100/101), and null, blank and whitespace-only values
	// When a Collection Center is created
	// Then the boundary values are accepted trimmed, and the rest is rejected as invalid with nothing stored
	@Test
	void reqFuncFarmcc5_givenNameAndRegionBoundaries_whenCreating_thenLimitAcceptedAndOverOrBlankRejected() {
		when(centers.insert(any(), any(), any())).thenReturn(new CollectionCenter("id", "n", "r", DisbursementFrequency.MONTHLY));

		service.createCollectionCenter(scope, " " + "n".repeat(150) + " ", "r".repeat(100));
		verify(centers).insert(scope, "n".repeat(150), "r".repeat(100));

		assertThatThrownBy(() -> service.createCollectionCenter(scope, "n".repeat(151), "r"))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.createCollectionCenter(scope, "n", "r".repeat(101)))
				.isInstanceOf(InvalidRequestException.class);
		for (String bad : new String[] { null, "", "   ", "\t\n" }) {
			assertThatThrownBy(() -> service.createCollectionCenter(scope, bad, "region"))
					.isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> service.createCollectionCenter(scope, "name", bad))
					.isInstanceOf(InvalidRequestException.class);
		}
	}

	// ---- FARMCC.6 / TC-BB-FARMCC-06 -----------------------------------------------------------------------------------------

	// Given a path center that is not the caller's, an unknown id, and null
	// When a staff account is created
	// Then ResourceNotFoundException, the encoder is never called and the repository is never touched
	@Test
	void reqFuncFarmcc6_givenOtherOrUnknownCenterInPath_whenCreating_then404WithoutHashingOrInsert() {
		for (String path : new String[] { "center-Y", "unknown", "", null }) {
			assertThatThrownBy(() -> create(path, "newstaff", PASSWORD, StaffRole.STAFF))
					.isInstanceOf(ResourceNotFoundException.class);
		}
		assertThat(encoder.encoded).isEmpty();
		verifyNoInteractions(staffAccounts);
	}

	// Given the caller's own center, a valid username and password
	// When a staff account is created
	// Then the repository gets the same scope and the encoded hash (never the plain password), and the view has no hash
	@Test
	void reqFuncFarmcc6_givenOwnCenter_whenCreating_thenScopeAndHashPassedDownNeverPassword() {
		StaffAccountView view = create("center-X", "newstaff", PASSWORD, StaffRole.ADMIN);

		ArgumentCaptor<NewStaffAccount> captured = ArgumentCaptor.forClass(NewStaffAccount.class);
		verify(staffAccounts).insert(org.mockito.ArgumentMatchers.same(scope), captured.capture());
		assertThat(captured.getValue().credentialsHash()).isEqualTo("encoded-hash");
		assertThat(captured.getValue().username()).isEqualTo("newstaff");
		assertThat(captured.getValue().role()).isEqualTo(StaffRole.ADMIN);
		assertThat(captured.getValue().toString()).doesNotContain("encoded-hash", "newstaff");
		assertThat(encoder.encoded).containsExactly(PASSWORD);
		assertThat(view).isEqualTo(new StaffAccountView("staff-1", "newstaff", StaffRole.ADMIN, "center-X"));
	}

	// Given usernames of 1, 50 and 51 characters, with a space, empty, and null
	// When a staff account is created
	// Then 1 and 50 are accepted and the rest is rejected as invalid
	@Test
	void reqFuncFarmcc6_givenUsernameBoundaries_whenCreating_thenOneToFiftyNonSpaceAccepted() {
		create("center-X", "a", PASSWORD, StaffRole.STAFF);
		create("center-X", "a".repeat(50), PASSWORD, StaffRole.STAFF);
		for (String bad : new String[] { "a".repeat(51), "has space", " lead", "trail ", "", null, "new\nline" }) {
			assertThatThrownBy(() -> create("center-X", bad, PASSWORD, StaffRole.STAFF))
					.isInstanceOf(InvalidRequestException.class);
		}
	}

	// Given passwords of 7 and 8 characters, 72 and 73 bytes, a multi-byte one over 72 bytes but under 72
	//       characters, blank, null, and a null role
	// When a staff account is created
	// Then 8 characters and 72 bytes are accepted, everything else is rejected before any hashing
	@Test
	void reqFuncFarmcc6_givenPasswordBoundaries_whenCreating_thenEightCharsTo72BytesAccepted() {
		create("center-X", "u1", "1234567" + "8", StaffRole.STAFF);
		create("center-X", "u2", "p".repeat(72), StaffRole.STAFF);
		int accepted = encoder.encoded.size();

		String multiByte = "é".repeat(40); // 40 characters, 80 bytes
		for (String bad : new String[] { "1234567", "p".repeat(73), multiByte, "        ", "", null }) {
			assertThatThrownBy(() -> create("center-X", "u3", bad, StaffRole.STAFF))
					.isInstanceOf(InvalidRequestException.class);
		}
		assertThatThrownBy(() -> create("center-X", "u3", PASSWORD, null)).isInstanceOf(InvalidRequestException.class);
		assertThat(encoder.encoded).hasSize(accepted);
	}

	// Given the encoder records whether a transaction is active
	// When a staff account is created
	// Then the hash was computed with no transaction active (ADR-0005, H4)
	@Test
	void reqFuncFarmcc6_givenRecordingEncoder_whenCreating_thenHashComputedOutsideAnyTransaction() {
		create("center-X", "newstaff", PASSWORD, StaffRole.STAFF);
		assertThat(encoder.transactionActive).containsExactly(false);
	}

	// Given a username the service accepts
	// When it is validated as a login request
	// Then it passes too (one shared pattern), and a rejected one fails there as well
	@Test
	void reqFuncAuth1_givenUsernamesAcceptedByService_whenValidatedAsLogin_thenSameVerdict() {
		Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
		for (String username : Set.of("a", "a".repeat(50), "Admin.X-1", "x_y")) {
			create("center-X", username, PASSWORD, StaffRole.STAFF);
			assertThat(validator.validate(new UsernameLoginRequest(username, PASSWORD))).isEmpty();
		}
		for (String username : Set.of("a".repeat(51), "has space")) {
			assertThatThrownBy(() -> create("center-X", username, PASSWORD, StaffRole.STAFF))
					.isInstanceOf(InvalidRequestException.class);
			assertThat(validator.validate(new UsernameLoginRequest(username, PASSWORD))).isNotEmpty();
		}
	}
}
