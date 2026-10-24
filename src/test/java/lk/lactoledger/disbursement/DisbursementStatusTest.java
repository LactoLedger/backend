package lk.lactoledger.disbursement;

import static lk.lactoledger.disbursement.DisbursementStatus.CONFIRMED;
import static lk.lactoledger.disbursement.DisbursementStatus.DISPUTED;
import static lk.lactoledger.disbursement.DisbursementStatus.FLAGGED;
import static lk.lactoledger.disbursement.DisbursementStatus.INITIATED;
import static lk.lactoledger.disbursement.DisbursementStatus.PROOF_UPLOADED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The Disbursement lifecycle table (Rule 5, Rule 7, REQ-FUNC-DISB.4). The expected edges are typed by hand here as text,
 * not derived from the production map.
 * Traceability (SRS Appendix F): TC-BB-DISB-04 (table only), TC-WB-DISB-04.
 */
class DisbursementStatusTest {

	/** Every allowed edge, and only these. */
	private static final Set<String> EDGES = Set.of("INITIATED->PROOF_UPLOADED", "PROOF_UPLOADED->CONFIRMED",
			"CONFIRMED->DISPUTED", "CONFIRMED->FLAGGED");

	// Given the five statuses
	// When every ordered pair is asked
	// Then exactly the four hand-typed edges are allowed (25 pairs: 4 true, 21 false)
	@Test
	void reqFuncDisb4_givenAllPairs_whenAskingCanTransitionTo_thenExactlyTheFourEdges() {
		int allowed = 0;
		for (DisbursementStatus from : DisbursementStatus.values()) {
			for (DisbursementStatus to : DisbursementStatus.values()) {
				boolean expected = EDGES.contains(from + "->" + to);
				assertThat(from.canTransitionTo(to)).as("%s -> %s", from, to).isEqualTo(expected);
				allowed += expected ? 1 : 0;
			}
		}
		assertThat(allowed).isEqualTo(EDGES.size());
	}

	// Given a CONFIRMED Disbursement
	// When asking about DISPUTED and FLAGGED
	// Then both are allowed (D1: FLAGGED is a reserved synonym of DISPUTED)
	@Test
	void reqFuncDisb6_givenConfirmed_whenAskingAboutDisputedAndFlagged_thenBothAllowed() {
		assertThat(CONFIRMED.canTransitionTo(DISPUTED)).isTrue();
		assertThat(CONFIRMED.canTransitionTo(FLAGGED)).isTrue();
	}

	// Given any status
	// When asked about a null next status
	// Then false, and nothing is thrown
	@Test
	void reqFuncDisb4_givenNullNext_whenAsking_thenFalseForEveryStatus() {
		for (DisbursementStatus from : DisbursementStatus.values()) {
			assertThat(from.canTransitionTo(null)).isFalse();
		}
	}

	// Given the steps INITIATED and PROOF_UPLOADED
	// When trying to skip ahead or go backwards
	// Then every skip and every step back is refused
	@Test
	void reqFuncDisb4_givenSkipOrBackward_whenAsking_thenRefused() {
		assertThat(INITIATED.canTransitionTo(CONFIRMED)).isFalse();
		assertThat(INITIATED.canTransitionTo(DISPUTED)).isFalse();
		assertThat(PROOF_UPLOADED.canTransitionTo(INITIATED)).isFalse();
		assertThat(CONFIRMED.canTransitionTo(PROOF_UPLOADED)).isFalse();
		assertThat(DISPUTED.canTransitionTo(CONFIRMED)).isFalse();
		assertThat(FLAGGED.canTransitionTo(DISPUTED)).isFalse();
	}
}
