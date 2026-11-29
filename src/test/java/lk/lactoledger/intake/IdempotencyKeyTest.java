package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import lk.lactoledger.common.InvalidRequestException;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/**
 * The Idempotency-Key header rules (REQ-NF-RELY-5.2, ADR-0019 D1). Plain unit tests, no Spring.
 * Traceability (SRS Appendix F): TC-RELY-02.
 */
class IdempotencyKeyTest {

	private static final String VALID = "9b2f7c1e-4d3a-4e8b-a1c6-0f5d2e7b3a49";

	// Given no header
	// When it is parsed
	// Then it is the "required" error, with the fixed text
	@Test
	void reqNfRely52_givenNoHeader_whenParsed_thenKeyRequired() {
		assertThatThrownBy(() -> IdempotencyKey.parse(null)).isInstanceOf(IdempotencyKeyRequiredException.class)
				.hasMessage("Idempotency-Key header is required");
	}

	// Given a header that is not a 36-character UUID (every position of the form is checked)
	// When it is parsed
	// Then it is "Invalid request"
	@Test
	void reqNfRely52_givenMalformedHeader_whenParsed_thenInvalidRequest() {
		String[] malformed = { "", " ", "key-1", VALID + "0", VALID.substring(1), VALID.replace("-", ""),
				VALID.replace('9', 'g'), " " + VALID, VALID + " ", "{" + VALID + "}", VALID.replace("-", "_"),
				"9b2f7c1e-4d3a-4e8b-a1c6-0f5d2e7b3a4٣", "9b2f7c1e4-d3a-4e8b-a1c6-0f5d2e7b3a49" };
		for (String header : malformed) {
			assertThatThrownBy(() -> IdempotencyKey.parse(header)).as("[" + header + "]")
					.isInstanceOf(InvalidRequestException.class).hasMessage("Invalid request");
		}
	}

	// Given a valid UUID in lower or upper case, and nil and max UUIDs
	// When it is parsed
	// Then it is accepted and stored in lower case
	@Test
	void reqNfRely52_givenValidUuid_whenParsed_thenLowerCased() {
		assertThat(IdempotencyKey.parse(VALID).value()).isEqualTo(VALID);
		assertThat(IdempotencyKey.parse(VALID.toUpperCase()).value()).isEqualTo(VALID);
		assertThat(IdempotencyKey.parse("00000000-0000-0000-0000-000000000000").value())
				.isEqualTo("00000000-0000-0000-0000-000000000000");
		assertThat(IdempotencyKey.parse("FFFFFFFF-FFFF-FFFF-FFFF-FFFFFFFFFFFF").value())
				.isEqualTo("ffffffff-ffff-ffff-ffff-ffffffffffff");
	}

	// Given a key
	// When it is printed
	// Then the value never appears (it must not reach a log)
	@Test
	void reqNfRely52_givenKey_whenPrinted_thenValueNotShown() {
		assertThat(IdempotencyKey.parse(VALID).toString()).isEqualTo("IdempotencyKey").doesNotContain("9b2f");
	}

	@Provide
	Arbitrary<UUID> uuids() {
		return Arbitraries.create(UUID::randomUUID);
	}

	// Given any UUID, in either letter case
	// When it is parsed
	// Then it is accepted and equals the lower-case form
	@Property(tries = 200)
	void reqNfRely52_givenAnyUuid_whenParsed_thenAcceptedAsLowerCase(@ForAll("uuids") UUID uuid) {
		assertThat(IdempotencyKey.parse(uuid.toString().toUpperCase()).value()).isEqualTo(uuid.toString());
		assertThat(IdempotencyKey.parse(uuid.toString())).isEqualTo(new IdempotencyKey(uuid.toString()));
	}
}
