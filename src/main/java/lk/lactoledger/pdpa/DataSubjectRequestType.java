package lk.lactoledger.pdpa;

import lk.lactoledger.common.InvalidRequestException;

/** The two kinds of Data Subject request (REQ-FUNC-PDPA.3, SRS Appendix B.11 `request_type`). */
public enum DataSubjectRequestType {
	ACCESS, ERASURE;

	/**
	 * The exact upper-case name, nothing else: no trimming, no case folding (like the other closed sets of the API).
	 *
	 * @throws InvalidRequestException for null or an unknown value
	 */
	public static DataSubjectRequestType parse(String value) {
		for (DataSubjectRequestType type : values()) {
			if (type.name().equals(value)) {
				return type;
			}
		}
		throw new InvalidRequestException();
	}
}
