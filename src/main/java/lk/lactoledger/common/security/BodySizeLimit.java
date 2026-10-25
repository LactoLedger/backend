package lk.lactoledger.common.security;

/**
 * The size decision for a request body, kept apart from the servlet code so it can be tested alone: a body is
 * accepted exactly when its length in bytes is at most the limit (ADR-0014 D23).
 */
public record BodySizeLimit(int maxBytes) {

	public BodySizeLimit {
		if (maxBytes < 1) {
			throw new IllegalArgumentException("maxBytes must be positive");
		}
	}

	public boolean accepts(long length) {
		return length <= maxBytes;
	}
}
