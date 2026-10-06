package lk.lactoledger.farmer;

import lk.lactoledger.auth.PhoneType;

/** The Farmer's phone type and what it decides: Farmer Portal eligibility only (REQ-FUNC-FARMCC.4, REQ-FUNC-AUTH.2). */
public record PhoneTypeView(String farmerId, PhoneType phoneType, boolean farmerPortalEligible) {
}
