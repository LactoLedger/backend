package lk.lactoledger.pricing;

import java.math.BigDecimal;

/** The three computed values of one Milk Intake, already at their column scales (D3): NF 4 dp, SNF 2 dp, payout 2 dp. */
public record PricedIntake(BigDecimal nf, BigDecimal snf, BigDecimal payout) {
}
