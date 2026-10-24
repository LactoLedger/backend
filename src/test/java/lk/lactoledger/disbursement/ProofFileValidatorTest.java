package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

/**
 * Content-based acceptance of a Proof of Payment (REQ-FUNC-DISB.3, ADR-0010 D1, D2). Signatures are typed by hand here.
 * Traceability (SRS Appendix F): TC-BB-DISB-03, TC-WB-DISB-03.
 */
class ProofFileValidatorTest {

	private static final long MAX = 100;
	private static final String KEY = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes());
	private static final byte[] PDF = { '%', 'P', 'D', 'F', '-', '1', '.', '4' };
	private static final byte[] JPEG = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2 };
	private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0 };

	private final ProofFileValidator validator = new ProofFileValidator(new ProofStorageProperties("dir", KEY, MAX));

	private static ProofUpload upload(byte[] content) {
		return new ProofUpload(content.length, new ByteArrayInputStream(content));
	}

	private static byte[] padded(byte[] start, int length) {
		byte[] out = new byte[length];
		System.arraycopy(start, 0, out, 0, start.length);
		return out;
	}

	private void assertRejected(ProofUpload upload) {
		assertThatThrownBy(() -> validator.validate(upload)).isInstanceOf(InvalidProofOfPaymentException.class)
				.hasMessage("A valid Proof of Payment file (PDF or image) is required");
	}

	// Given the bytes of a PDF, a JPEG and a PNG
	// When validated
	// Then each is accepted with the type its bytes say, and the content is returned unchanged
	@Test
	void reqFuncDisb3_givenPdfJpegPng_whenValidated_thenTypeFromBytes() {
		assertThat(validator.validate(upload(PDF)).type()).isEqualTo(ProofFileType.PDF);
		assertThat(validator.validate(upload(JPEG)).type()).isEqualTo(ProofFileType.JPEG);
		ValidatedProof png = validator.validate(upload(PNG));
		assertThat(png.type()).isEqualTo(ProofFileType.PNG);
		assertThat(png.content()).isEqualTo(PNG);
	}

	// Given no upload at all, a null stream, and an empty file
	// When validated
	// Then each is rejected with the one fixed text
	@Test
	void reqFuncDisb3_givenMissingOrEmpty_whenValidated_thenRejected() {
		assertRejected(null);
		assertRejected(new ProofUpload(5, null));
		assertRejected(upload(new byte[0]));
	}

	// Given text, a near-miss "%PDF" without the dash, a JPEG missing its third byte and a truncated PNG signature
	// When validated
	// Then all are rejected
	@Test
	void reqFuncDisb3_givenWrongOrIncompleteSignature_whenValidated_thenRejected() {
		assertRejected(upload("hello, this is not a proof".getBytes()));
		assertRejected(upload("%PDF".getBytes()));
		assertRejected(upload(new byte[] { (byte) 0xFF, (byte) 0xD8, 0x00 }));
		assertRejected(upload(new byte[] { (byte) 0x89, 'P', 'N', 'G' }));
	}

	// Given a file of exactly the maximum size and one byte more
	// When validated
	// Then the first is accepted and the second rejected
	@Test
	void reqFuncDisb3_givenMaxAndMaxPlusOne_whenValidated_thenBoundaryInclusive() {
		assertThat(validator.validate(upload(padded(PDF, (int) MAX))).content()).hasSize((int) MAX);
		assertRejected(upload(padded(PDF, (int) MAX + 1)));
	}

	// Given a declared size above the maximum, whatever the stream holds
	// When validated
	// Then it is rejected without reading the stream
	@Test
	void reqFuncDisb3_givenDeclaredOversize_whenValidated_thenRejectedBeforeReading() {
		AtomicBoolean read = new AtomicBoolean();
		InputStream tripwire = new InputStream() {
			@Override
			public int read() {
				read.set(true);
				return -1;
			}
		};

		assertRejected(new ProofUpload(MAX + 1, tripwire));

		assertThat(read).isFalse();
	}

	// Given a client that lies about the size (declares 1 byte, sends more than the maximum)
	// When validated
	// Then the bytes read decide: rejected, and never more than max + 1 bytes are read
	@Test
	void reqFuncDisb3_givenUnderstatedSize_whenValidated_thenBytesDecide() {
		AtomicBoolean overRead = new AtomicBoolean();
		InputStream endless = new InputStream() {
			private long served;

			@Override
			public int read() {
				overRead.set(++served > MAX + 1);
				return '%';
			}
		};

		assertRejected(new ProofUpload(1, endless));

		assertThat(overRead).isFalse();
	}

	// Given a stream that fails while being read, and a stream that must be closed
	// When validated
	// Then the failure is the same fixed rejection, and the stream is closed
	@Test
	void reqFuncDisb3_givenUnreadableStream_whenValidated_thenRejectedAndClosed() {
		AtomicBoolean closed = new AtomicBoolean();
		InputStream broken = new InputStream() {
			@Override
			public int read() throws IOException {
				throw new IOException("disk path /secret/location");
			}

			@Override
			public void close() {
				closed.set(true);
			}
		};

		assertThatThrownBy(() -> validator.validate(new ProofUpload(10, broken)))
				.isInstanceOf(InvalidProofOfPaymentException.class)
				.satisfies(e -> {
					assertThat(e.getMessage()).doesNotContain("secret");
					assertThat(e.getCause()).isNull();
				});
		assertThat(closed).isTrue();
	}

	// Given a validated proof
	// When printed
	// Then the content never appears
	@Test
	void reqNfSec31_givenValidatedProof_whenPrinted_thenNoContent() {
		assertThat(validator.validate(upload(PDF)).toString()).doesNotContain("PDF-1.4").contains("PDF");
		assertThat(upload(PDF).toString()).isEqualTo("ProofUpload");
	}
}
