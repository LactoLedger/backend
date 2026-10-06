package lk.lactoledger.common.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

/**
 * AES-256-GCM, 128-bit tag, a random 12-byte IV per call, the Farmer id as associated data. Stored form:
 * {@code "v1:" + base64(iv || ciphertext || tag)}; the prefix leaves room to change the scheme later. This is the
 * only class besides the JWT signer that imports javax.crypto (enforced by an architecture test).
 * TBD-16: plaintext length/format validation and key rotation are open; ADR-0006 D3.
 */
@Component
public class AesGcmBankAccountProtector implements BankAccountProtector {

	static final String PREFIX = "v1:";
	private static final String TRANSFORMATION = "AES/GCM/NoPadding";
	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;
	private static final String UNREADABLE = "Stored bank account value cannot be read";

	private final SecretKey key;
	private final SecureRandom random = new SecureRandom();

	public AesGcmBankAccountProtector(BankAccountProperties properties) {
		this.key = new SecretKeySpec(properties.keyBytes(), "AES");
	}

	@Override
	public String protect(String farmerId, String plaintext) {
		Objects.requireNonNull(farmerId, "farmerId");
		Objects.requireNonNull(plaintext, "plaintext");
		try {
			byte[] iv = new byte[IV_BYTES];
			random.nextBytes(iv);
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
			cipher.updateAAD(farmerId.getBytes(StandardCharsets.UTF_8));
			byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
			byte[] out = Arrays.copyOf(iv, IV_BYTES + encrypted.length);
			System.arraycopy(encrypted, 0, out, IV_BYTES, encrypted.length);
			return PREFIX + Base64.getEncoder().encodeToString(out);
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("Bank account value cannot be protected");
		}
	}

	@Override
	public String reveal(String farmerId, String stored) {
		Objects.requireNonNull(farmerId, "farmerId");
		if (stored == null || !stored.startsWith(PREFIX)) {
			throw new IllegalStateException(UNREADABLE);
		}
		try {
			byte[] in = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
			if (in.length < IV_BYTES + TAG_BITS / 8) {
				throw new IllegalStateException(UNREADABLE);
			}
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
			cipher.updateAAD(farmerId.getBytes(StandardCharsets.UTF_8));
			return new String(cipher.doFinal(in, IV_BYTES, in.length - IV_BYTES), StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException | IllegalArgumentException e) {
			// No cause is chained: it could echo parts of the stored value.
			throw new IllegalStateException(UNREADABLE);
		}
	}
}
