package lk.lactoledger.disbursement;

/** A Proof of Payment that passed ProofFileValidator: the type detected from the bytes, and the bytes. toString prints no content. */
public record ValidatedProof(ProofFileType type, byte[] content) {

	@Override
	public String toString() {
		return "ValidatedProof[type=" + type + "]";
	}
}
