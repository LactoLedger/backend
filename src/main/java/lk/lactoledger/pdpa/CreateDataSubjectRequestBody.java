package lk.lactoledger.pdpa;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Body of {@code POST /api/v1/pdpa/requests}: {@code farmerId} and {@code requestType} and nothing else (ADR-0015 D6).
 * Spring Boot ignores unknown JSON properties by default, so every other property lands in {@link #unknown} and the
 * controller refuses the request, as it does for the Inquiry body. A Collection Center id in the body is therefore a
 * 400, never read. Prints only its class name.
 */
public final class CreateDataSubjectRequestBody {

	private String farmerId;
	private String requestType;
	private boolean unknown;

	@JsonProperty("farmerId")
	public void setFarmerId(String farmerId) {
		this.farmerId = farmerId;
	}

	@JsonProperty("requestType")
	public void setRequestType(String requestType) {
		this.requestType = requestType;
	}

	/** Called by Jackson for every other property; only the fact is kept, never the value. */
	@JsonAnySetter
	void unknownProperty(String name, Object value) {
		this.unknown = true;
	}

	public String farmerId() {
		return farmerId;
	}

	public String requestType() {
		return requestType;
	}

	public boolean hasUnknownProperty() {
		return unknown;
	}

	@Override
	public String toString() {
		return "CreateDataSubjectRequestBody";
	}
}
