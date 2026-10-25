package lk.lactoledger.disbursement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

/**
 * Proof of Payment files on a local volume, encrypted with AES-256-GCM (REQ-NF-SEC-3.1, ADR-0010 D3, D4). File format:
 * {@code 0x01 || iv(12) || ciphertext || tag(16)}; the version byte leaves room to change the scheme, the reference is the
 * associated data. Names are server-made UUIDs and every path must stay under the base directory. This and the bank
 * account protector are the only classes that import javax.crypto for stored data (enforced by architecture tests).
 * Messages are fixed and echo no content, reference or path.
 */
@Component
public class EncryptedFileProofStorage implements ProofStorage {

	private static final byte VERSION = 1;
	private static final String TRANSFORMATION = "AES/GCM/NoPadding";
	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;
	private static final int MIN_FILE_BYTES = 1 + IV_BYTES + TAG_BITS / 8;
	private static final String SUFFIX = ".enc";
	private static final Pattern REFERENCE = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(pdf|jpg|png)");
	private static final String UNREADABLE = "Stored Proof of Payment cannot be read";
	private static final String UNWRITABLE = "Proof of Payment cannot be stored";

	private final Path baseDir;
	private final SecretKey key;
	private final SecureRandom random = new SecureRandom();

	public EncryptedFileProofStorage(ProofStorageProperties properties) {
		this.key = new SecretKeySpec(properties.keyBytes(), "AES");
		this.baseDir = Path.of(properties.storageDir()).toAbsolutePath().normalize();
		createBaseDir();
	}

	private void createBaseDir() {
		try {
			Files.createDirectories(baseDir);
		}
		catch (IOException e) {
			throw new IllegalStateException("Proof of Payment storage directory cannot be created");
		}
	}

	@Override
	public String save(ProofFileType type, byte[] content) {
		String reference = UUID.randomUUID() + "." + type.extension();
		Path target = resolve(reference);
		byte[] file = encrypt(reference, content);
		Path temp = createTemp();
		try {
			restrictToOwner(temp);
			Files.write(temp, file);
			Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
			return reference;
		}
		catch (IOException e) {
			deleteTemp(temp);
			throw new IllegalStateException(UNWRITABLE);
		}
	}

	@Override
	public byte[] read(String reference) {
		Path source = resolve(reference);
		try {
			return decrypt(reference, Files.readAllBytes(source));
		}
		catch (IOException e) {
			throw new IllegalStateException(UNREADABLE);
		}
	}

	@Override
	public void deleteQuietly(String reference) {
		try {
			Files.deleteIfExists(resolve(reference));
		}
		catch (RuntimeException | IOException ignored) {
			// Quiet by design: nothing about the reference may be logged (ADR-0010 D4).
		}
	}

	/** The file of a well-formed reference, proven to be inside the base directory. */
	private Path resolve(String reference) {
		if (reference == null || !REFERENCE.matcher(reference).matches()) {
			throw new IllegalStateException(UNREADABLE);
		}
		Path path = baseDir.resolve(reference + SUFFIX).normalize();
		if (!path.startsWith(baseDir)) {
			throw new IllegalStateException(UNREADABLE);
		}
		return path;
	}

	private byte[] encrypt(String reference, byte[] content) {
		try {
			byte[] iv = new byte[IV_BYTES];
			random.nextBytes(iv);
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
			cipher.updateAAD(reference.getBytes(StandardCharsets.UTF_8));
			byte[] encrypted = cipher.doFinal(content);
			byte[] out = new byte[1 + IV_BYTES + encrypted.length];
			out[0] = VERSION;
			System.arraycopy(iv, 0, out, 1, IV_BYTES);
			System.arraycopy(encrypted, 0, out, 1 + IV_BYTES, encrypted.length);
			return out;
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException(UNWRITABLE);
		}
	}

	private byte[] decrypt(String reference, byte[] file) {
		if (file.length < MIN_FILE_BYTES || file[0] != VERSION) {
			throw new IllegalStateException(UNREADABLE);
		}
		try {
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, file, 1, IV_BYTES));
			cipher.updateAAD(reference.getBytes(StandardCharsets.UTF_8));
			return cipher.doFinal(file, 1 + IV_BYTES, file.length - 1 - IV_BYTES);
		}
		catch (GeneralSecurityException e) {
			// No cause is chained: it could echo parts of the stored value.
			throw new IllegalStateException(UNREADABLE);
		}
	}

	/** Owner-only where the file system has POSIX permissions; elsewhere the operating system's defaults apply. */
	private static void restrictToOwner(Path file) throws IOException {
		try {
			Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
		}
		catch (UnsupportedOperationException notPosix) {
			// Windows: nothing to set.
		}
	}

	private Path createTemp() {
		try {
			return Files.createTempFile(baseDir, "upload-", ".tmp");
		}
		catch (IOException e) {
			throw new IllegalStateException(UNWRITABLE);
		}
	}

	private static void deleteTemp(Path temp) {
		try {
			Files.deleteIfExists(temp);
		}
		catch (IOException ignored) {
			// Best effort: the temporary name is server-made and holds only ciphertext.
		}
	}
}
