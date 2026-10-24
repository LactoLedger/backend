package lk.lactoledger.disbursement;

import java.util.Arrays;
import java.util.Optional;

/**
 * The Proof of Payment file types and their signatures (ADR-0010 D1). The type is decided from the first bytes of the
 * content, never from a client name or media type. A signature proves only the start of the file.
 */
public enum ProofFileType {

	PDF("pdf", 0x25, 0x50, 0x44, 0x46, 0x2D),
	JPEG("jpg", 0xFF, 0xD8, 0xFF),
	PNG("png", 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A);

	private final String extension;
	private final byte[] signature;

	ProofFileType(String extension, int... signature) {
		this.extension = extension;
		this.signature = new byte[signature.length];
		for (int i = 0; i < signature.length; i++) {
			this.signature[i] = (byte) signature[i];
		}
	}

	/** The file extension of a stored reference, without the dot. */
	public String extension() {
		return extension;
	}

	/** Whether the content starts with this type's signature. */
	boolean matches(byte[] content) {
		return content.length >= signature.length
				&& Arrays.equals(content, 0, signature.length, signature, 0, signature.length);
	}

	/** The type whose signature the content starts with, or empty. */
	public static Optional<ProofFileType> detect(byte[] content) {
		return Arrays.stream(values()).filter(type -> type.matches(content)).findFirst();
	}
}
