package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import lk.lactoledger.disbursement.FarmerDisbursementTrendRepository;
import lk.lactoledger.intake.FarmerIntakeTrendRepository;

import org.junit.jupiter.api.Test;

/**
 * Static guard for Invariant 9 (REQ-FUNC-PORTAL.5, REQ-FUNC-PDPA.10, TC-WB-PORTAL-01): the SQL of the two dashboard
 * trend repositories is read by reflection and checked, so a later edit that joins another table, drops the Farmer
 * filter or groups by anything but the month fails the build. Each rule is a function, shown to fail on fixture strings.
 */
class TrendQueryRulesTest {

	private static final String MONTH = "DATE_FORMAT(";
	private static final Pattern GROUP_BY = Pattern.compile("GROUP\\s+BY\\s+(.*?)(\\s+(HAVING|ORDER|LIMIT)\\b|$)",
			Pattern.CASE_INSENSITIVE);

	// ---- rules --------------------------------------------------------------------------------------------

	static boolean filtersOnScopedFarmer(String sql) {
		return sql.contains("farmer_id = :scopeId");
	}

	static boolean hasNoJoin(String sql) {
		String lower = sql.toLowerCase(Locale.ROOT);
		return !Pattern.compile("\\bjoin\\b").matcher(lower).find() && !lower.contains("union")
				&& count(lower, "select") == 1;
	}

	/** The query has one FROM, naming exactly this table straight before WHERE (so no comma list, no sub-select). */
	static boolean readsOneTable(String sql, String table) {
		return count(sql.toLowerCase(Locale.ROOT), "from") == 1
				&& Pattern.compile("\\bfrom\\s+" + table + "\\s+where\\b", Pattern.CASE_INSENSITIVE).matcher(sql).find();
	}

	private static int count(String text, String word) {
		Matcher matcher = Pattern.compile("\\b" + word + "\\b").matcher(text.replaceAll(":[a-z_]+", ":p"));
		int found = 0;
		while (matcher.find()) {
			found++;
		}
		return found;
	}

	/** True when the query has exactly one GROUP BY and it is only the month expression of the given column. */
	static boolean groupsByMonthOnly(String sql, String column) {
		Matcher matcher = GROUP_BY.matcher(sql);
		if (!matcher.find()) {
			return false;
		}
		String expression = matcher.group(1).trim();
		return expression.equals(MONTH + column + ", '%Y-%m')") && !matcher.find();
	}

	// ---- the rules can fail -------------------------------------------------------------------------------

	// Given fixture queries that break and satisfy each rule
	// When the rules are applied
	// Then only the breaking fixtures are reported
	@Test
	void reqFuncPortal5_tcWbPortal01_givenFixtureQueries_whenRulesApplied_thenOnlyBreakingOnesFail() {
		String good = "SELECT DATE_FORMAT(t, '%Y-%m') AS m, SUM(v) FROM milk_intake_record WHERE farmer_id = :scopeId "
				+ "AND t >= :from GROUP BY DATE_FORMAT(t, '%Y-%m')";
		String noFilter = "SELECT SUM(v) FROM milk_intake_record WHERE t >= :from GROUP BY DATE_FORMAT(t, '%Y-%m')";
		String byCenter = "SELECT SUM(v) FROM milk_intake_record WHERE collection_center_id = :scopeId";
		String joined = good.replace("WHERE", "JOIN farmer f ON f.farmer_id = x.farmer_id WHERE");
		String secondTable = "SELECT SUM(v) FROM milk_intake_record WHERE farmer_id = :scopeId "
				+ "AND x IN (SELECT y FROM farmer)";
		String commaTable = good.replace("FROM milk_intake_record", "FROM milk_intake_record, farmer");
		String unioned = good + " UNION SELECT 1, 2 FROM milk_intake_record";
		String groupedByFarmer = good.replace("GROUP BY DATE_FORMAT(t, '%Y-%m')", "GROUP BY farmer_id");
		String groupedByTwo = good.replace("GROUP BY DATE_FORMAT(t, '%Y-%m')", "GROUP BY DATE_FORMAT(t, '%Y-%m'), farmer_id");
		String noGroup = good.replace("GROUP BY DATE_FORMAT(t, '%Y-%m')", "");

		assertThat(filtersOnScopedFarmer(good)).isTrue();
		assertThat(filtersOnScopedFarmer(noFilter)).isFalse();
		assertThat(filtersOnScopedFarmer(byCenter)).isFalse();

		assertThat(hasNoJoin(good)).isTrue();
		assertThat(hasNoJoin(joined)).isFalse();
		assertThat(hasNoJoin(secondTable)).isFalse();
		assertThat(hasNoJoin(unioned)).isFalse();

		assertThat(readsOneTable(good, "milk_intake_record")).isTrue();
		assertThat(readsOneTable(good, "disbursement")).isFalse();
		assertThat(readsOneTable(joined, "milk_intake_record")).isFalse();
		assertThat(readsOneTable(secondTable, "milk_intake_record")).isFalse();
		assertThat(readsOneTable(unioned, "milk_intake_record")).isFalse();
		assertThat(readsOneTable(commaTable, "milk_intake_record")).isFalse();
		assertThat(hasNoJoin(commaTable)).isTrue();

		assertThat(groupsByMonthOnly(good, "t")).isTrue();
		assertThat(groupsByMonthOnly(groupedByFarmer, "t")).isFalse();
		assertThat(groupsByMonthOnly(groupedByTwo, "t")).isFalse();
		assertThat(groupsByMonthOnly(noGroup, "t")).isFalse();
		assertThat(groupsByMonthOnly(good, "other_column")).isFalse();
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	private static List<String> sqlConstants(Class<?> repository) throws IllegalAccessException {
		List<String> sql = new ArrayList<>();
		for (Field field : repository.getDeclaredFields()) {
			if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
				field.setAccessible(true);
				sql.add((String) field.get(null));
			}
		}
		return sql;
	}

	// Given the SQL constants of the Intake trend repository
	// When the rules are applied
	// Then each filters on the scoped Farmer, reads only milk_intake_record, has no JOIN and groups by the month only
	@Test
	void reqFuncPortal5_tcWbPortal01_givenIntakeTrendSql_whenRulesApplied_thenAllHold() throws Exception {
		List<String> sql = sqlConstants(FarmerIntakeTrendRepository.class);

		assertThat(sql).isNotEmpty();
		assertThat(sql).allSatisfy(q -> {
			assertThat(filtersOnScopedFarmer(q)).as(q).isTrue();
			assertThat(hasNoJoin(q)).as(q).isTrue();
			assertThat(readsOneTable(q, "milk_intake_record")).as(q).isTrue();
			assertThat(groupsByMonthOnly(q, "intake_timestamp")).as(q).isTrue();
		});
	}

	// Given the SQL constants of the Disbursement trend repository
	// When the rules are applied
	// Then each filters on the scoped Farmer, reads only disbursement, has no JOIN and groups by the month only
	@Test
	void reqFuncPortal5_tcWbPortal01_givenDisbursementTrendSql_whenRulesApplied_thenAllHold() throws Exception {
		List<String> sql = sqlConstants(FarmerDisbursementTrendRepository.class);

		assertThat(sql).isNotEmpty();
		assertThat(sql).allSatisfy(q -> {
			assertThat(filtersOnScopedFarmer(q)).as(q).isTrue();
			assertThat(hasNoJoin(q)).as(q).isTrue();
			assertThat(readsOneTable(q, "disbursement")).as(q).isTrue();
			assertThat(groupsByMonthOnly(q, "disbursement_date")).as(q).isTrue();
		});
	}
}
