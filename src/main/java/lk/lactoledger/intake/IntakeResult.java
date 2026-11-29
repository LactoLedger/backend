package lk.lactoledger.intake;

/** The outcome of recording an Intake: the record, and whether it is an earlier one replayed (200) or new (201). */
public record IntakeResult(IntakeResponse response, boolean replayed) {
}
