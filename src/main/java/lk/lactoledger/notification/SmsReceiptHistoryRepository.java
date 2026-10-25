package lk.lactoledger.notification;

import java.time.LocalDateTime;
import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.common.Page;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Read-only receipt history for the Farmer Portal (REQ-FUNC-PORTAL.2, ADR-0014 D3). The scope-taking sibling of the
 * package-private SmsReceiptRepository (ADR-0009), which stays as it is. Receipts are found through the Milk Intake
 * Record's Farmer, so only the owner of the Intake sees one. Fixed SQL, named parameters.
 */
@Repository
public class SmsReceiptHistoryRepository {

	private static final String FROM = " FROM sms_receipt r JOIN milk_intake_record m ON m.intake_id = r.intake_id "
			+ "WHERE m.farmer_id = :scopeId";
	private static final String PAGE = "SELECT r.intake_id, r.volume_liters, r.lr_clr, r.fat_percent, r.snf_percent, "
			+ "r.accumulated_ledger_balance, r.delivery_timestamp" + FROM
			+ " ORDER BY r.delivery_timestamp DESC, r.sms_receipt_id LIMIT :limit OFFSET :offset";
	private static final String COUNT = "SELECT COUNT(*)" + FROM;

	private static final RowMapper<ReceiptHistoryRow> ROW = (rs, n) -> new ReceiptHistoryRow(rs.getString("intake_id"),
			rs.getBigDecimal("volume_liters"), rs.getBigDecimal("lr_clr"), rs.getBigDecimal("fat_percent"),
			rs.getBigDecimal("snf_percent"), rs.getBigDecimal("accumulated_ledger_balance"),
			rs.getObject("delivery_timestamp", LocalDateTime.class));

	private final JdbcClient jdbc;

	public SmsReceiptHistoryRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * One page of the Farmer's own receipts, newest first. {@code page} starts at 1; the service validates the range.
	 *
	 * @throws AccessDeniedException when the scope is not a FarmerScope
	 */
	public Page<ReceiptHistoryRow> findPage(CallerScope scope, int page, int limit) {
		String farmerId = farmerId(scope);
		List<ReceiptHistoryRow> rows = jdbc.sql(PAGE).param("scopeId", farmerId).param("limit", limit)
				.param("offset", (long) (page - 1) * limit).query(ROW).list();
		long total = jdbc.sql(COUNT).param("scopeId", farmerId).query(Long.class).single();
		return new Page<>(rows, total, page, limit);
	}

	private static String farmerId(CallerScope scope) {
		return switch (scope) {
			case FarmerScope farmer -> farmer.farmerId();
			case CenterScope center -> throw new AccessDeniedException("Receipt history is for a Farmer only");
			case AggregateScope aggregate -> throw new AccessDeniedException("Receipt history is for a Farmer only");
		};
	}
}
