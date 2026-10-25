package lk.lactoledger.inquiry;

import java.time.LocalDateTime;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.common.ResourceNotFoundException;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * The only writer of the inquiry table (REQ-FUNC-PORTAL.6, .8, ADR-0014 D16, D19). The read side,
 * {@link InquiryRepository}, stays read-only. Fixed SQL, named parameters. Isolation is in the SQL: a new Inquiry takes
 * its Collection Center from the Farmer's own row, and a reply only matches an Inquiry of the caller's own center that
 * is still OPEN. No caller-supplied center id exists.
 */
@Repository
public class InquiryWriteRepository {

	private static final String INSERT = "INSERT INTO inquiry (inquiry_id, farmer_id, collection_center_id, "
			+ "inquiry_text, submission_timestamp, status) SELECT :id, f.farmer_id, f.collection_center_id, :text, "
			+ ":now, :status FROM farmer f WHERE f.farmer_id = :scopeId";
	private static final String RECORD_REPLY = "UPDATE inquiry SET reply_text = :text, reply_timestamp = :now, "
			+ "status = :replied WHERE inquiry_id = :id AND collection_center_id = :scopeId AND status = :open";

	private final JdbcClient jdbc;

	public InquiryWriteRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Inserts an OPEN Inquiry for the scoped Farmer; the Collection Center is the Farmer's own, taken by the SQL.
	 *
	 * @return the new Inquiry id
	 * @throws AccessDeniedException when the scope is not a FarmerScope
	 * @throws ResourceNotFoundException when the Farmer no longer exists (nothing is inserted)
	 */
	public String insertForFarmer(CallerScope scope, String inquiryText, LocalDateTime now) {
		String farmerId = farmerId(scope);
		String id = UUID.randomUUID().toString();
		int inserted = jdbc.sql(INSERT).param("id", id).param("text", inquiryText).param("now", now)
				.param("status", InquiryStatus.OPEN.name()).param("scopeId", farmerId).update();
		if (inserted != 1) {
			throw new ResourceNotFoundException();
		}
		return id;
	}

	/**
	 * Compare-and-set: records the reply only if the Inquiry is the center's own and still OPEN.
	 *
	 * @return 1 when this call recorded the reply, 0 when the Inquiry is missing, in another center, or already replied
	 * @throws AccessDeniedException when the scope is not a CenterScope
	 */
	public int recordReply(CallerScope scope, String inquiryId, String replyText, LocalDateTime now) {
		return jdbc.sql(RECORD_REPLY).param("text", replyText).param("now", now)
				.param("replied", InquiryStatus.REPLIED.name()).param("id", inquiryId)
				.param("scopeId", centerId(scope)).param("open", InquiryStatus.OPEN.name()).update();
	}

	private static String farmerId(CallerScope scope) {
		return switch (scope) {
			case FarmerScope farmer -> farmer.farmerId();
			case CenterScope center -> throw new AccessDeniedException("Submitting an Inquiry is for a Farmer only");
			case AggregateScope aggregate -> throw new AccessDeniedException("Submitting an Inquiry is for a Farmer only");
		};
	}

	private static String centerId(CallerScope scope) {
		return switch (scope) {
			case CenterScope center -> center.collectionCenterId();
			case FarmerScope farmer -> throw new AccessDeniedException("Replying to an Inquiry is for a Collection Center only");
			case AggregateScope aggregate -> throw new AccessDeniedException("Replying to an Inquiry is for a Collection Center only");
		};
	}
}
