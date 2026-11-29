import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Mutation score (MSI) check for the project quality gate (knowledge_base.md 6b): every gated class and package must have
 * more than 80% of its mutants detected.
 *
 * <p>Run after the PIT mutation run so the report is current:
 * {@code java scripts/MsiCheck.java target/pit-reports/mutations.xml} (JDK only, no dependency).
 *
 * <p>The scopes are the classes {@code pricing.PricingEngine}, {@code ledger.LedgerService} and
 * {@code disbursement.DisbursementService} (their nested classes count with the outer one) and the packages
 * {@code pricing}, {@code ledger} and {@code disbursement}, all under {@code lk.lactoledger}. A scope passes only when
 * {@code detected * 100 > total * 80} in integers, so exactly 80% fails. A mutant is detected when its
 * {@code detected} attribute is true; NO_COVERAGE, SURVIVED and the like count in the total only. A scope with no mutants
 * fails. The score rows are printed first, then one line per undetected mutant of the three packages.
 * Exit code: 1 when a scope fails, otherwise 0; 2 on a usage or read error.
 */
public class MsiCheck {

	private static final int THRESHOLD = 80;
	private static final String BASE = "lk.lactoledger.";
	private static final List<String> SCOPES = List.of(BASE + "pricing.PricingEngine", BASE + "ledger.LedgerService",
			BASE + "disbursement.DisbursementService", BASE + "pricing", BASE + "ledger", BASE + "disbursement");

	record Mutant(String className, String method, String line, String status, String mutator, boolean detected) {
	}

	public static void main(String[] args) {
		if (args.length != 1) {
			System.err.println("usage: java scripts/MsiCheck.java <mutations.xml>");
			System.exit(2);
		}
		List<Mutant> mutants;
		try {
			mutants = read(args[0]);
		} catch (Exception e) {
			System.err.println("cannot read " + args[0] + ": " + e);
			System.exit(2);
			return;
		}
		boolean pass = true;
		System.out.printf("%-6s %-50s %10s %8s%n", "result", "scope", "detected", "MSI");
		for (String scope : SCOPES) {
			int total = 0;
			int detected = 0;
			for (Mutant m : mutants) {
				if (inScope(m.className(), scope)) {
					total++;
					detected += m.detected() ? 1 : 0;
				}
			}
			boolean ok = detected * 100 > total * THRESHOLD;
			pass &= ok;
			System.out.printf("%-6s %-50s %5d/%-4d %7.1f%%%n", ok ? "PASS" : "FAIL", scope.substring(BASE.length()),
					detected, total, total == 0 ? 0.0 : detected * 100.0 / total);
		}
		List<Mutant> undetected = mutants.stream().filter(m -> !m.detected() && inPackages(m.className())).toList();
		System.out.printf("%d undetected mutant(s) in pricing, ledger, disbursement%n", undetected.size());
		for (Mutant m : undetected) {
			System.out.printf("%s %s line %s %s %s%n", m.className().substring(BASE.length()), m.method(), m.line(),
					m.status(), m.mutator().substring(m.mutator().lastIndexOf('.') + 1));
		}
		System.exit(pass ? 0 : 1);
	}

	private static List<Mutant> read(String path) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		NodeList nodes = factory.newDocumentBuilder().parse(new File(path)).getElementsByTagName("mutation");
		List<Mutant> mutants = new ArrayList<>();
		for (int i = 0; i < nodes.getLength(); i++) {
			Element e = (Element) nodes.item(i);
			mutants.add(new Mutant(text(e, "mutatedClass"), text(e, "mutatedMethod"), text(e, "lineNumber"),
					e.getAttribute("status"), text(e, "mutator"), Boolean.parseBoolean(e.getAttribute("detected"))));
		}
		return mutants;
	}

	private static String text(Element parent, String tag) {
		NodeList list = parent.getElementsByTagName(tag);
		return list.getLength() == 0 ? "" : list.item(0).getTextContent().trim();
	}

	/** A class scope matches the class and its nested classes; a package scope matches that package only. */
	private static boolean inScope(String className, String scope) {
		String simple = scope.substring(scope.lastIndexOf('.') + 1);
		if (Character.isUpperCase(simple.charAt(0))) {
			return className.equals(scope) || className.startsWith(scope + "$");
		}
		return className.startsWith(scope + ".");
	}

	private static boolean inPackages(String className) {
		return SCOPES.stream().anyMatch(s -> Character.isLowerCase(s.charAt(s.lastIndexOf('.') + 1)) && inScope(className, s));
	}
}
