package lk.lactoledger.auth;

import java.util.Optional;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The three logins (REQ-FUNC-AUTH.1, .2, .4). Business rules only: no HTTP types, no SQL.
 * Every failed attempt performs exactly one password comparison (against a dummy hash when there is no real one),
 * so timing does not reveal why it failed (ADR-0004, F6).
 * TBD-06: expiry comes from JwtProperties. TBD-08: one Collection Center per staff row.
 */
@Service
public class AuthService {

	private final StaffLoginRepository staff;
	private final AggregatorLoginRepository aggregators;
	private final PortalLoginRepository portal;
	private final PortalSessionRepository sessions;
	private final JwtTokenProvider tokens;
	private final PasswordEncoder encoder;
	private final DummyHash dummyHash;

	public AuthService(StaffLoginRepository staff, AggregatorLoginRepository aggregators, PortalLoginRepository portal,
			PortalSessionRepository sessions, JwtTokenProvider tokens, PasswordEncoder encoder,
			DummyHash dummyHash) {
		this.staff = staff;
		this.aggregators = aggregators;
		this.portal = portal;
		this.sessions = sessions;
		this.tokens = tokens;
		this.encoder = encoder;
		this.dummyHash = dummyHash;
	}

	public LoginResponse authenticateStaff(String username, String password) {
		Optional<StaffLoginRepository.Row> row = staff.findByUsername(username);
		verify(password, row.map(StaffLoginRepository.Row::credentialsHash).orElse(null),
				InvalidCredentialsException.forUsername());
		StaffLoginRepository.Row found = row.orElseThrow();
		Role role = StaffRole.fromDatabaseValue(found.role());
		return issue(new AuthenticatedPrincipal(found.staffId(), role, found.collectionCenterId(), null));
	}

	public LoginResponse authenticateAggregatorManagement(String username, String password) {
		Optional<AggregatorLoginRepository.Row> row = aggregators.findByUsername(username);
		verify(password, row.map(AggregatorLoginRepository.Row::credentialsHash).orElse(null),
				InvalidCredentialsException.forUsername());
		return issue(new AuthenticatedPrincipal(row.orElseThrow().officialId(), Role.AGGREGATOR_MANAGEMENT, null,
				null));
	}

	/** One transaction: the session row and the token succeed or fail together (ADR-0004, F7). */
	@Transactional
	public LoginResponse authenticateFarmerPortal(String mobileNumber, String password) {
		Optional<PortalLoginRepository.Row> farmer = portal.findByMobileNumber(mobileNumber);
		verify(password, portalHash(farmer), InvalidCredentialsException.forMobileNumber());
		String farmerId = farmer.orElseThrow().farmerId();
		IssuedToken token = tokens.issueToken(new AuthenticatedPrincipal(farmerId, Role.FARMER, null, farmerId));
		sessions.insert(UUID.randomUUID().toString(), farmerId, TokenFingerprint.sha256Hex(token.value()),
				token.expiresAt());
		return LoginResponse.of(token, Role.FARMER);
	}

	/** The real hash is only ever loaded for a SMARTPHONE Farmer (REQ-FUNC-AUTH.2: reject before any credential check). */
	private String portalHash(Optional<PortalLoginRepository.Row> farmer) {
		return farmer.filter(f -> f.phoneType() == PhoneType.SMARTPHONE)
				.flatMap(f -> portal.findPortalCredentialsHash(f.farmerId()))
				.filter(hash -> !hash.isBlank()).orElse(null);
	}

	/** Exactly one comparison; a missing real hash is compared against the dummy and always fails. */
	private void verify(String password, String realHash, InvalidCredentialsException failure) {
		boolean matches = encoder.matches(password, realHash != null ? realHash : dummyHash.value());
		if (realHash == null || !matches) {
			throw failure;
		}
	}

	private LoginResponse issue(AuthenticatedPrincipal principal) {
		return LoginResponse.of(tokens.issueToken(principal), principal.role());
	}
}
