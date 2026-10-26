package lk.lactoledger.pdpa;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

import lk.lactoledger.common.InvalidRequestException;

/**
 * Status of a Data Subject request (SRS Appendix B.11 `status`). "Overdue" is not a status: it is derived from OPEN and
 * the due date (ADR-0015 D5, D18). The only change is OPEN to FULFILLED, kept in one small transition map.
 */
public enum DataSubjectRequestStatus {
	OPEN, FULFILLED;

	private static final Map<DataSubjectRequestStatus, Set<DataSubjectRequestStatus>> TRANSITIONS = new EnumMap<>(
			DataSubjectRequestStatus.class);

	static {
		TRANSITIONS.put(OPEN, Set.of(FULFILLED));
		TRANSITIONS.put(FULFILLED, Set.of());
	}

	/** Whether a request in this status may move to {@code next}. */
	public boolean canMoveTo(DataSubjectRequestStatus next) {
		return TRANSITIONS.get(this).contains(next);
	}

	/**
	 * The exact upper-case name; null means the default OPEN.
	 *
	 * @throws InvalidRequestException for an unknown value
	 */
	public static DataSubjectRequestStatus parse(String value) {
		if (value == null) {
			return OPEN;
		}
		for (DataSubjectRequestStatus status : values()) {
			if (status.name().equals(value)) {
				return status;
			}
		}
		throw new InvalidRequestException();
	}
}
