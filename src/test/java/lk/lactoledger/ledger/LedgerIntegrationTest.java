package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The Ledger increase and decrease paths on a real MySQL 8.4 (REQ-FUNC-LEDGER.2 to .5, .7; ADR-0007 L2 to L5). Not
 * @Transactional: each step runs in its own committed TransactionTemplate, and the class deletes what it created.
 * Fake values only.
 * Traceability (SRS Appendix F): TC-BB-LEDGER-01, TC-BB-LEDGER-02, TC-BB-LEDGER-03, TC-BB-LEDGER-04, TC-BB-LEDGER-06,
 * TC-WB-LEDGER-01, TC-WB-LEDGER-02, TC-WB-LEDGER-03, TC-WB-LEDGER-04.
 */
class LedgerIntegrationTest extends AbstractMySqlIntegrationTest {

	@Autowired
	private LedgerService service;
	@Autowired
	private lk.lactoledger.farmer.FarmerCCService farmerService;
	@Autowired
	private PlatformTransactionManager transactionManager;

	private LedgerTestSupport support;
	private TransactionTemplate tx;
	private String center;

	@BeforeEach
	void setUp() {
		support = new LedgerTestSupport(jdbcTemplate);
		tx = new TransactionTemplate(transactionManager);
		center = support.center();
		LedgerTestSupport.actAsStaff(center);
	}

	@AfterEach
	void cleanUp() {
		support.cleanUp();
	}

	private LedgerEntryResult lockAndApply(String farmer, String intake, String amount) {
		return tx.execute(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			return service.applyIntakeIncrease(ledger, intake, new BigDecimal(amount));
		});
	}

	private LedgerEntryResult lockAndDecrease(String farmer, String disbursement, String amount) {
		return tx.execute(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			return service.applyDisbursementDecrease(ledger, disbursement, new BigDecimal(amount));
		});
	}

	// Given a Farmer registered through the real registration service
	// When the Ledger record is inspected
	// Then the balance is 0.00 and the mutation history is empty (REQ-FUNC-LEDGER.1). The column list itself is
	//      covered by SchemaMatchesAppendixBTest and Component2AttributesWhiteBoxTest, not repeated here.
	@Test
	void reqFuncLedger1_givenNewlyRegisteredFarmer_whenInspected_thenBalanceZeroAndHistoryEmpty() {
		String farmer = farmerService.registerFarmer(new CenterScope(center), "07" + System.nanoTime(),
				lk.lactoledger.auth.PhoneType.FEATURE_PHONE, null).farmerId();
		support.track(farmer);

		assertThat(support.balance(farmer)).isEqualByComparingTo("0.00");
		assertThat(support.entryCount(farmer)).isZero();
		LedgerAudit audit = service.replayBalance(new CenterScope(center), farmer);
		assertThat(audit.replayedBalance()).isEqualByComparingTo("0.00");
		assertThat(audit.consistent()).isTrue();
	}

	// Given a Farmer with balance B = 100.00 and an Intake with payout X = 25.50
	// When the increase is applied in a transaction
	// Then the stored balance is exactly B + X, and one INTAKE_INCREASE entry exists with the expected columns
	@Test
	void reqFuncLedger2_givenFarmerAndIntake_whenIncreaseApplied_thenBalanceIsBPlusXAndOneEntry() {
		String farmer = support.farmer(center, "100.00");
		String intake = support.intake(farmer, center, "25.50");

		LedgerEntryResult result = lockAndApply(farmer, intake, "25.50");

		assertThat(support.balance(farmer)).isEqualByComparingTo("125.50");
		assertThat(result.resultingBalance()).isEqualByComparingTo("125.50");
		List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT * FROM ledger_entry WHERE farmer_id = ?",
				farmer);
		assertThat(rows).hasSize(1);
		Map<String, Object> row = rows.get(0);
		assertThat(row.get("ledger_entry_id")).isEqualTo(result.ledgerEntryId());
		assertThat(row.get("event_type")).isEqualTo("INTAKE_INCREASE");
		assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("25.50");
		assertThat(row.get("source_intake_id")).isEqualTo(intake);
		assertThat(row.get("source_disbursement_id")).isNull();
		assertThat((BigDecimal) row.get("resulting_balance")).isEqualByComparingTo("125.50");
		assertThat(row.get("created_at")).isNotNull();
	}

	// Given a new Farmer (balance 0.00) and three Intakes applied one after another
	// When the history is replayed from zero
	// Then the replayed balance equals the stored balance, and each entry's resulting balance is the running total
	@Test
	void reqFuncLedger7_givenSeveralIncreases_whenReplayingHistoryFromZero_thenEqualsStoredBalance() {
		String farmer = support.farmer(center, "0.00");
		String[] amounts = { "10.10", "0.00", "250.35" };
		for (String amount : amounts) {
			lockAndApply(farmer, support.intake(farmer, center, amount), amount);
		}

		BigDecimal replayed = BigDecimal.ZERO;
		List<Map<String, Object>> history = jdbcTemplate.queryForList(
				"SELECT amount, resulting_balance FROM ledger_entry WHERE farmer_id = ? ORDER BY resulting_balance, amount DESC",
				farmer);
		assertThat(history).hasSize(3);
		for (Map<String, Object> entry : history) {
			replayed = replayed.add((BigDecimal) entry.get("amount"));
			assertThat((BigDecimal) entry.get("resulting_balance")).isEqualByComparingTo(replayed);
		}
		assertThat(replayed).isEqualByComparingTo(support.balance(farmer)).isEqualByComparingTo("260.45");
	}

	// Given no surrounding transaction
	// When the Ledger is locked or an increase is applied
	// Then both fail (propagation MANDATORY) and nothing is written
	@Test
	void reqFuncLedger2_givenNoTransaction_whenUsingLedger_thenFails() {
		String farmer = support.farmer(center, "5.00");
		String intake = support.intake(farmer, center, "1.00");

		assertThatThrownBy(() -> service.lockLedger(new CenterScope(center), farmer))
				.isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
		LockedLedger forged = new LockedLedger(new CenterScope(center), farmer, new BigDecimal("5.00"));
		assertThatThrownBy(() -> service.applyIntakeIncrease(forged, intake, BigDecimal.ONE))
				.isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
		assertThat(support.balance(farmer)).isEqualByComparingTo("5.00");
		assertThat(support.entryCount(farmer)).isZero();
	}

	// Given an increase applied inside a transaction
	// When an exception follows in the same transaction
	// Then the balance and the entries are exactly as before (atomicity)
	@Test
	void reqFuncLedger2_givenExceptionAfterApply_whenTransactionRollsBack_thenBalanceAndEntriesUnchanged() {
		String farmer = support.farmer(center, "40.00");
		String intake = support.intake(farmer, center, "9.99");

		assertThatThrownBy(() -> tx.execute(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			service.applyIntakeIncrease(ledger, intake, new BigDecimal("9.99"));
			throw new IllegalStateException("simulated failure after apply");
		})).isInstanceOf(IllegalStateException.class);

		assertThat(support.balance(farmer)).isEqualByComparingTo("40.00");
		assertThat(support.entryCount(farmer)).isZero();
	}

	// Given an Intake that already has its INTAKE_INCREASE
	// When a second increase is applied for the same Intake
	// Then it is rejected and nothing changes (exactly one increase per Intake)
	@Test
	void reqFuncLedger2_givenIntakeAlreadyApplied_whenAppliedAgain_thenRejectedAndNothingChanges() {
		String farmer = support.farmer(center, "0.00");
		String intake = support.intake(farmer, center, "30.00");
		lockAndApply(farmer, intake, "30.00");

		assertThatThrownBy(() -> lockAndApply(farmer, intake, "30.00")).isInstanceOf(IllegalStateException.class)
				.hasMessage(LedgerService.DUPLICATE_INTAKE);

		assertThat(support.balance(farmer)).isEqualByComparingTo("30.00");
		assertThat(support.entryCount(farmer)).isEqualTo(1);
	}

	// Given an Intake that belongs to another Farmer
	// When it is applied to this Farmer's Ledger
	// Then it is rejected and the transaction leaves balance and entries unchanged
	@Test
	void reqFuncLedger5_givenIntakeOfOtherFarmer_whenApplying_thenRejectedAndNothingChanges() {
		String farmer = support.farmer(center, "10.00");
		String other = support.farmer(center, "10.00");
		String foreignIntake = support.intake(other, center, "5.00");

		assertThatThrownBy(() -> lockAndApply(farmer, foreignIntake, "5.00"))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.INTAKE_NOT_FOR_FARMER);

		assertThat(support.balance(farmer)).isEqualByComparingTo("10.00");
		assertThat(support.balance(other)).isEqualByComparingTo("10.00");
		assertThat(support.entryCount(farmer) + support.entryCount(other)).isZero();
	}

	// Given a Farmer of another Collection Center
	// When this center's staff lock that Farmer's Ledger
	// Then ResourceNotFoundException (the same as for a missing Farmer) and nothing changes
	@Test
	void reqFuncLedger5_givenFarmerOfOtherCenter_whenLocking_thenNotFoundAndNothingChanges() {
		String otherCenter = support.center();
		String farmer = support.farmer(otherCenter, "70.00");

		assertThatThrownBy(() -> tx.execute(status -> service.lockLedger(new CenterScope(center), farmer)))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> tx.execute(status -> service.lockLedger(new CenterScope(center), "no-such-farmer")))
				.isInstanceOf(ResourceNotFoundException.class);

		assertThat(support.balance(farmer)).isEqualByComparingTo("70.00");
		assertThat(support.entryCount(farmer)).isZero();
	}

	// Given a Farmer scope or an Aggregate scope, and a caller who is a Farmer
	// When they try to use the Ledger
	// Then they are refused and nothing changes
	@Test
	void reqFuncLedger5_givenWrongScopeOrRole_whenUsingLedger_thenRefused() {
		String farmer = support.farmer(center, "20.00");

		assertThatThrownBy(() -> tx.execute(status -> service.lockLedger(new FarmerScope(farmer), farmer)))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> tx.execute(status -> service.lockLedger(new AggregateScope(), farmer)))
				.isInstanceOf(AccessDeniedException.class);

		LedgerTestSupport.actAs(Role.FARMER, null, farmer);
		assertThatThrownBy(() -> tx.execute(status -> service.lockLedger(new CenterScope(center), farmer)))
				.isInstanceOf(AccessDeniedException.class);
		LedgerTestSupport.actAs(Role.AGGREGATOR_MANAGEMENT, null, null);
		assertThatThrownBy(() -> tx.execute(status -> service.lockLedger(new CenterScope(center), farmer)))
				.isInstanceOf(AccessDeniedException.class);

		assertThat(support.balance(farmer)).isEqualByComparingTo("20.00");
	}

	// Given a Farmer near the column maximum
	// When an increase would overflow DECIMAL(15,2)
	// Then it is rejected before any write
	@Test
	void reqFuncLedger2_givenOverflowingIncrease_whenApplying_thenRejectedBeforeWrite() {
		String farmer = support.farmer(center, "9999999999999.99");
		String intake = support.intake(farmer, center, "0.01");

		assertThatThrownBy(() -> lockAndApply(farmer, intake, "0.01")).isInstanceOf(IllegalStateException.class);

		assertThat(support.balance(farmer)).isEqualByComparingTo("9999999999999.99");
		assertThat(support.entryCount(farmer)).isZero();
	}

	// Given a Farmer with balance 500 and a CONFIRMED Disbursement of 600
	// When the pre-check runs and the decrease is applied
	// Then the pre-check is true, the decrease is rejected (REQ-FUNC-LEDGER.4), and balance and entries are unchanged
	@Test
	void reqFuncLedger4_givenBalance500_whenDisbursement600_thenPreCheckTrueAndDecreaseRejectedBalanceUnchanged() {
		String farmer = support.farmer(center, "500.00");
		String disbursement = support.disbursement(farmer, support.staff(center), "CONFIRMED", "600.00");

		assertThat(service.wouldGoNegative(new CenterScope(center), farmer, new BigDecimal("600"))).isTrue();
		assertThat(service.wouldGoNegative(new CenterScope(center), farmer, new BigDecimal("500"))).isFalse();
		assertThatThrownBy(() -> lockAndDecrease(farmer, disbursement, "600.00"))
				.isInstanceOf(InsufficientLedgerBalanceException.class);

		assertThat(support.balance(farmer)).isEqualByComparingTo("500.00");
		assertThat(support.entryCount(farmer)).isZero();
	}

	// Given balance 500 and a CONFIRMED Disbursement of 200
	// When the decrease is applied
	// Then the balance is 300 and one DISBURSEMENT_DECREASE entry exists: negative amount, source_disbursement_id set,
	//      source_intake_id NULL, resulting_balance 300
	@Test
	void reqFuncLedger3_givenConfirmedDisbursement_whenDecreaseApplied_thenBalance300AndOneNegativeEntry() {
		String farmer = support.farmer(center, "500.00");
		String disbursement = support.disbursement(farmer, support.staff(center), "CONFIRMED", "200.00");

		LedgerEntryResult result = lockAndDecrease(farmer, disbursement, "200.00");

		assertThat(support.balance(farmer)).isEqualByComparingTo("300.00");
		assertThat(result.resultingBalance()).isEqualByComparingTo("300.00");
		List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT * FROM ledger_entry WHERE farmer_id = ?",
				farmer);
		assertThat(rows).hasSize(1);
		Map<String, Object> row = rows.get(0);
		assertThat(row.get("ledger_entry_id")).isEqualTo(result.ledgerEntryId());
		assertThat(row.get("event_type")).isEqualTo("DISBURSEMENT_DECREASE");
		assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("-200.00");
		assertThat(row.get("source_disbursement_id")).isEqualTo(disbursement);
		assertThat(row.get("source_intake_id")).isNull();
		assertThat((BigDecimal) row.get("resulting_balance")).isEqualByComparingTo("300.00");
		support.assertEntryShape(farmer);
	}

	// Given a deliberately malformed ledger_entry row (an INTAKE_INCREASE with no source and a negative amount, and a
	//       DISBURSEMENT_DECREASE with a positive amount and no source)
	// When the shape helper counts violations
	// Then it finds both (the schema accepts them, so only the application layer and this check stand guard)
	@Test
	void reqFuncLedger7_givenMalformedRows_whenCountingShapeViolations_thenFound() {
		String farmer = support.farmer(center, "5.00");
		assertThat(support.entryShapeViolations(farmer)).isZero();

		jdbcTemplate.update("INSERT INTO ledger_entry (ledger_entry_id, farmer_id, event_type, amount, "
				+ "resulting_balance, created_at) VALUES (UUID(), ?, 'INTAKE_INCREASE', -1.00, 5.00, NOW())", farmer);
		jdbcTemplate.update("INSERT INTO ledger_entry (ledger_entry_id, farmer_id, event_type, amount, "
				+ "resulting_balance, created_at) VALUES (UUID(), ?, 'DISBURSEMENT_DECREASE', 2.00, 5.00, NOW())",
				farmer);

		assertThat(support.entryShapeViolations(farmer)).isEqualTo(2);
		assertThatThrownBy(() -> support.assertEntryShape(farmer)).isInstanceOf(AssertionError.class);
	}

	// Given an increase then a decrease that empties the Ledger
	// When the history is replayed from zero
	// Then the replayed balance is 0.00 and equals the stored balance (REQ-FUNC-LEDGER.7)
	@Test
	void reqFuncLedger7_givenIncreaseThenFullDecrease_whenReplaying_thenZeroEqualsStored() {
		String farmer = support.farmer(center, "0.00");
		lockAndApply(farmer, support.intake(farmer, center, "80.00"), "80.00");
		lockAndDecrease(farmer, support.disbursement(farmer, support.staff(center), "CONFIRMED", "80.00"), "80.00");

		BigDecimal replayed = jdbcTemplate.queryForObject(
				"SELECT COALESCE(SUM(amount), 0) FROM ledger_entry WHERE farmer_id = ?", BigDecimal.class, farmer);
		assertThat(replayed).isEqualByComparingTo("0.00").isEqualByComparingTo(support.balance(farmer));
		assertThat(support.entryCount(farmer)).isEqualTo(2);
		support.assertEntryShape(farmer);
	}

	// Given a Disbursement that is INITIATED or PROOF_UPLOADED
	// When a decrease is attempted
	// Then it is rejected, nothing is written and the balance is unchanged; once CONFIRMED it applies (INV-05)
	@Test
	void reqFuncLedger3_givenNotConfirmedDisbursement_whenDecreaseAttempted_thenRejectedNothingWritten() {
		String farmer = support.farmer(center, "500.00");
		String disbursement = support.disbursement(farmer, support.staff(center), "INITIATED", "200.00");

		for (String status : new String[] { "INITIATED", "PROOF_UPLOADED" }) {
			support.setStatus(disbursement, status);
			assertThatThrownBy(() -> lockAndDecrease(farmer, disbursement, "200.00"))
					.isInstanceOf(IllegalStateException.class)
					.hasMessage(LedgerService.DISBURSEMENT_NOT_CONFIRMED_FOR_FARMER);
			assertThat(support.balance(farmer)).isEqualByComparingTo("500.00");
			assertThat(support.entryCount(farmer)).isZero();
		}

		support.setStatus(disbursement, "CONFIRMED");
		lockAndDecrease(farmer, disbursement, "200.00");
		assertThat(support.balance(farmer)).isEqualByComparingTo("300.00");
		support.assertEntryShape(farmer);
	}

	// Given a Disbursement whose decrease was already applied
	// When a second decrease is attempted for it
	// Then it is rejected and balance and entries stay as after the first (exactly once)
	@Test
	void reqFuncLedger3_givenDecreaseAlreadyApplied_whenAppliedAgain_thenRejectedAndNothingChanges() {
		String farmer = support.farmer(center, "500.00");
		String disbursement = support.disbursement(farmer, support.staff(center), "CONFIRMED", "100.00");
		lockAndDecrease(farmer, disbursement, "100.00");

		assertThatThrownBy(() -> lockAndDecrease(farmer, disbursement, "100.00"))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.DUPLICATE_DISBURSEMENT);

		assertThat(support.balance(farmer)).isEqualByComparingTo("400.00");
		assertThat(support.entryCount(farmer)).isEqualTo(1);
		support.assertEntryShape(farmer);
	}

	// Given a Disbursement of another Farmer, an amount that differs from the Disbursement's, and a Reversal row
	// When each is used for a decrease
	// Then each is rejected after the balance update was attempted, and the rollback leaves the balance and entries
	//      unchanged (all or nothing)
	@Test
	void reqFuncLedger3_givenWrongDisbursement_whenDecreaseAttempted_thenRejectedAndRolledBack() {
		String farmer = support.farmer(center, "500.00");
		String other = support.farmer(center, "500.00");
		String staff = support.staff(center);
		String foreign = support.disbursement(other, staff, "CONFIRMED", "50.00");
		String own = support.disbursement(farmer, staff, "CONFIRMED", "50.00");
		String reversal = support.disbursement(farmer, staff, "CONFIRMED", "50.00", own);

		assertThatThrownBy(() -> lockAndDecrease(farmer, foreign, "50.00")).isInstanceOf(IllegalStateException.class)
				.hasMessage(LedgerService.DISBURSEMENT_NOT_CONFIRMED_FOR_FARMER);
		assertThatThrownBy(() -> lockAndDecrease(farmer, own, "49.99")).isInstanceOf(IllegalStateException.class)
				.hasMessage(LedgerService.DISBURSEMENT_NOT_CONFIRMED_FOR_FARMER);
		assertThatThrownBy(() -> lockAndDecrease(farmer, reversal, "50.00")).isInstanceOf(IllegalStateException.class)
				.hasMessage(LedgerService.DISBURSEMENT_NOT_CONFIRMED_FOR_FARMER);

		assertThat(support.balance(farmer)).isEqualByComparingTo("500.00");
		assertThat(support.balance(other)).isEqualByComparingTo("500.00");
		assertThat(support.entryCount(farmer) + support.entryCount(other)).isZero();
	}

	// Given a Farmer of another Collection Center, or no such Farmer
	// When this center's staff lock the Ledger for a decrease or run the pre-check
	// Then ResourceNotFoundException for both, and nothing changes
	@Test
	void reqFuncLedger3_givenFarmerOfOtherCenter_whenDecreasing_thenNotFoundAndNothingChanges() {
		String otherCenter = support.center();
		String farmer = support.farmer(otherCenter, "70.00");
		String disbursement = support.disbursement(farmer, support.staff(otherCenter), "CONFIRMED", "10.00");

		assertThatThrownBy(() -> lockAndDecrease(farmer, disbursement, "10.00"))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.wouldGoNegative(new CenterScope(center), farmer, BigDecimal.TEN))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.wouldGoNegative(new CenterScope(center), "no-such-farmer", BigDecimal.TEN))
				.isInstanceOf(ResourceNotFoundException.class);

		assertThat(support.balance(farmer)).isEqualByComparingTo("70.00");
		assertThat(support.entryCount(farmer)).isZero();
	}

	// Given no surrounding transaction
	// When a decrease is applied
	// Then it fails (propagation MANDATORY), while the read-only pre-check still works
	@Test
	void reqFuncLedger3_givenNoTransaction_whenDecreasing_thenFailsButPreCheckWorks() {
		String farmer = support.farmer(center, "5.00");
		String disbursement = support.disbursement(farmer, support.staff(center), "CONFIRMED", "1.00");
		LockedLedger forged = new LockedLedger(new CenterScope(center), farmer, new BigDecimal("5.00"));

		assertThatThrownBy(() -> service.applyDisbursementDecrease(forged, disbursement, BigDecimal.ONE))
				.isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
		assertThat(service.wouldGoNegative(new CenterScope(center), farmer, BigDecimal.ONE)).isFalse();
		assertThat(support.balance(farmer)).isEqualByComparingTo("5.00");
		assertThat(support.entryCount(farmer)).isZero();
	}

	// Given a decrease applied inside a transaction
	// When an exception follows in the same transaction
	// Then the balance and the entries are exactly as before (atomicity)
	@Test
	void reqFuncLedger3_givenExceptionAfterDecrease_whenTransactionRollsBack_thenBalanceAndEntriesUnchanged() {
		String farmer = support.farmer(center, "40.00");
		String disbursement = support.disbursement(farmer, support.staff(center), "CONFIRMED", "9.99");

		assertThatThrownBy(() -> tx.execute(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			service.applyDisbursementDecrease(ledger, disbursement, new BigDecimal("9.99"));
			throw new IllegalStateException("simulated failure after apply");
		})).isInstanceOf(IllegalStateException.class);

		assertThat(support.balance(farmer)).isEqualByComparingTo("40.00");
		assertThat(support.entryCount(farmer)).isZero();
	}

	// Given the schema as it is (no change was needed)
	// When a negative balance is written, or an entry points to a missing Intake
	// Then the CHECK and the foreign key still refuse it
	@Test
	void reqFuncLedger7_givenSchemaUnchanged_whenWritingInvalidRows_thenCheckAndForeignKeyHold() {
		String farmer = support.farmer(center, "1.00");

		assertThatThrownBy(() -> jdbcTemplate.update("UPDATE farmer SET ledger_balance = -0.01 WHERE farmer_id = ?",
				farmer)).hasMessageContaining("chk_farmer_ledger_balance");
		assertThatThrownBy(() -> jdbcTemplate.update("INSERT INTO ledger_entry (ledger_entry_id, farmer_id, "
				+ "event_type, amount, source_intake_id, resulting_balance, created_at) "
				+ "VALUES (UUID(), ?, 'INTAKE_INCREASE', 1.00, 'missing-intake', 2.00, NOW())", farmer))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(support.balance(farmer)).isEqualByComparingTo("1.00");
	}

	private LedgerEntryResult lockAndReverse(String farmer, String reversal, String amount) {
		return tx.execute(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			return service.applyReversalIncrease(ledger, reversal, new BigDecimal(amount));
		});
	}

	/** A Farmer with a backed balance of 500.00 whose 200.00 Disbursement was confirmed and then flagged DISPUTED. */
	private String[] flaggedAfterDecrease(String amount) {
		String farmer = support.farmer(center, "0.00");
		lockAndApply(farmer, support.intake(farmer, center, "500.00"), "500.00");
		String original = support.disbursement(farmer, support.staff(center), "CONFIRMED", amount);
		lockAndDecrease(farmer, original, amount);
		support.setStatus(original, "DISPUTED");
		return new String[] { farmer, original };
	}

	// Given an Intake of 500, a confirmed Disbursement of 200 (balance 300) that was then flagged, and a Reversal row
	// When the Reversal increase is applied
	// Then the balance is 500 again and one REVERSAL_INCREASE entry exists: positive 200, source_disbursement_id the
	//      Reversal's id, source_intake_id NULL, resulting_balance 500; the shape rules hold and the replay is consistent
	@Test
	void reqFuncDisb7_givenFlaggedOriginalWithDecrease_whenReversalIncreaseApplied_thenBalanceRestoredAndOnePositiveEntry() {
		String[] flagged = flaggedAfterDecrease("200.00");
		String farmer = flagged[0];
		String reversal = support.disbursement(farmer, support.staff(center), "CONFIRMED", "200.00", flagged[1]);

		LedgerEntryResult result = lockAndReverse(farmer, reversal, "200.00");

		assertThat(support.balance(farmer)).isEqualByComparingTo("500.00");
		assertThat(result.resultingBalance()).isEqualByComparingTo("500.00");
		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM ledger_entry WHERE source_disbursement_id = ?",
				reversal);
		assertThat(row.get("event_type")).isEqualTo("REVERSAL_INCREASE");
		assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("200.00");
		assertThat(row.get("source_intake_id")).isNull();
		assertThat((BigDecimal) row.get("resulting_balance")).isEqualByComparingTo("500.00");
		assertThat(support.entryCount(farmer)).isEqualTo(3);
		support.assertEntryShape(farmer);
		LedgerAudit audit = service.replayBalance(new CenterScope(center), farmer);
		assertThat(audit.replayedBalance()).isEqualByComparingTo("500.00");
		assertThat(audit.consistent()).isTrue();
	}

	// Given a Farmer whose balance was emptied by a Disbursement that was then flagged
	// When the Reversal increase is applied at balance 0.00
	// Then it succeeds: an increase never needs a balance
	@Test
	void reqFuncDisb7_givenZeroBalance_whenReversalIncreaseApplied_thenSucceeds() {
		String farmer = support.farmer(center, "0.00");
		lockAndApply(farmer, support.intake(farmer, center, "80.00"), "80.00");
		String original = support.disbursement(farmer, support.staff(center), "CONFIRMED", "80.00");
		lockAndDecrease(farmer, original, "80.00");
		support.setStatus(original, "FLAGGED");
		String reversal = support.disbursement(farmer, support.staff(center), "CONFIRMED", "80.00", original);

		lockAndReverse(farmer, reversal, "80.00");

		assertThat(support.balance(farmer)).isEqualByComparingTo("80.00");
		assertThat(service.replayBalance(new CenterScope(center), farmer).consistent()).isTrue();
	}

	// Given a Reversal whose original has no decrease entry, one whose original is not flagged, and one of another amount
	// When the Reversal increase is applied
	// Then each fails with the fixed message, and the balance and the entries are unchanged (the insert guards)
	@Test
	void reqFuncDisb7_givenReversalThatInvertsNothingOrIsNotFlagged_whenApplied_thenRejectedAndUnchanged() {
		String farmer = support.farmer(center, "0.00");
		lockAndApply(farmer, support.intake(farmer, center, "300.00"), "300.00");
		String staff = support.staff(center);
		String neverDecreased = support.disbursement(farmer, staff, "DISPUTED", "50.00");
		String reversalOfNothing = support.disbursement(farmer, staff, "CONFIRMED", "50.00", neverDecreased);
		String confirmedOriginal = support.disbursement(farmer, staff, "CONFIRMED", "60.00");
		lockAndDecrease(farmer, confirmedOriginal, "60.00");
		String reversalOfUnflagged = support.disbursement(farmer, staff, "CONFIRMED", "60.00", confirmedOriginal);
		String other = support.disbursement(farmer, staff, "CONFIRMED", "70.00");
		lockAndDecrease(farmer, other, "70.00");
		support.setStatus(other, "DISPUTED");
		String reversalOfOtherAmount = support.disbursement(farmer, staff, "CONFIRMED", "10.00", other);
		BigDecimal before = support.balance(farmer);
		int entries = support.entryCount(farmer);

		assertThatThrownBy(() -> lockAndReverse(farmer, reversalOfNothing, "50.00"))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.REVERSAL_NOT_VALID_FOR_FARMER);
		assertThatThrownBy(() -> lockAndReverse(farmer, reversalOfUnflagged, "60.00"))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.REVERSAL_NOT_VALID_FOR_FARMER);
		assertThatThrownBy(() -> lockAndReverse(farmer, reversalOfOtherAmount, "10.00"))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.REVERSAL_NOT_VALID_FOR_FARMER);

		assertThat(support.balance(farmer)).isEqualByComparingTo(before);
		assertThat(support.entryCount(farmer)).isEqualTo(entries);
	}

	// Given a row that is not a Reversal at all (no link to an original)
	// When the Reversal increase is applied for it
	// Then it is rejected and nothing changes
	@Test
	void reqFuncDisb7_givenRowThatIsNotAReversal_whenReversalIncreaseApplied_thenRejected() {
		String[] flagged = flaggedAfterDecrease("200.00");
		BigDecimal before = support.balance(flagged[0]);

		assertThatThrownBy(() -> lockAndReverse(flagged[0], flagged[1], "200.00"))
				.isInstanceOf(IllegalStateException.class);

		assertThat(support.balance(flagged[0])).isEqualByComparingTo(before);
	}

	// Given a Reversal whose increase was applied
	// When it is applied a second time
	// Then it is refused as a duplicate and the balance rose only once
	@Test
	void reqFuncDisb7_givenReversalAlreadyApplied_whenAppliedAgain_thenRefusedAndBalanceRoseOnce() {
		String[] flagged = flaggedAfterDecrease("200.00");
		String reversal = support.disbursement(flagged[0], support.staff(center), "CONFIRMED", "200.00", flagged[1]);
		lockAndReverse(flagged[0], reversal, "200.00");

		assertThatThrownBy(() -> lockAndReverse(flagged[0], reversal, "200.00"))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.DUPLICATE_DISBURSEMENT);

		assertThat(support.balance(flagged[0])).isEqualByComparingTo("500.00");
		assertThat(support.entryCount(flagged[0])).isEqualTo(3);
	}
}
