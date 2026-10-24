package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.util.Base64;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Properties of the Proof of Payment validator (REQ-FUNC-DISB.3, ADR-0010 D1): the type comes from the bytes alone, so
 * no declared name or media type can change the outcome (they are not even inputs). Signatures are typed by hand.
 * Traceability (SRS Appendix F): TC-BB-DISB-03, TC-WB-DISB-03.
 */
class ProofFileValidatorPropertyTest {

	private static final long MAX = 300;
	private static final String KEY = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes());
	private static final byte[][] SIGNATURES = { { '%', 'P', 'D', 'F', '-' }, { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF },
			{ (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A } };
	private static final ProofFileType[] TYPES = { ProofFileType.PDF, ProofFileType.JPEG, ProofFileType.PNG };

	private final ProofFileValidator validator = new ProofFileValidator(new ProofStorageProperties("dir", KEY, MAX));

	private static ProofUpload upload(byte[] content, long declared) {
		return new ProofUpload(declared, new ByteArrayInputStream(content));
	}

	@Provide
	Arbitrary<byte[]> tails() {
		return Arbitraries.bytes().array(byte[].class).ofMinSize(0).ofMaxSize(150);
	}

	/** First byte is none of 0x25, 0xFF, 0x89, so no signature can match (checked by hand, not by detect). */
	@Provide
	Arbitrary<byte[]> noSignature() {
		Arbitrary<Byte> first = Arbitraries.bytes().filter(b -> b != 0x25 && b != (byte) 0xFF && b != (byte) 0x89);
		return first.flatMap(f -> Arbitraries.bytes().array(byte[].class).ofMinSize(0).ofMaxSize(150)
				.map(rest -> {
					byte[] out = new byte[rest.length + 1];
					out[0] = f;
					System.arraycopy(rest, 0, out, 1, rest.length);
					return out;
				}));
	}

	// Given any bytes that start with a valid signature, and any declared size within the limit
	// When validated
	// Then they are accepted as exactly the type of that signature, whatever follows
	@Property(tries = 300)
	void reqFuncDisb3_givenSignaturePlusAnyBytes_whenValidated_thenAcceptedAsThatType(@ForAll("tails") byte[] tail,
			@ForAll("kinds") int kind, @ForAll("declared") long declared) {
		byte[] content = new byte[SIGNATURES[kind].length + tail.length];
		System.arraycopy(SIGNATURES[kind], 0, content, 0, SIGNATURES[kind].length);
		System.arraycopy(tail, 0, content, SIGNATURES[kind].length, tail.length);

		ValidatedProof proof = validator.validate(upload(content, declared));

		assertThat(proof.type()).isEqualTo(TYPES[kind]);
		assertThat(proof.content()).isEqualTo(content);
	}

	@Provide
	Arbitrary<Integer> kinds() {
		return Arbitraries.integers().between(0, 2);
	}

	@Provide
	Arbitrary<Long> declared() {
		return Arbitraries.longs().between(-5, MAX);
	}

	// Given any non-empty bytes whose first byte cannot start a signature
	// When validated
	// Then they are rejected with the fixed error
	@Property(tries = 300)
	void reqFuncDisb3_givenNoSignature_whenValidated_thenRejected(@ForAll("noSignature") byte[] content) {
		assertThatThrownBy(() -> validator.validate(upload(content, content.length)))
				.isInstanceOf(InvalidProofOfPaymentException.class);
	}

	// Given a valid signature padded to any length from 1 up to twice the maximum
	// When validated
	// Then it is accepted iff the length is at most the maximum
	@Property(tries = 200)
	void reqFuncDisb3_givenAnyLength_whenValidated_thenAcceptedIffWithinMax(
			@ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 600) int length) {
		byte[] content = new byte[Math.max(length, 5)];
		System.arraycopy(SIGNATURES[0], 0, content, 0, 5);
		if (content.length <= MAX) {
			assertThat(validator.validate(upload(content, content.length)).type()).isEqualTo(ProofFileType.PDF);
		}
		else {
			assertThatThrownBy(() -> validator.validate(upload(content, content.length)))
					.isInstanceOf(InvalidProofOfPaymentException.class);
		}
	}
}
