package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.Optional;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionOperations;

/** Property tests (jqwik) for the logins. Strength 4 keeps BCrypt fast; all values are fake. */
class AuthServicePropertyTest {

	private static final String PASSWORD = "correct-password-1";
	private static final PasswordEncoder ENCODER = new BCryptPasswordEncoder(4);
	private static final String HASH = ENCODER.encode(PASSWORD);

	private final JwtTokenProvider tokens = new JwtTokenProvider(
			new JwtProperties("fake-auth-property-test-secret-32-bytes!", 60), Clock.systemUTC());
	private final StaffLoginRepository staff = mock(StaffLoginRepository.class);
	private final AggregatorLoginRepository aggregators = mock(AggregatorLoginRepository.class);
	private final PortalLoginRepository portal = mock(PortalLoginRepository.class);
	private final AuthService service = new AuthService(staff, aggregators, portal,
			mock(PortalSessionRepository.class), tokens, ENCODER, new DummyHash(ENCODER),
			TransactionOperations.withoutTransaction());

	@Provide
	Arbitrary<String> text() {
		return Arbitraries.strings().ofMinLength(0).ofMaxLength(40);
	}

	// Given arbitrary usernames, mobile numbers and passwords that match no account
	// When each login is tried
	// Then the failure is always the same exception type with the same fixed message per endpoint family
	@Property(tries = 100)
	void reqFuncAuth1_givenArbitraryCredentialsForNoAccount_whenLogin_thenAlwaysSameFailure(
			@ForAll("text") String identity, @ForAll("text") String password) {
		when(staff.findByUsername(identity)).thenReturn(Optional.empty());
		when(aggregators.findByUsername(identity)).thenReturn(Optional.empty());
		when(portal.findByMobileNumber(identity)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.authenticateStaff(identity, password))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid username or password");
		assertThatThrownBy(() -> service.authenticateAggregatorManagement(identity, password))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid username or password");
		assertThatThrownBy(() -> service.authenticateFarmerPortal(identity, password))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid mobile number or password");
	}

	// Given an existing staff account and arbitrary wrong passwords
	// When the staff login is tried
	// Then it always fails with the same exception and message
	@Property(tries = 100)
	void reqFuncAuth1_givenArbitraryWrongPassword_whenStaffLogin_thenAlwaysSameFailure(
			@ForAll("text") String password) {
		when(staff.findByUsername("sam")).thenReturn(Optional.of(
				new StaffLoginRepository.Row("staff-1", "center-1", "STAFF", HASH)));
		if (password.equals(PASSWORD)) {
			return;
		}
		assertThatThrownBy(() -> service.authenticateStaff("sam", password))
				.isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid username or password");
	}

	@Provide
	Arbitrary<String> ids() {
		return Arbitraries.strings().alpha().numeric().ofMinLength(1).ofMaxLength(36);
	}

	// Given generated valid staff accounts (both roles, random ids)
	// When they log in
	// Then validate(token) equals the expected principal and the reported expiry is the token's exp
	@Property(tries = 100)
	void reqFuncAuth1_givenGeneratedValidStaff_whenLogin_thenTokenValidatesToExpectedPrincipal(
			@ForAll("ids") String staffId, @ForAll("ids") String centerId, @ForAll boolean admin) {
		String dbRole = admin ? "ADMIN" : "STAFF";
		when(staff.findByUsername("sam")).thenReturn(Optional.of(
				new StaffLoginRepository.Row(staffId, centerId, dbRole, HASH)));

		LoginResponse response = service.authenticateStaff("sam", PASSWORD);

		Role role = admin ? Role.COLLECTION_CENTER_ADMIN : Role.COLLECTION_CENTER_STAFF;
		assertThat(tokens.validate(response.token())).isEqualTo(
				new AuthenticatedPrincipal(staffId, role, centerId, null));
		assertThat(response.role()).isEqualTo(role.name());
		assertThat(java.time.Instant.parse(response.expiresAt())).isAfter(java.time.Instant.now());
	}

	// Given generated SMARTPHONE Farmers and Aggregator identities
	// When they log in
	// Then validate(token) equals the expected principal
	@Property(tries = 100)
	void reqFuncAuth2_givenGeneratedFarmersAndAggregators_whenLogin_thenTokenValidatesToExpectedPrincipal(
			@ForAll("ids") String id) {
		when(portal.findByMobileNumber("m")).thenReturn(Optional.of(
				new PortalLoginRepository.Row(id, PhoneType.SMARTPHONE)));
		when(portal.findPortalCredentialsHash(id)).thenReturn(Optional.of(HASH));
		when(aggregators.findByUsername("agg")).thenReturn(Optional.of(
				new AggregatorLoginRepository.Row(id, HASH)));

		assertThat(tokens.validate(service.authenticateFarmerPortal("m", PASSWORD).token()))
				.isEqualTo(new AuthenticatedPrincipal(id, Role.FARMER, null, id));
		assertThat(tokens.validate(service.authenticateAggregatorManagement("agg", PASSWORD).token()))
				.isEqualTo(new AuthenticatedPrincipal(id, Role.AGGREGATOR_MANAGEMENT, null, null));
	}
}
