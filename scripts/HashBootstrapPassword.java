import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Prints the BCrypt hash of a password for BOOTSTRAP_ADMIN_PASSWORD_HASH (see README, "First Collection Center and
 * Admin"). The password is read from a hidden prompt (or from standard input when there is no console), so it never
 * appears in a command line, a file or the shell history. Cost 12 is the default of BCRYPT_STRENGTH.
 */
public class HashBootstrapPassword {

	public static void main(String[] args) throws IOException {
		String password;
		Console console = System.console();
		if (console != null) {
			password = new String(console.readPassword("Password (not echoed): "));
		}
		else {
			password = new BufferedReader(new InputStreamReader(System.in)).readLine();
		}
		if (password == null || password.isBlank()) {
			System.err.println("No password given.");
			System.exit(1);
		}
		if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
			System.err.println("A password longer than 72 bytes is not supported by BCrypt.");
			System.exit(1);
		}
		System.out.println(new BCryptPasswordEncoder(12).encode(password));
	}
}
