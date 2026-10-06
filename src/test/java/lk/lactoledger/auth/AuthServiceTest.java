package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionOperations;

/** No Spring context, no database: repositories are mocks, the encoder and token provider are real. */
class AuthServiceTest {

	private static final String PASSWORD = "correct-password-1";
	private static final String FAKE_REAL_HASH_MARKER = "real-hash";

	private final PasswordEncoder realEncoder = new BCryptPasswordEncoder(4);
	private final String realHash = realEncoder.encode(PASSWORD);

	private PasswordEncoder encoder;
	private DummyHash dummy;
	private JwtTokenProvider tokens;
	private StaffLoginRepository staff;
	private AggregatorLoginRepository aggregators;
	private PortalLoginRepository portal;
	private PortalSessionRepository sessions;
	private AuthService service;

	@BeforeEach
	void setUp() {
		encoder = spy(realEncoder);
		dummy = new DummyHash(encoder);
		tokens = new JwtTokenProvider(new JwtProperties("fake-auth-service-test-secret-32-bytes!!", 60),
				Clock.systemUTC());
		staff = mock(StaffLoginRepository.class);
		aggregators = mock(AggregatorLoginRepository.class);
		portal = mock(PortalLoginRepository.class);
		sessions = mock(PortalSessionRepository.class);
		service = new AuthService(staff, aggregators, portal, sessions, tokens, encoder, dummy,
				TransactionOperations.withoutTransaction());
		org.mockito.Mockito.clearInvocations(encoder);
	}

	private AuthenticatedPrincipal principalOf(LoginResponse response) {
		return tokens.validate(response.token());
	}

	// ---- AUTH.1: staff ------------------------------------------------------------------------------------

	// Given a STAFF row and an ADMIN row for Collection Center X
	// When each logs in with the right password
	// Then the token validates to the mapped role, the staff id and that center only
	@Test
	void reqFuncAuth1_givenStaffAndAdminRows_whenCorrectPassword_thenTokenHasMappedRoleAndCenter() {
		when(staff.findByUsername("sam")).thenReturn(Optional.of(
				new StaffLoginRepository.Row("staff-1", "center-X", "STAFF", realHash)));
		when(staff.findByUsername("ada")).thenReturn(Optional.of(
				new StaffLoginRepository.Row("staff-2", "center-X", "ADMIN", realHash)));

		LoginResponse sam = service.authenticateStaff("sam", PASSWORD);
		LoginResponse ada = service.authenticateStaff("ada", PASSWORD);

		assertThat(principalOf(sam)).isEqualTo(
				new AuthenticatedPrincipal("staff-1", Role.COLLECTION_CENTER_STAFF, "center-X", null));
		assertThat(principalOf(ada)).isEqualTo(
				new AuthenticatedPrincipal("staff-2", Role.COLLECTION_CENTER_ADMIN, "center-X", null));
		assertThat(sam.role()).isEqualTo("COLLECTION_CENTER_STAFF");
		assertThat(sam.tokenType()).isEqualTo("Bearer");
	}

	// Given a staff row
	// When the password is wrong, or the username is unknown
	// Then InvalidCredentialsException with the username message, and exactly one comparison each time
	@Test
	void reqFuncAuth1_givenWrongPasswordOrUnknownUsername_whenStaffLogin_thenSameFailureAndOneComparison() {
		when(staff.findByUsername("sam")).thenReturn(Optional.of(
				new StaffLoginRepository.Row("staff-1", "center-X", "STAFF", realHash)));
		when(staff.findByUsername("ghost")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.authenticateStaff("sam", "wrong"))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid username or password");
		assertThatThrownBy(() -> service.authenticateStaff("ghost", PASSWORD))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid username or password");
		verify(encoder, times(2)).matches(anyString(), anyString());
		verify(encoder).matches("wrong", realHash);
		verify(encoder).matches(PASSWORD, dummy.value());
	}

	// ---- AUTH.4: aggregator -------------------------------------------------------------------------------

	// Given an Aggregator Management identity
	// When it logs in with the right and with a wrong password, and an unknown username tries
	// Then success gives a token with neither claim; both failures give the same exception
	@Test
	void reqFuncAuth4_givenAggregatorIdentity_whenLogins_thenNeitherClaimOnSuccessSameFailureOtherwise() {
		when(aggregators.findByUsername("agg")).thenReturn(Optional.of(
				new AggregatorLoginRepository.Row("official-1", realHash)));
		when(aggregators.findByUsername("ghost")).thenReturn(Optional.empty());

		assertThat(principalOf(service.authenticateAggregatorManagement("agg", PASSWORD))).isEqualTo(
				new AuthenticatedPrincipal("official-1", Role.AGGREGATOR_MANAGEMENT, null, null));
		assertThatThrownBy(() -> service.authenticateAggregatorManagement("agg", "wrong"))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid username or password");
		assertThatThrownBy(() -> service.authenticateAggregatorManagement("ghost", PASSWORD))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid username or password");
		verify(encoder, times(3)).matches(anyString(), anyString());
	}

	// ---- AUTH.2: Farmer Portal ----------------------------------------------------------------------------

	// Given a SMARTPHONE Farmer with a portal hash
	// When the right password is used
	// Then a farmerId-only token is issued and one session row is stored with the token's SHA-256, not the token
	@Test
	void reqFuncAuth2_givenSmartphoneFarmer_whenCorrectPassword_thenFarmerOnlyTokenAndFingerprintSession() {
		when(portal.findByMobileNumber("0711111111")).thenReturn(Optional.of(
				new PortalLoginRepository.Row("farmer-1", PhoneType.SMARTPHONE)));
		when(portal.findPortalCredentialsHash("farmer-1")).thenReturn(Optional.of(realHash));

		LoginResponse response = service.authenticateFarmerPortal("0711111111", PASSWORD);

		assertThat(principalOf(response)).isEqualTo(
				new AuthenticatedPrincipal("farmer-1", Role.FARMER, null, "farmer-1"));
		ArgumentCaptor<String> stored = ArgumentCaptor.forClass(String.class);
		ArgumentCaptor<java.time.Instant> expiry = ArgumentCaptor.forClass(java.time.Instant.class);
		verify(sessions).insert(anyString(), eq("farmer-1"), stored.capture(), expiry.capture());
		assertThat(stored.getValue()).isEqualTo(TokenFingerprint.sha256Hex(response.token()))
				.isNotEqualTo(response.token()).hasSize(64);
		assertThat(expiry.getValue().toString()).isEqualTo(response.expiresAt());
	}

	// Given a FEATURE_PHONE Farmer that even has a hash in the row
	// When any password is tried
	// Then the portal hash is never fetched, the encoder only sees the dummy hash, and no session is stored
	@Test
	void reqFuncAuth2_givenFeaturePhoneFarmer_whenLogin_thenRealHashNeverLoadedOrCompared() {
		when(portal.findByMobileNumber("0722222222")).thenReturn(Optional.of(
				new PortalLoginRepository.Row("farmer-2", PhoneType.FEATURE_PHONE)));
		when(portal.findPortalCredentialsHash("farmer-2")).thenReturn(Optional.of(realHash));

		assertThatThrownBy(() -> service.authenticateFarmerPortal("0722222222", PASSWORD))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid mobile number or password");

		verify(portal, never()).findPortalCredentialsHash(anyString());
		verify(encoder, times(1)).matches(anyString(), anyString());
		verify(encoder).matches(PASSWORD, dummy.value());
		verify(encoder, never()).matches(anyString(), eq(realHash));
		verify(sessions, never()).insert(anyString(), anyString(), anyString(), any());
	}

	// Given a SMARTPHONE Farmer without a portal hash, a blank hash, and an unknown mobile number
	// When a login is tried
	// Then each gives the same exception with one comparison (dummy) and no session
	@Test
	void reqFuncAuth2_givenNoPortalCredentialsOrUnknownMobile_whenLogin_thenSameFailureOneComparisonEach() {
		when(portal.findByMobileNumber("0733333333")).thenReturn(Optional.of(
				new PortalLoginRepository.Row("farmer-3", PhoneType.SMARTPHONE)));
		when(portal.findPortalCredentialsHash("farmer-3")).thenReturn(Optional.empty());
		when(portal.findByMobileNumber("0744444444")).thenReturn(Optional.of(
				new PortalLoginRepository.Row("farmer-4", PhoneType.SMARTPHONE)));
		when(portal.findPortalCredentialsHash("farmer-4")).thenReturn(Optional.of("  "));
		when(portal.findByMobileNumber("0700000000")).thenReturn(Optional.empty());

		for (String mobile : new String[] { "0733333333", "0744444444", "0700000000" }) {
			assertThatThrownBy(() -> service.authenticateFarmerPortal(mobile, PASSWORD))
					.isInstanceOf(InvalidCredentialsException.class)
					.hasMessage("Invalid mobile number or password");
		}
		verify(encoder, times(3)).matches(PASSWORD, dummy.value());
		verify(encoder, times(3)).matches(anyString(), anyString());
		verify(sessions, never()).insert(anyString(), anyString(), anyString(), any());
	}

	// Given a SMARTPHONE Farmer with a hash
	// When the password is wrong
	// Then the same exception, one comparison against the real hash, and no session
	@Test
	void reqFuncAuth2_givenSmartphoneFarmer_whenWrongPassword_thenSameFailureAndNoSession() {
		when(portal.findByMobileNumber("0711111111")).thenReturn(Optional.of(
				new PortalLoginRepository.Row("farmer-1", PhoneType.SMARTPHONE)));
		when(portal.findPortalCredentialsHash("farmer-1")).thenReturn(Optional.of(realHash));

		assertThatThrownBy(() -> service.authenticateFarmerPortal("0711111111", "nope"))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid mobile number or password");
		verify(encoder, times(1)).matches("nope", realHash);
		verify(sessions, never()).insert(anyString(), anyString(), anyString(), any());
	}

	// Given a session insert that fails
	// When a SMARTPHONE Farmer logs in with the right password
	// Then the failure propagates, so no token is returned to the caller
	@Test
	void reqFuncAuth2_givenSessionInsertFails_whenCorrectPassword_thenNoTokenReturned() {
		when(portal.findByMobileNumber("0711111111")).thenReturn(Optional.of(
				new PortalLoginRepository.Row("farmer-1", PhoneType.SMARTPHONE)));
		when(portal.findPortalCredentialsHash("farmer-1")).thenReturn(Optional.of(realHash));
		org.mockito.Mockito.doThrow(new IllegalStateException(FAKE_REAL_HASH_MARKER)).when(sessions)
				.insert(anyString(), anyString(), anyString(), any());

		assertThatThrownBy(() -> service.authenticateFarmerPortal("0711111111", PASSWORD))
				.isInstanceOf(IllegalStateException.class);
	}

	// Given a transaction double that records when its callback is running
	// When a SMARTPHONE Farmer logs in
	// Then the BCrypt comparison ran outside the transaction, and token issue plus session insert ran inside it
	@Test
	void reqFuncAuth2_h4_givenTransactionDouble_whenPortalLogin_thenPasswordCheckOutsideTransaction() {
		boolean[] inside = { false };
		boolean[] comparedInside = { false };
		boolean[] insertedInside = { false };
		TransactionOperations recording = new TransactionOperations() {
			@Override
			public <T> T execute(org.springframework.transaction.support.TransactionCallback<T> action) {
				inside[0] = true;
				try {
					return action.doInTransaction(new org.springframework.transaction.support.SimpleTransactionStatus());
				}
				finally {
					inside[0] = false;
				}
			}
		};
		PasswordEncoder watching = spy(realEncoder);
		org.mockito.Mockito.doAnswer(call -> {
			comparedInside[0] |= inside[0];
			return call.callRealMethod();
		}).when(watching).matches(anyString(), anyString());
		org.mockito.Mockito.doAnswer(call -> {
			insertedInside[0] = inside[0];
			return null;
		}).when(sessions).insert(anyString(), anyString(), anyString(), any());
		AuthService recordingService = new AuthService(staff, aggregators, portal, sessions, tokens, watching,
				new DummyHash(watching), recording);
		when(portal.findByMobileNumber("0711111111")).thenReturn(Optional.of(
				new PortalLoginRepository.Row("farmer-1", PhoneType.SMARTPHONE)));
		when(portal.findPortalCredentialsHash("farmer-1")).thenReturn(Optional.of(realHash));

		recordingService.authenticateFarmerPortal("0711111111", PASSWORD);

		verify(watching, times(1)).matches(PASSWORD, realHash);
		assertThat(comparedInside[0]).as("BCrypt ran inside the transaction").isFalse();
		assertThat(insertedInside[0]).as("session insert ran inside the transaction").isTrue();
	}
}
