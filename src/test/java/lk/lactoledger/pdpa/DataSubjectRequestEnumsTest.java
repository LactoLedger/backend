package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import lk.lactoledger.common.InvalidRequestException;

import org.junit.jupiter.api.Test;

/** The status transition map and the closed sets of request type and status (ADR-0015 D5, D6). Plain JUnit. */
class DataSubjectRequestEnumsTest {

	// Given the two statuses
	// When asking which moves are allowed
	// Then only OPEN to FULFILLED; nothing leaves FULFILLED and nothing stays put
	@Test
	void reqFuncPdpa3_givenStatuses_whenAskingTransitions_thenOnlyOpenToFulfilled() {
		assertThat(DataSubjectRequestStatus.OPEN.canMoveTo(DataSubjectRequestStatus.FULFILLED)).isTrue();
		assertThat(DataSubjectRequestStatus.OPEN.canMoveTo(DataSubjectRequestStatus.OPEN)).isFalse();
		assertThat(DataSubjectRequestStatus.FULFILLED.canMoveTo(DataSubjectRequestStatus.OPEN)).isFalse();
		assertThat(DataSubjectRequestStatus.FULFILLED.canMoveTo(DataSubjectRequestStatus.FULFILLED)).isFalse();
	}

	// Given the exact status names, null, and near misses
	// When parsed
	// Then the names and null (default OPEN) are accepted and everything else is the generic 400
	@Test
	void reqFuncPdpa3_givenStatusValues_whenParsing_thenClosedSetWithOpenDefault() {
		assertThat(DataSubjectRequestStatus.parse(null)).isEqualTo(DataSubjectRequestStatus.OPEN);
		assertThat(DataSubjectRequestStatus.parse("OPEN")).isEqualTo(DataSubjectRequestStatus.OPEN);
		assertThat(DataSubjectRequestStatus.parse("FULFILLED")).isEqualTo(DataSubjectRequestStatus.FULFILLED);
		for (String bad : new String[] { "", " OPEN", "open", "OVERDUE", "Fulfilled" }) {
			assertThatThrownBy(() -> DataSubjectRequestStatus.parse(bad)).as(bad)
					.isInstanceOf(InvalidRequestException.class);
		}
	}

	// Given the exact type names, null, and near misses
	// When parsed
	// Then the two names are accepted and everything else, null included, is the generic 400
	@Test
	void reqFuncPdpa3_givenTypeValues_whenParsing_thenClosedSet() {
		assertThat(DataSubjectRequestType.parse("ACCESS")).isEqualTo(DataSubjectRequestType.ACCESS);
		assertThat(DataSubjectRequestType.parse("ERASURE")).isEqualTo(DataSubjectRequestType.ERASURE);
		for (String bad : new String[] { null, "", "access", " ACCESS", "DELETE", "ERASE" }) {
			assertThatThrownBy(() -> DataSubjectRequestType.parse(bad)).as(String.valueOf(bad))
					.isInstanceOf(InvalidRequestException.class);
		}
	}
}
