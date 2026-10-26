package lk.lactoledger.inquiry;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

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
 * Read-only access to Inquiries (SRS Appendix B.9). The CallerScope decides the SQL (ADR-0005, G3): a Collection
 * Center caller only ever gets rows of its own center, a Farmer only its own rows, and Aggregator Management never gets
 * individual rows. The SQL strings are fixed constants chosen by scope; only values are bound, by name.
 */
@Repository
public class InquiryRepository {

	private static final String COLUMNS = "inquiry_id, farmer_id, collection_center_id, inquiry_text, "
			+ "submission_timestamp, status, reply_text, reply_timestamp";
	private static final String NEWEST_FIRST = " ORDER BY submission_timestamp DESC, inquiry_id LIMIT :limit OFFSET :offset";

	private static final String FIND_BY_CENTER = "SELECT " + COLUMNS
			+ " FROM inquiry WHERE inquiry_id = :inquiryId AND collection_center_id = :scopeId";
	private static final String FIND_BY_FARMER = "SELECT " + COLUMNS
			+ " FROM inquiry WHERE inquiry_id = :inquiryId AND farmer_id = :scopeId";
	private static final String PAGE_BY_CENTER = "SELECT " + COLUMNS
			+ " FROM inquiry WHERE collection_center_id = :scopeId" + NEWEST_FIRST;
	private static final String PAGE_BY_FARMER = "SELECT " + COLUMNS
			+ " FROM inquiry WHERE farmer_id = :scopeId" + NEWEST_FIRST;
	private static final String ALL_OF_FARMER = "SELECT " + COLUMNS + " FROM inquiry WHERE farmer_id = :farmerId "
			+ "AND collection_center_id = :scopeId ORDER BY submission_timestamp, inquiry_id";
	private static final String COUNT_BY_CENTER = "SELECT COUNT(*) FROM inquiry WHERE collection_center_id = :scopeId";
	private static final String COUNT_BY_FARMER = "SELECT COUNT(*) FROM inquiry WHERE farmer_id = :scopeId";
	private static final String COUNTS_PER_CENTER = "SELECT collection_center_id, COUNT(*) AS inquiry_count "
			+ "FROM inquiry GROUP BY collection_center_id ORDER BY collection_center_id";

	private static final RowMapper<InquiryRow> ROW = (rs, n) -> new InquiryRow(rs.getString("inquiry_id"),
			rs.getString("farmer_id"), rs.getString("collection_center_id"), rs.getString("inquiry_text"),
			rs.getObject("submission_timestamp", LocalDateTime.class), rs.getString("status"),
			rs.getString("reply_text"), rs.getObject("reply_timestamp", LocalDateTime.class));

	/** The three statements of one scope, and the id that scope binds. */
	private record Plan(String scopeId, String find, String page, String count) {
	}

	private final JdbcClient jdbc;

	public InquiryRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Empty when the Inquiry does not exist or is outside the scope; the two cases are indistinguishable. */
	public Optional<InquiryRow> findById(CallerScope scope, String inquiryId) {
		Plan plan = plan(scope);
		return jdbc.sql(plan.find()).param("scopeId", plan.scopeId()).param("inquiryId", inquiryId).query(ROW)
				.optional();
	}

	/** Newest first. {@code page} starts at 1; the service validates the range. */
	public Page<InquiryRow> findPage(CallerScope scope, int page, int limit) {
		Plan plan = plan(scope);
		List<InquiryRow> rows = jdbc.sql(plan.page()).param("scopeId", plan.scopeId()).param("limit", limit)
				.param("offset", (long) (page - 1) * limit).query(ROW).list();
		long total = jdbc.sql(plan.count()).param("scopeId", plan.scopeId()).query(Long.class).single();
		return new Page<>(rows, total, page, limit);
	}

	/**
	 * Every Inquiry of one Farmer of the caller's center, oldest first (the ACCESS export of ADR-0015 D6). Not paginated:
	 * it is one part of one export document.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public List<InquiryRow> findAllOfFarmer(CallerScope scope, String farmerId) {
		if (!(scope instanceof CenterScope center)) {
			throw new AccessDeniedException("The Inquiry export is for a Collection Center caller only");
		}
		return jdbc.sql(ALL_OF_FARMER).param("farmerId", farmerId).param("scopeId", center.collectionCenterId())
				.query(ROW).list();
	}

	/** Aggregator Management only: counts per Collection Center, never individual rows. */
	public List<CenterInquiryCount> countByCollectionCenter(CallerScope scope) {
		if (!(scope instanceof AggregateScope)) {
			throw new AccessDeniedException("Aggregate figures are for Aggregator Management only");
		}
		return jdbc.sql(COUNTS_PER_CENTER)
				.query((rs, n) -> new CenterInquiryCount(rs.getString("collection_center_id"),
						rs.getLong("inquiry_count")))
				.list();
	}

	private static Plan plan(CallerScope scope) {
		return switch (scope) {
			case CenterScope center -> new Plan(center.collectionCenterId(), FIND_BY_CENTER, PAGE_BY_CENTER,
					COUNT_BY_CENTER);
			case FarmerScope farmer -> new Plan(farmer.farmerId(), FIND_BY_FARMER, PAGE_BY_FARMER, COUNT_BY_FARMER);
			case AggregateScope aggregate -> throw new AccessDeniedException(
					"Aggregator Management has no access to individual records");
		};
	}
}
