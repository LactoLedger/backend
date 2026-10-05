package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

/** Property tests (jqwik). The secret is clearly fake. */
class JwtTokenProviderPropertyTest {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-05T08:00:00Z"), ZoneOffset.UTC);
	private final JwtTokenProvider provider = new JwtTokenProvider(
			new JwtProperties("fake-property-test-secret-at-least-32-bytes", 60), CLOCK);

	@Provide
	Arbitrary<AuthenticatedPrincipal> principals() {
		Arbitrary<String> ids = Arbitraries.strings().alpha().numeric().withChars('-').ofMinLength(1)
				.ofMaxLength(36);
		Arbitrary<AuthenticatedPrincipal> farmers = ids.map(id -> new AuthenticatedPrincipal(id, Role.FARMER, null, id));
		Arbitrary<AuthenticatedPrincipal> staff = Combinators.combine(ids, ids, Arbitraries.of(
				Role.COLLECTION_CENTER_STAFF, Role.COLLECTION_CENTER_ADMIN))
				.as((id, center, role) -> new AuthenticatedPrincipal(id, role, center, null));
		Arbitrary<AuthenticatedPrincipal> aggregators = ids
				.map(id -> new AuthenticatedPrincipal(id, Role.AGGREGATOR_MANAGEMENT, null, null));
		return Arbitraries.oneOf(farmers, staff, aggregators);
	}

	// Given any valid principal of any of the four roles
	// When a token is issued and validated
	// Then the same principal comes back (REQ-FUNC-AUTH.1, .2, .4)
	@Property
	void reqFuncAuth1_givenAnyValidPrincipal_whenIssuedAndValidated_thenEqualPrincipal(
			@ForAll("principals") AuthenticatedPrincipal principal) {
		assertThat(provider.validate(provider.issue(principal))).isEqualTo(principal);
	}

	// Given any valid token
	// When exactly one byte is changed to a different ASCII byte
	// Then validation throws InvalidTokenException, or (only when the change is invisible after Base64URL decoding,
	//      e.g. unused trailing bits) returns the identical principal. It never returns a different one.
	@Property
	void reqFuncAuth5_givenAnySingleByteMutation_whenValidated_thenNeverADifferentPrincipal(
			@ForAll("principals") AuthenticatedPrincipal principal, @ForAll int position,
			@ForAll @IntRange(min = 1, max = 127) int mask) {
		byte[] bytes = provider.issue(principal).getBytes(StandardCharsets.US_ASCII);
		bytes[Math.floorMod(position, bytes.length)] ^= (byte) mask;
		String mutated = new String(bytes, StandardCharsets.US_ASCII);
		try {
			assertThat(provider.validate(mutated)).isEqualTo(principal);
		}
		catch (InvalidTokenException expected) {
			assertThat(expected).hasMessage("Invalid or expired authentication token");
		}
	}
}
