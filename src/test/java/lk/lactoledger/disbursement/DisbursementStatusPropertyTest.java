package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Properties of the Disbursement lifecycle (Rule 5, Rule 7, REQ-FUNC-DISB.4), stated as relations over canTransitionTo,
 * not as a copy of the table.
 * Traceability (SRS Appendix F): TC-BB-DISB-04, TC-WB-DISB-04.
 */
class DisbursementStatusPropertyTest {

	@Provide
	Arbitrary<DisbursementStatus> statuses() {
		return Arbitraries.of(DisbursementStatus.values());
	}

	@Provide
	Arbitrary<List<Integer>> choices() {
		return Arbitraries.integers().between(0, 1000).list().ofSize(10);
	}

	// Given any status
	// When asking whether it can move to itself
	// Then never (no self-loops)
	@Property
	void reqFuncDisb4_givenAnyStatus_whenMovingToItself_thenNever(@ForAll("statuses") DisbursementStatus status) {
		assertThat(status.canTransitionTo(status)).isFalse();
	}

	// Given any status
	// When asking whether it can move to INITIATED
	// Then never (INITIATED has no incoming edge)
	@Property
	void reqFuncDisb4_givenAnyStatus_whenMovingToInitiated_thenNever(@ForAll("statuses") DisbursementStatus from) {
		assertThat(from.canTransitionTo(DisbursementStatus.INITIATED)).isFalse();
	}

	// Given any status
	// When asking whether it can move to CONFIRMED
	// Then only PROOF_UPLOADED can (the one transition that later moves the Ledger, INV-05)
	@Property
	void reqFuncDisb5_givenAnyStatus_whenMovingToConfirmed_thenOnlyFromProofUploaded(
			@ForAll("statuses") DisbursementStatus from) {
		assertThat(from.canTransitionTo(DisbursementStatus.CONFIRMED))
				.isEqualTo(from == DisbursementStatus.PROOF_UPLOADED);
	}

	// Given DISPUTED or FLAGGED
	// When asking about any next status
	// Then nothing is allowed (both are terminal)
	@Property
	void reqFuncDisb6_givenDisputedOrFlagged_whenMovingAnywhere_thenNever(@ForAll("statuses") DisbursementStatus next) {
		assertThat(DisbursementStatus.DISPUTED.canTransitionTo(next)).isFalse();
		assertThat(DisbursementStatus.FLAGGED.canTransitionTo(next)).isFalse();
	}

	// Given any random walk from INITIATED that always takes an allowed edge
	// When it runs until no edge is left
	// Then no status repeats, it stops at a terminal status, and it takes at most 4 steps
	@Property
	void reqFuncDisb4_givenRandomWalkFromInitiated_whenWalking_thenAcyclicAndEndsWithinFourSteps(
			@ForAll("choices") List<Integer> choices) {
		DisbursementStatus current = DisbursementStatus.INITIATED;
		Set<DisbursementStatus> visited = new HashSet<>(Set.of(current));
		int steps = 0;
		for (int choice : choices) {
			List<DisbursementStatus> next = successors(current);
			if (next.isEmpty()) {
				break;
			}
			current = next.get(choice % next.size());
			assertThat(visited.add(current)).as("revisited %s", current).isTrue();
			steps++;
		}
		assertThat(successors(current)).as("walk ended before a terminal status").isEmpty();
		assertThat(steps).isBetween(1, 4);
	}

	private static List<DisbursementStatus> successors(DisbursementStatus from) {
		List<DisbursementStatus> next = new ArrayList<>();
		for (DisbursementStatus candidate : DisbursementStatus.values()) {
			if (from.canTransitionTo(candidate)) {
				next.add(candidate);
			}
		}
		return next;
	}
}
