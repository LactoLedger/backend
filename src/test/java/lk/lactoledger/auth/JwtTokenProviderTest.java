package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import org.junit.jupiter.api.Test;

/** Plain unit tests, no Spring context. All secrets here are clearly fake. */
class JwtTokenProviderTest {

	private static final String SECRET = "fake-secret-for-unit-tests-only-64-bytes-long-0123456789-abcdefgh";
	private static final String OTHER_SECRET = "another-fake-secret-for-unit-tests-only-64-bytes-0123456789-xyz";
	private static final Instant NOW = Instant.parse("2026-10-05T08:00:00Z");
	private static final int EXPIRY_MINUTES = 60;

	private static final AuthenticatedPrincipal STAFF = new AuthenticatedPrincipal("staff-1",
			Role.COLLECTION_CENTER_STAFF, "center-1", null);
	private static final AuthenticatedPrincipal ADMIN = new AuthenticatedPrincipal("staff-2",
			Role.COLLECTION_CENTER_ADMIN, "center-1", null);
	private static final AuthenticatedPrincipal FARMER = new AuthenticatedPrincipal("farmer-1", Role.FARMER, null,
			"farmer-1");
	private static final AuthenticatedPrincipal AGGREGATOR = new AuthenticatedPrincipal("official-1",
			Role.AGGREGATOR_MANAGEMENT, null, null);

	private static JwtTokenProvider provider(String secret, Instant now) {
		return new JwtTokenProvider(new JwtProperties(secret, EXPIRY_MINUTES), Clock.fixed(now, ZoneOffset.UTC));
	}

	private final JwtTokenProvider provider = provider(SECRET, NOW);

	// ---- token crafting helpers (independent of the class under test) -------------------------------------

	private static JWTClaimsSet.Builder validClaims(Map<String, Object> extra) {
		JWTClaimsSet.Builder b = new JWTClaimsSet.Builder().issuer("lactoledger").subject("x-1")
				.issueTime(Date.from(NOW)).expirationTime(Date.from(NOW.plus(Duration.ofMinutes(60))))
				.jwtID(UUID.randomUUID().toString());
		extra.forEach(b::claim);
		return b;
	}

	private static String sign(JWSAlgorithm alg, String secret, JWTClaimsSet claims) throws Exception {
		SignedJWT jwt = new SignedJWT(new JWSHeader(alg), claims);
		jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
		return jwt.serialize();
	}

	private static String hs256(Map<String, Object> extra) throws Exception {
		return sign(JWSAlgorithm.HS256, SECRET, validClaims(extra).build());
	}

	private static String b64(String text) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
	}

	private static String decode(String segment) {
		return new String(Base64.getUrlDecoder().decode(segment), StandardCharsets.UTF_8);
	}

	private static String payload(String token) {
		return decode(token.split("[.]")[1]);
	}

	private void assertRejected(String token) {
		assertThatThrownBy(() -> provider.validate(token)).isInstanceOf(InvalidTokenException.class)
				.hasMessage("Invalid or expired authentication token");
	}

	// ---- AUTH.1 / AUTH.2 / AUTH.4 -------------------------------------------------------------------------

	// Given a Collection Center Staff or Admin principal
	// When a token is issued and validated
	// Then the same role and collectionCenterId come back, and no farmerId
	@Test
	void reqFuncAuth1_givenStaffAndAdmin_whenIssuedAndValidated_thenRoleAndCenterRoundTrip() {
		for (AuthenticatedPrincipal p : List.of(STAFF, ADMIN)) {
			AuthenticatedPrincipal back = provider.validate(provider.issue(p));
			assertThat(back).isEqualTo(p);
			assertThat(back.collectionCenterId()).isEqualTo("center-1");
			assertThat(back.farmerId()).isNull();
		}
	}

	// Given a Farmer principal
	// When a token is issued
	// Then it carries the farmerId and no collectionCenterId claim at all
	@Test
	void reqFuncAuth2_givenFarmer_whenIssued_thenOnlyFarmerIdClaim() {
		String token = provider.issue(FARMER);
		assertThat(provider.validate(token)).isEqualTo(FARMER);
		assertThat(payload(token)).contains("\"farmerId\":\"farmer-1\"").doesNotContain("collectionCenterId");
	}

	// Given an Aggregator Management principal
	// When a token is issued
	// Then it carries neither collectionCenterId nor farmerId
	@Test
	void reqFuncAuth4_givenAggregatorManagement_whenIssued_thenNeitherClaim() {
		String token = provider.issue(AGGREGATOR);
		assertThat(provider.validate(token)).isEqualTo(AGGREGATOR);
		assertThat(payload(token)).doesNotContain("collectionCenterId").doesNotContain("farmerId");
	}

	// Given an issued token
	// When reading its header and standard claims
	// Then alg is HS256, iss is lactoledger, and sub, iat, exp (iat + 60 min placeholder, TBD-06) and jti are set
	@Test
	void reqFuncAuth1_givenIssuedToken_whenReadingClaims_thenStandardClaimsPresent() {
		String token = provider.issue(STAFF);
		assertThat(decode(token.split("[.]")[0])).contains("\"alg\":\"HS256\"");
		assertThat(payload(token)).contains("\"iss\":\"lactoledger\"").contains("\"sub\":\"staff-1\"")
				.contains("\"role\":\"COLLECTION_CENTER_STAFF\"").contains("\"jti\":\"")
				.contains("\"iat\":" + NOW.getEpochSecond())
				.contains("\"exp\":" + NOW.plus(Duration.ofMinutes(EXPIRY_MINUTES)).getEpochSecond());
		assertThat(provider.issue(STAFF)).as("jti makes every token unique").isNotEqualTo(token);
	}

	// ---- AUTH.5: every rejection is InvalidTokenException with a generic message --------------------------

	// Given a token issued at T
	// When validated by a provider whose clock is just before and just after the expiry
	// Then it is accepted before expiry and rejected after, with no clock skew
	@Test
	void reqFuncAuth5_givenExpiredToken_whenValidated_thenRejected() {
		String token = provider.issue(STAFF);
		Instant expiry = NOW.plus(Duration.ofMinutes(EXPIRY_MINUTES));
		assertThat(provider(SECRET, expiry.minusSeconds(1)).validate(token)).isEqualTo(STAFF);
		assertThatThrownBy(() -> provider(SECRET, expiry.plusSeconds(1)).validate(token))
				.isInstanceOf(InvalidTokenException.class).hasMessage("Invalid or expired authentication token");
	}

	// Given a valid token
	// When its payload is changed to a different role but the old signature is kept
	// Then it is rejected
	@Test
	void reqFuncAuth5_givenTamperedPayload_whenValidated_thenRejected() throws Exception {
		String[] parts = hs256(Map.of("role", "COLLECTION_CENTER_STAFF", "collectionCenterId", "c1")).split("[.]");
		String forged = b64(decode(parts[1]).replace("COLLECTION_CENTER_STAFF", "COLLECTION_CENTER_ADMIN"));
		assertRejected(parts[0] + "." + forged + "." + parts[2]);
	}

	// Given a valid token
	// When a character in the middle of the signature is changed
	// Then it is rejected
	@Test
	void reqFuncAuth5_givenTamperedSignature_whenValidated_thenRejected() {
		String token = provider.issue(STAFF);
		int at = token.lastIndexOf('.') + 5;
		char swapped = token.charAt(at) == 'A' ? 'B' : 'A';
		assertRejected(token.substring(0, at) + swapped + token.substring(at + 1));
	}

	// Given a token signed with another key
	// When validated
	// Then it is rejected
	@Test
	void reqFuncAuth5_givenTokenSignedWithAnotherKey_whenValidated_thenRejected() {
		assertRejected(provider(OTHER_SECRET, NOW).issue(STAFF));
	}

	// Given a token whose header says alg=none and which has no signature
	// When validated
	// Then it is rejected
	@Test
	void reqFuncAuth5_givenAlgNoneToken_whenValidated_thenRejected() {
		String claims = validClaims(Map.of("role", "COLLECTION_CENTER_ADMIN", "collectionCenterId", "c1")).build()
				.toString();
		String header = b64("{\"alg\":\"none\"}");
		assertRejected(header + "." + b64(claims) + ".");
		assertRejected(header + "." + b64(claims));
	}

	// Given a token signed with the SAME key material but HS384 or HS512
	// When validated
	// Then it is rejected: the algorithm is pinned to HS256
	@Test
	void reqFuncAuth5_givenHs384Token_whenValidated_thenRejected() throws Exception {
		JWTClaimsSet claims = validClaims(Map.of("role", "COLLECTION_CENTER_ADMIN", "collectionCenterId", "c1"))
				.build();
		assertRejected(sign(JWSAlgorithm.HS384, SECRET, claims));
		assertRejected(sign(JWSAlgorithm.HS512, SECRET, claims));
	}

	// Given garbage, empty, blank and null input
	// When validated
	// Then each is rejected
	@Test
	void reqFuncAuth5_givenGarbageEmptyOrNull_whenValidated_thenRejected() {
		assertRejected("not-a-token");
		assertRejected("a.b.c");
		assertRejected("....");
		assertRejected("");
		assertRejected("   ");
		assertRejected(null);
	}

	// Given a correctly signed token without a role claim, or with an unknown role
	// When validated
	// Then it is rejected (REQ-FUNC-AUTH.7: no USER or SUPERADMIN role)
	@Test
	void reqFuncAuth5_givenMissingOrUnknownRole_whenValidated_thenRejected() throws Exception {
		assertRejected(hs256(Map.of("collectionCenterId", "c1")));
		for (String role : List.of("USER", "SUPERADMIN", "ADMIN", "STAFF", "farmer", "", " ")) {
			assertRejected(hs256(Map.of("role", role, "collectionCenterId", "c1")));
		}
		assertRejected(hs256(Map.of("role", 7)));
	}

	// Given correctly signed tokens whose claims are illegal for the role
	// When validated
	// Then each is rejected
	@Test
	void reqFuncAuth5_givenIllegalClaimCombinationForRole_whenValidated_thenRejected() throws Exception {
		assertRejected(hs256(Map.of("role", "COLLECTION_CENTER_STAFF")));
		assertRejected(hs256(Map.of("role", "COLLECTION_CENTER_ADMIN", "collectionCenterId", "c1", "farmerId", "f1")));
		assertRejected(hs256(Map.of("role", "FARMER")));
		assertRejected(hs256(Map.of("role", "FARMER", "farmerId", "f1", "collectionCenterId", "c1")));
		assertRejected(hs256(Map.of("role", "AGGREGATOR_MANAGEMENT", "collectionCenterId", "c1")));
		assertRejected(hs256(Map.of("role", "AGGREGATOR_MANAGEMENT", "farmerId", "f1")));
	}

	// Given correctly signed tokens missing exp, iat, jti, sub or carrying a wrong issuer
	// When validated
	// Then each is rejected (a token without exp would never expire)
	@Test
	void reqFuncAuth5_givenMissingStandardClaimsOrWrongIssuer_whenValidated_thenRejected() throws Exception {
		JWTClaimsSet full = new JWTClaimsSet.Builder().issuer("lactoledger").subject("f1").issueTime(Date.from(NOW))
				.expirationTime(Date.from(NOW.plusSeconds(600))).jwtID("j").claim("role", "FARMER")
				.claim("farmerId", "f1").build();
		assertThat(provider.validate(sign(JWSAlgorithm.HS256, SECRET, full)).role()).isEqualTo(Role.FARMER);
		assertRejected(sign(JWSAlgorithm.HS256, SECRET, new JWTClaimsSet.Builder(full).expirationTime(null).build()));
		assertRejected(sign(JWSAlgorithm.HS256, SECRET, new JWTClaimsSet.Builder(full).issueTime(null).build()));
		assertRejected(sign(JWSAlgorithm.HS256, SECRET, new JWTClaimsSet.Builder(full).jwtID(null).build()));
		assertRejected(sign(JWSAlgorithm.HS256, SECRET, new JWTClaimsSet.Builder(full).subject(null).build()));
		assertRejected(sign(JWSAlgorithm.HS256, SECRET, new JWTClaimsSet.Builder(full).issuer("other").build()));
		assertRejected(sign(JWSAlgorithm.HS256, SECRET, new JWTClaimsSet.Builder(full).issuer(null).build()));
	}

	// Given every kind of rejected token
	// When the exception is inspected
	// Then neither its message, toString nor any cause text contains the token or the secret
	@Test
	void reqFuncAuth5_givenRejectedTokens_whenInspectingException_thenNoTokenOrSecretLeaks() throws Exception {
		String valid = provider.issue(STAFF);
		List<String> rejected = List.of(valid.substring(0, valid.length() - 6) + "AAAAAA", "garbage-token-text",
				provider(OTHER_SECRET, NOW).issue(STAFF), hs256(Map.of("role", "USER")));
		for (String token : rejected) {
			InvalidTokenException e = catchInvalid(token);
			for (Throwable t = e; t != null; t = t.getCause()) {
				String text = t + " " + t.getMessage();
				assertThat(text).doesNotContain(token).doesNotContain(SECRET).doesNotContain(OTHER_SECRET);
			}
			assertThat(e.getMessage()).isEqualTo("Invalid or expired authentication token");
		}
	}

	private InvalidTokenException catchInvalid(String token) {
		try {
			provider.validate(token);
		}
		catch (InvalidTokenException e) {
			return e;
		}
		throw new AssertionError("expected InvalidTokenException");
	}
}
