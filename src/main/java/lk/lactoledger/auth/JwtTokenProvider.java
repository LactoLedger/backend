package lk.lactoledger.auth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.text.ParseException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jwt.JWTParser;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Issues and verifies HS256 JWTs (REQ-FUNC-AUTH.1, .2, .4, .5). The algorithm is pinned for both encode and decode,
 * so {@code alg=none} and other HMAC sizes are rejected. Every failure surfaces as {@link InvalidTokenException}.
 * TBD-06: the expiry comes from {@link JwtProperties} and is a placeholder.
 */
public class JwtTokenProvider {

	static final String ISSUER = "lactoledger";
	static final String CLAIM_ROLE = "role";
	static final String CLAIM_COLLECTION_CENTER_ID = "collectionCenterId";
	static final String CLAIM_FARMER_ID = "farmerId";

	private final JwtEncoder encoder;
	private final NimbusJwtDecoder decoder;
	private final Duration expiry;
	private final Clock clock;

	public JwtTokenProvider(JwtProperties properties, Clock clock) {
		SecretKey key = new SecretKeySpec(properties.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
		this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
		this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		this.decoder.setJwtValidator(validator(clock));
		this.expiry = Duration.ofMinutes(properties.expiryMinutes());
		this.clock = clock;
	}

	/** Zero clock skew and the injected clock, so expiry is exact and testable without sleeping. */
	private static DelegatingOAuth2TokenValidator<Jwt> validator(Clock clock) {
		JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ZERO);
		timestamps.setClock(clock);
		return new DelegatingOAuth2TokenValidator<>(timestamps, new JwtIssuerValidator(ISSUER));
	}

	public String issue(AuthenticatedPrincipal principal) {
		return issueToken(principal).value();
	}

	/** Also returns the expiry, truncated to whole seconds because that is what the token itself holds. */
	public IssuedToken issueToken(AuthenticatedPrincipal principal) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
		Instant expiresAt = now.plus(expiry);
		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
				.issuer(ISSUER)
				.subject(principal.identityId())
				.issuedAt(now)
				.expiresAt(expiresAt)
				.id(UUID.randomUUID().toString())
				.claim(CLAIM_ROLE, principal.role().name());
		if (principal.collectionCenterId() != null) {
			claims.claim(CLAIM_COLLECTION_CENTER_ID, principal.collectionCenterId());
		}
		if (principal.farmerId() != null) {
			claims.claim(CLAIM_FARMER_ID, principal.farmerId());
		}
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		String value = encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
		return new IssuedToken(value, expiresAt);
	}

	/** @throws InvalidTokenException for any malformed, forged, expired or inconsistent token */
	public AuthenticatedPrincipal validate(String token) {
		if (token == null || token.isBlank()) {
			throw new InvalidTokenException();
		}
		try {
			Jwt jwt = decoder.decode(token);
			requireIssuedAt(token);
			return toPrincipal(jwt);
		}
		catch (RuntimeException e) {
			// Fail closed on anything at all; the cause stays internal.
			throw new InvalidTokenException(e);
		}
	}

	/**
	 * The decoder fills in a missing iat (as exp - 1s), so a token without iat would look valid. The signature is
	 * already verified at this point; read the raw claim set to insist that iat was really present.
	 */
	private static void requireIssuedAt(String token) {
		try {
			if (JWTParser.parse(token).getJWTClaimsSet().getIssueTime() == null) {
				throw new IllegalArgumentException("missing required claim");
			}
		}
		catch (ParseException e) {
			throw new IllegalArgumentException("unreadable claims", e);
		}
	}

	private static AuthenticatedPrincipal toPrincipal(Jwt jwt) {
		if (jwt.getExpiresAt() == null || jwt.getId() == null) {
			throw new IllegalArgumentException("missing required claim");
		}
		Role role = Role.valueOf(jwt.getClaimAsString(CLAIM_ROLE));
		return new AuthenticatedPrincipal(jwt.getSubject(), role, jwt.getClaimAsString(CLAIM_COLLECTION_CENTER_ID),
				jwt.getClaimAsString(CLAIM_FARMER_ID));
	}
}
