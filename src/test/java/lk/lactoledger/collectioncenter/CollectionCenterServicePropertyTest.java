package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.StaffRole;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.springframework.security.crypto.password.PasswordEncoder;

/** Property tests (jqwik) for account creation. All values are fake. Traceability (SRS Appendix F): TC-BB-FARMCC-06. */
class CollectionCenterServicePropertyTest {

	private static final String SAFE = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._-@+";

	private final CallerScope scope = new CenterScope("center-X");

	@Provide
	Arbitrary<String> username() {
		return Arbitraries.strings().withChars(SAFE.toCharArray()).ofMinLength(1).ofMaxLength(50);
	}

	/** ASCII passwords of 8 to 72 bytes (one byte per character), boundaries included. */
	@Provide
	Arbitrary<String> acceptablePassword() {
		return Arbitraries.strings().ascii().ofMinLength(8).ofMaxLength(72).filter(s -> !s.isBlank());
	}

	@Provide
	Arbitrary<String> shortPassword() {
		return Arbitraries.strings().ascii().ofMinLength(0).ofMaxLength(7);
	}

	@Provide
	Arbitrary<String> otherCenterId() {
		return Arbitraries.strings().alpha().numeric().withChars('-').ofMinLength(0).ofMaxLength(40)
				.filter(s -> !s.equals("center-X"));
	}

	private CollectionCenterService service(StaffAccountRepository staffAccounts, PasswordEncoder encoder) {
		return new CollectionCenterService(mock(CollectionCenterRepository.class), staffAccounts, mock(StaffDirectoryRepository.class), encoder);
	}

	// Given any username of 1 to 50 non-space characters and any password of 8 to 72 bytes
	// When a staff account is created
	// Then it is accepted and the repository receives the username and the encoded hash
	@Property(tries = 300)
	void reqFuncFarmcc6_givenAnyValidUsernameAndPassword_whenCreating_thenAccepted(
			@ForAll("username") String username, @ForAll("acceptablePassword") String password) {
		StaffAccountRepository staffAccounts = mock(StaffAccountRepository.class);
		PasswordEncoder encoder = mock(PasswordEncoder.class);
		when(encoder.encode(password)).thenReturn("hash");
		when(staffAccounts.insert(any(), any())).thenReturn("staff-1");

		assertThat(password.getBytes(StandardCharsets.UTF_8).length).isBetween(8, 72);
		service(staffAccounts, encoder).createStaffAccount(scope, "center-X", username, password, StaffRole.STAFF);

		verify(staffAccounts).insert(scope, new NewStaffAccount(username, StaffRole.STAFF, "hash"));
	}

	// Given any password shorter than 8 characters
	// When a staff account is created
	// Then it is always rejected, with no hashing and no insert
	@Property(tries = 200)
	void reqFuncFarmcc6_givenAnyPasswordUnderEightCharacters_whenCreating_thenAlwaysRejected(
			@ForAll("username") String username, @ForAll("shortPassword") String password) {
		StaffAccountRepository staffAccounts = mock(StaffAccountRepository.class);
		PasswordEncoder encoder = mock(PasswordEncoder.class);

		assertThatThrownBy(() -> service(staffAccounts, encoder).createStaffAccount(scope, "center-X", username,
				password, StaffRole.ADMIN)).isInstanceOf(InvalidRequestException.class);
		verifyNoInteractions(staffAccounts, encoder);
	}

	// Given any path center id other than the caller's
	// When a staff account is created
	// Then it is always a 404 with no hashing and no insert
	@Property(tries = 200)
	void reqFuncFarmcc6_givenAnyOtherCenterId_whenCreating_thenAlwaysNotFoundWithoutSideEffects(
			@ForAll("otherCenterId") String path, @ForAll("username") String username,
			@ForAll("acceptablePassword") String password) {
		StaffAccountRepository staffAccounts = mock(StaffAccountRepository.class);
		PasswordEncoder encoder = mock(PasswordEncoder.class);

		assertThatThrownBy(() -> service(staffAccounts, encoder).createStaffAccount(scope, path, username, password,
				StaffRole.STAFF)).isInstanceOf(ResourceNotFoundException.class);
		verifyNoInteractions(staffAccounts, encoder);
	}
}
