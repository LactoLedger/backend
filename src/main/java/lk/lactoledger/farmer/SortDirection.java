package lk.lactoledger.farmer;

import lk.lactoledger.common.InvalidRequestException;

/** Sort direction of a list: {@code asc} or {@code desc} in the request. */
public enum SortDirection {
	ASC,
	DESC;

	/** @param value the request value, or null for the default (desc) */
	static SortDirection parse(String value) {
		if (value == null) {
			return DESC;
		}
		return switch (value) {
			case "asc" -> ASC;
			case "desc" -> DESC;
			default -> throw new InvalidRequestException();
		};
	}
}
