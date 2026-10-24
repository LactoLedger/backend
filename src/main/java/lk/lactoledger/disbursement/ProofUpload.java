package lk.lactoledger.disbursement;

import java.io.InputStream;

/**
 * An uploaded Proof of Payment as the service sees it, free of web types: the size the client declared (used only to
 * refuse an obviously oversize file early) and the content. The client file name and media type are deliberately not
 * carried (ADR-0010 D1). toString prints nothing about the content.
 */
public record ProofUpload(long declaredSize, InputStream content) {

	@Override
	public String toString() {
		return "ProofUpload";
	}
}
