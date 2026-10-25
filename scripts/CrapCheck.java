import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * CRAP check for the project quality gate (knowledge_base.md 6a): every method must score at most 5.
 *
 * <p>Run after {@code ./mvnw test} so the JaCoCo report is current:
 * {@code java scripts/CrapCheck.java target/site/jacoco/jacoco.xml [package/prefix[,package/prefix...]]}
 * (JDK only, no dependency). The optional second argument lists the packages (slash form) that fail the run; it defaults
 * to {@code lk/lactoledger/disbursement}. Every method above 5 is printed, in any package, sorted by score.
 *
 * <p>Formula: {@code CRAP = complexity^2 * (1 - coverage)^3 + complexity}.
 * <ul>
 * <li>complexity is the method's JaCoCo COMPLEXITY counter, missed plus covered (the cyclomatic complexity JaCoCo counts
 * from the bytecode branches);</li>
 * <li>coverage is the method's INSTRUCTION counter, covered over (covered plus missed). INSTRUCTION coverage was chosen
 * because it is the finest-grained counter that exists for every method, including one with no branches (a BRANCH
 * counter is absent there), and it does not change with how the source is laid out into lines.</li>
 * </ul>
 * At full coverage the score equals the complexity, so a method can only pass with complexity 5 or less. Methods with no
 * instructions (abstract, native) are skipped. Exit code: 1 when a method in a listed package is above 5, otherwise 0;
 * 2 on a usage or read error.
 */
public class CrapCheck {

	private static final double LIMIT = 5.0;
	private static final String DEFAULT_PACKAGES = "lk/lactoledger/disbursement";

	record Result(String className, String method, int complexity, double coverage, double crap) {
	}

	public static void main(String[] args) throws Exception {
		if (args.length < 1) {
			System.err.println("usage: java scripts/CrapCheck.java <jacoco.xml> [package/prefix[,package/prefix...]]");
			System.exit(2);
		}
		List<String> failing = List.of((args.length > 1 ? args[1] : DEFAULT_PACKAGES).split(","));
		List<Result> offenders = new ArrayList<>();
		int methods = 0;
		NodeList classes = parse(args[0]).getElementsByTagName("class");
		for (int i = 0; i < classes.getLength(); i++) {
			Element type = (Element) classes.item(i);
			NodeList list = type.getElementsByTagName("method");
			for (int j = 0; j < list.getLength(); j++) {
				Result result = score(type.getAttribute("name"), (Element) list.item(j));
				if (result == null) {
					continue;
				}
				methods++;
				if (result.crap() > LIMIT) {
					offenders.add(result);
				}
			}
		}
		offenders.sort(Comparator.comparingDouble(Result::crap).reversed());
		print(offenders, methods, failing);
		System.exit(offenders.stream().anyMatch(r -> inPackages(r, failing)) ? 1 : 0);
	}

	private static Document parse(String path) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		// The report names report.dtd, which is not next to it: never try to load it.
		factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		return factory.newDocumentBuilder().parse(new File(path));
	}

	/** The score of one method, or null when it has no instructions. */
	private static Result score(String className, Element method) {
		double[] instruction = counter(method, "INSTRUCTION");
		double[] complexity = counter(method, "COMPLEXITY");
		double total = instruction[0] + instruction[1];
		if (total == 0 || complexity == null) {
			return null;
		}
		int c = (int) (complexity[0] + complexity[1]);
		double coverage = instruction[1] / total;
		double crap = c * c * Math.pow(1 - coverage, 3) + c;
		return new Result(className, method.getAttribute("name") + method.getAttribute("desc"), c, coverage, crap);
	}

	/** {missed, covered} of the method's own counter of that type, or null. */
	private static double[] counter(Element method, String type) {
		NodeList children = method.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			if (children.item(i) instanceof Element e && e.getTagName().equals("counter")
					&& e.getAttribute("type").equals(type)) {
				return new double[] { Double.parseDouble(e.getAttribute("missed")),
						Double.parseDouble(e.getAttribute("covered")) };
			}
		}
		return type.equals("INSTRUCTION") ? new double[] { 0, 0 } : null;
	}

	private static boolean inPackages(Result result, List<String> packages) {
		return packages.stream().anyMatch(p -> result.className().startsWith(p.endsWith("/") ? p : p + "/"));
	}

	private static void print(List<Result> offenders, int methods, List<String> failing) {
		System.out.printf("CRAP check: %d methods scored, limit %.0f, %d above it%n", methods, LIMIT, offenders.size());
		if (offenders.isEmpty()) {
			return;
		}
		System.out.printf("%-6s %-70s %-45s %4s %8s %8s%n", "FAIL", "class", "method", "cc", "cover", "CRAP");
		for (Result r : offenders) {
			System.out.printf("%-6s %-70s %-45s %4d %7.1f%% %8.2f%n", inPackages(r, failing) ? "FAIL" : "report", r.className(),
					r.method().length() > 45 ? r.method().substring(0, 44) + "~" : r.method(), r.complexity(),
					r.coverage() * 100, r.crap());
		}
	}
}
