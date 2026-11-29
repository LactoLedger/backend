package lk.lactoledger.collectioncenter;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import lk.lactoledger.auth.UsernameLoginRequest;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the first-Admin bootstrap (TBD-18 assumption, ADR-0006 D2 and addendum 3). All four blank means
 * disabled. A partly set or invalid configuration fails fast at startup; the messages name the variables and never
 * contain a value. The password arrives only as a BCrypt hash, never as plaintext.
 */
@ConfigurationProperties("lactoledger.bootstrap")
public record BootstrapProperties(String centerName, String centerRegion, String adminUsername,
		String adminPasswordHash) {

	static final int MAX_NAME = 150;
	static final int MAX_REGION = 100;

	/** $2a$, $2b$ or $2y$, a two-digit cost, then 53 characters of the BCrypt alphabet: 60 characters in all. */
	static final Pattern BCRYPT = Pattern.compile("^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$");
	private static final Pattern USERNAME = Pattern.compile(UsernameLoginRequest.USERNAME_PATTERN);

	public BootstrapProperties {
		centerName = strip(centerName);
		centerRegion = strip(centerRegion);
		adminUsername = strip(adminUsername);
		adminPasswordHash = strip(adminPasswordHash);
		List<String> missing = new ArrayList<>();
		addIfEmpty(missing, centerName, "BOOTSTRAP_CENTER_NAME");
		addIfEmpty(missing, centerRegion, "BOOTSTRAP_CENTER_REGION");
		addIfEmpty(missing, adminUsername, "BOOTSTRAP_ADMIN_USERNAME");
		addIfEmpty(missing, adminPasswordHash, "BOOTSTRAP_ADMIN_PASSWORD_HASH");
		if (missing.isEmpty()) {
			validate(centerName, centerRegion, adminUsername, adminPasswordHash);
		}
		else if (missing.size() != 4) {
			throw new IllegalStateException("Bootstrap is partly configured; also set: " + String.join(", ", missing));
		}
		// else: all four blank, disabled
	}

	private static void addIfEmpty(List<String> missing, String value, String variable) {
		if (value.isEmpty()) {
			missing.add(variable);
		}
	}

	private static void validate(String centerName, String centerRegion, String adminUsername,
			String adminPasswordHash) {
		requireAtMost(centerName, MAX_NAME, "BOOTSTRAP_CENTER_NAME");
		requireAtMost(centerRegion, MAX_REGION, "BOOTSTRAP_CENTER_REGION");
		if (!USERNAME.matcher(adminUsername).matches()) {
			throw new IllegalStateException("BOOTSTRAP_ADMIN_USERNAME must be 1 to 50 characters without whitespace");
		}
		if (!BCRYPT.matcher(adminPasswordHash).matches()) {
			throw new IllegalStateException("BOOTSTRAP_ADMIN_PASSWORD_HASH must be a BCrypt hash ($2a$, $2b$ or $2y$)");
		}
	}

	private static void requireAtMost(String value, int max, String variable) {
		if (length(value) > max) {
			throw new IllegalStateException(variable + " must be at most " + max + " characters");
		}
	}

	/** True when all four values are set (and valid). */
	public boolean enabled() {
		return !centerName.isEmpty();
	}

	private static String strip(String value) {
		return value == null ? "" : value.strip();
	}

	private static int length(String value) {
		return value.codePointCount(0, value.length());
	}

	/** Never prints a value. */
	@Override
	public String toString() {
		return "BootstrapProperties[redacted, enabled=" + enabled() + "]";
	}
}
