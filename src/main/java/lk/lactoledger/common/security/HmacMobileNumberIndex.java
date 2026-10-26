package lk.lactoledger.common.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Objects;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

/**
 * HMAC-SHA256 of the normalised mobile number under {@code PII_BLIND_INDEX_KEY}, as lowercase hex (ADR-0015 D1, D11,
 * D12). Keyed, because Sri Lankan mobile numbers are a tiny space that an unkeyed hash would let anyone enumerate.
 */
@Component
public class HmacMobileNumberIndex implements MobileNumberIndex {

	private static final String ALGORITHM = "HmacSHA256";

	private final SecretKey key;

	public HmacMobileNumberIndex(PiiProperties properties) {
		this.key = new SecretKeySpec(properties.blindIndexKeyBytes(), ALGORITHM);
	}

	@Override
	public String hash(String mobileNumber) {
		Objects.requireNonNull(mobileNumber, "mobileNumber");
		try {
			Mac mac = Mac.getInstance(ALGORITHM);
			mac.init(key);
			byte[] digest = mac.doFinal(MobileNumberNormalizer.forIndex(mobileNumber).getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("Mobile number cannot be indexed");
		}
	}
}
