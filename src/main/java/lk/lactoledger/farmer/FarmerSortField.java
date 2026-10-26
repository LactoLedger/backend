package lk.lactoledger.farmer;

import lk.lactoledger.common.InvalidRequestException;

/**
 * The closed set of Farmer list sort columns; the request value is mapped here, never put into SQL. The mobile number
 * is no longer one of them: it is stored encrypted and cannot be ordered (ADR-0015 D1).
 */
public enum FarmerSortField {
	CREATED_AT("createdAt");

	private final String parameter;

	FarmerSortField(String parameter) {
		this.parameter = parameter;
	}

	/** @param value the request value, or null for the default (createdAt) */
	static FarmerSortField parse(String value) {
		if (value == null) {
			return CREATED_AT;
		}
		for (FarmerSortField field : values()) {
			if (field.parameter.equals(value)) {
				return field;
			}
		}
		throw new InvalidRequestException();
	}
}
