package lk.lactoledger.disbursement;

import java.io.IOException;
import java.io.InputStream;

import org.springframework.stereotype.Component;

/**
 * Decides whether an upload is an acceptable Proof of Payment (REQ-FUNC-DISB.3, ADR-0010 D1, D2): not missing, not empty,
 * at most the configured size, and a PDF, JPEG or PNG by its bytes. Every failure is the same
 * InvalidProofOfPaymentException. It reads at most maxBytes + 1 bytes, so an oversize or endless stream is never
 * held in memory.
 */
@Component
public class ProofFileValidator {

	private final long maxBytes;

	public ProofFileValidator(ProofStorageProperties properties) {
		this.maxBytes = properties.maxBytes();
	}

	/** @throws InvalidProofOfPaymentException when the upload is not an acceptable Proof of Payment */
	public ValidatedProof validate(ProofUpload upload) {
		requirePresentAndNotDeclaredOversize(upload);
		byte[] content = readBounded(upload.content());
		if (content.length == 0 || content.length > maxBytes) {
			throw new InvalidProofOfPaymentException();
		}
		ProofFileType type = ProofFileType.detect(content).orElseThrow(InvalidProofOfPaymentException::new);
		return new ValidatedProof(type, content);
	}

	private void requirePresentAndNotDeclaredOversize(ProofUpload upload) {
		if (upload == null || upload.content() == null || upload.declaredSize() > maxBytes) {
			throw new InvalidProofOfPaymentException();
		}
	}

	private byte[] readBounded(InputStream stream) {
		try (InputStream in = stream) {
			return in.readNBytes((int) (maxBytes + 1));
		}
		catch (IOException unreadable) {
			// No cause is chained: it could echo a path or part of the content.
			throw new InvalidProofOfPaymentException();
		}
	}
}
