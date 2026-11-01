package lk.lactoledger.aggregate;

/** The period as ISO dates (yyyy-MM-dd), both ends inclusive. */
public record PeriodView(String from, String to) {
}
