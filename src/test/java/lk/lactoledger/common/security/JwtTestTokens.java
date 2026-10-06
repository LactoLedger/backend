package lk.lactoledger.common.security;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** Crafts tokens independently of the production provider. All secrets are clearly fake. */
final class JwtTestTokens {

	static final String SECRET = "fake-security-test-secret-64-bytes-long-0123456789-abcdefghijklmn";
	static final String OTHER_SECRET = "other-fake-security-test-secret-64-bytes-0123456789-abcdefghijk";

	private JwtTestTokens() {
	}

	static JWTClaimsSet claims(Map<String, Object> extra) {
		Instant now = Instant.now();
		JWTClaimsSet.Builder b = new JWTClaimsSet.Builder().issuer("lactoledger").subject("probe-1")
				.issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(3600)))
				.jwtID(UUID.randomUUID().toString());
		extra.forEach(b::claim);
		return b.build();
	}

	static String sign(JWSAlgorithm alg, String secret, JWTClaimsSet claims) {
		try {
			SignedJWT jwt = new SignedJWT(new JWSHeader(alg), claims);
			jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
			return jwt.serialize();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	static String hs256(Map<String, Object> extra) {
		return sign(JWSAlgorithm.HS256, SECRET, claims(extra));
	}

	static String tamperedPayload(String token) {
		String[] parts = token.split("[.]");
		String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
				.replace("COLLECTION_CENTER_STAFF", "AGGREGATOR_MANAGEMENT");
		return parts[0] + "." + b64(payload) + "." + parts[2];
	}

	static String tamperedSignature(String token) {
		int at = token.lastIndexOf('.') + 5;
		char swapped = token.charAt(at) == 'A' ? 'B' : 'A';
		return token.substring(0, at) + swapped + token.substring(at + 1);
	}

	static String algNone(Map<String, Object> extra) {
		return b64("{\"alg\":\"none\"}") + "." + b64(claims(extra).toString()) + ".";
	}

	private static String b64(String text) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
	}
}
