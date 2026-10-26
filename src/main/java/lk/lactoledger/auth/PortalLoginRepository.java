package lk.lactoledger.auth;

import java.util.Optional;

import lk.lactoledger.common.security.MobileNumberIndex;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL only: Farmer lookup for Farmer Portal login. The credential hash is a separate, SMARTPHONE-only query. */
@Repository
public class PortalLoginRepository {

	public record Row(String farmerId, PhoneType phoneType) {
	}

	private final JdbcClient jdbc;
	private final MobileNumberIndex mobileIndex;

	public PortalLoginRepository(JdbcClient jdbc, MobileNumberIndex mobileIndex) {
		this.jdbc = jdbc;
		this.mobileIndex = mobileIndex;
	}

	/** Never reads the credential hash. Matches the blind index of the normalised number (ADR-0015 D1, D11). */
	public Optional<Row> findByMobileNumber(String mobileNumber) {
		return jdbc.sql("SELECT farmer_id, phone_type FROM farmer WHERE mobile_number_hash = :mobileNumberHash")
				.param("mobileNumberHash", mobileIndex.hash(mobileNumber))
				.query((rs, n) -> new Row(rs.getString("farmer_id"), PhoneType.valueOf(rs.getString("phone_type"))))
				.optional();
	}

	/** Returns a hash only for a SMARTPHONE Farmer that has one (REQ-FUNC-AUTH.2); the SQL enforces it too. */
	public Optional<String> findPortalCredentialsHash(String farmerId) {
		return jdbc.sql("SELECT portal_credentials_hash FROM farmer WHERE farmer_id = :farmerId "
				+ "AND phone_type = 'SMARTPHONE' AND portal_credentials_hash IS NOT NULL")
				.param("farmerId", farmerId)
				.query(String.class)
				.optional();
	}
}
