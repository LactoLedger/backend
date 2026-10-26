package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import lk.lactoledger.db.PiiFixtures;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/**
 * ADR-0015 D19 / V20: the contact details, bank name and holder name round trip through the PII protector at their
 * full service limits (255, 100 and 100 characters, 4 UTF-8 bytes each), and the longest stored value fits the widths
 * that V20 sets (SchemaMatchesAppendixBTest checks the real columns). All values are fake.
 * Traceability (SRS Appendix F): REQ-FUNC-PDPA.4, REQ-NF-SEC-3.1.
 */
class FarmerTextProtectionPropertyTest {

	static final int CONTACT_COLUMN_WIDTH = 1536;
	static final int BANK_TEXT_COLUMN_WIDTH = 640;
	/** U+1F600, four bytes in UTF-8 and one code point. */
	private static final String FOUR_BYTE = new String(Character.toChars(0x1F600));

	@Provide
	Arbitrary<String> contactText() {
		return Arbitraries.strings().all().ofMinLength(0).ofMaxLength(255).filter(FarmerTextProtectionPropertyTest::hasNoLoneSurrogate)
				.filter(s -> s.codePointCount(0, s.length()) <= 255);
	}

	@Provide
	Arbitrary<String> fourByteContact() {
		return Arbitraries.integers().between(0, 255).map(FOUR_BYTE::repeat);
	}

	private static boolean hasNoLoneSurrogate(String s) {
		return new String(s.getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.charset.StandardCharsets.UTF_8)
				.equals(s);
	}

	// Given any contact text of at most 255 characters
	// When protected and revealed for a Farmer
	// Then the original comes back and the stored value fits the contact_details column
	@Property(tries = 300)
	void reqFuncPdpa4_givenAnyContactText_whenProtectedAndRevealed_thenRoundTripAndFitsColumn(
			@ForAll("contactText") String text) {
		String farmerId = UUID.randomUUID().toString();
		String stored = PiiFixtures.cipher(farmerId, text);
		assertThat(PiiFixtures.reveal(farmerId, stored)).isEqualTo(text);
		assertThat(stored.length()).isLessThanOrEqualTo(CONTACT_COLUMN_WIDTH);
	}

	// Given contact text made only of 4-byte characters, 0 to 255 of them
	// When protected and revealed
	// Then it round trips and still fits
	@Property(tries = 100)
	void reqFuncPdpa4_givenFourByteContactText_whenProtectedAndRevealed_thenRoundTripAndFitsColumn(
			@ForAll("fourByteContact") String text) {
		String farmerId = UUID.randomUUID().toString();
		String stored = PiiFixtures.cipher(farmerId, text);
		assertThat(PiiFixtures.reveal(farmerId, stored)).isEqualTo(text);
		assertThat(stored.length()).isLessThanOrEqualTo(CONTACT_COLUMN_WIDTH);
	}

	// Given the longest possible values (255 and 100 characters of 4 bytes each)
	// When protected
	// Then the stored length is exactly the arithmetic of the V20 comment (1403 and 575) and below the column widths
	@Test
	void reqFuncPdpa4_givenLongestPossibleValues_whenProtected_thenStoredLengthFitsWidths() {
		String farmerId = UUID.randomUUID().toString();
		String contact = PiiFixtures.cipher(farmerId, FOUR_BYTE.repeat(255));
		String bank = PiiFixtures.cipher(farmerId, FOUR_BYTE.repeat(100));
		assertThat(contact).hasSize(1403);
		assertThat(bank).hasSize(575);
		assertThat(contact.length()).isLessThan(CONTACT_COLUMN_WIDTH);
		assertThat(bank.length()).isLessThan(BANK_TEXT_COLUMN_WIDTH);
	}
}
