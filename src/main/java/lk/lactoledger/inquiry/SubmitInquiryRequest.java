package lk.lactoledger.inquiry;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Body of {@code POST /api/v1/inquiries}: {@code inquiryText} and nothing else (ADR-0014 D18). Spring Boot ignores
 * unknown JSON properties by default, so every other property lands in {@link #unknown} and the controller refuses
 * the request. No Collection Center id is read from the request. Holds free text, so it prints only its class name.
 */
public final class SubmitInquiryRequest {

	private String inquiryText;
	private boolean unknown;

	@JsonProperty("inquiryText")
	public void setInquiryText(String inquiryText) {
		this.inquiryText = inquiryText;
	}

	/** Called by Jackson for every property other than {@code inquiryText}; only the fact is kept, never the value. */
	@JsonAnySetter
	void unknownProperty(String name, Object value) {
		this.unknown = true;
	}

	public String inquiryText() {
		return inquiryText;
	}

	public boolean hasUnknownProperty() {
		return unknown;
	}

	@Override
	public String toString() {
		return "SubmitInquiryRequest";
	}
}
