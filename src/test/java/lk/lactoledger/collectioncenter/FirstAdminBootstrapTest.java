package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

/** No Spring context, no database: repositories are mocks. Values are fake; no log or message may echo them. */
class FirstAdminBootstrapTest {

	private static final String HASH = BootstrapPropertiesTest.HASH;

	private BootstrapCenterRepository centers;
	private BootstrapAdminRepository admins;

	@BeforeEach
	void setUp() {
		centers = mock(BootstrapCenterRepository.class);
		admins = mock(BootstrapAdminRepository.class);
		when(centers.tryLock(anyInt())).thenReturn(true);
		when(centers.findIdsByNameAndRegion(anyString(), anyString())).thenReturn(List.of());
		when(centers.insert(anyString(), anyString())).thenReturn("center-1");
		when(admins.insert(anyString(), anyString(), anyString())).thenReturn(true);
	}

	private FirstAdminBootstrap bootstrap(BootstrapProperties properties) {
		return new FirstAdminBootstrap(properties, centers, admins, TransactionOperations.withoutTransaction());
	}

	private static BootstrapProperties enabled() {
		return new BootstrapProperties("Kandy", "Central", "boss", HASH);
	}

	// Given all four variables blank
	// When the bootstrap runs
	// Then nothing is touched
	@Test
	void reqFuncFarmcc6_tbd18_givenDisabled_whenRunning_thenNoRepositoryCall() {
		bootstrap(new BootstrapProperties("", "", "", "")).bootstrap();
		verifyNoInteractions(centers, admins);
	}

	// Given no center with that name and region
	// When the bootstrap runs
	// Then the center is created, the ADMIN is inserted for it with the given hash unchanged, and the lock is released
	@Test
	void reqFuncFarmcc6_tbd18_givenNoCenter_whenRunning_thenCenterAndAdminCreatedAndLockReleased() {
		bootstrap(enabled()).bootstrap();

		verify(centers).insert("Kandy", "Central");
		verify(admins).insert("center-1", "boss", HASH);
		verify(centers).unlock();
	}

	// Given exactly one center with that name and region
	// When the bootstrap runs
	// Then it is reused and no center is inserted
	@Test
	void reqFuncFarmcc6_tbd18_givenOneMatchingCenter_whenRunning_thenReused() {
		when(centers.findIdsByNameAndRegion("Kandy", "Central")).thenReturn(List.of("existing"));

		bootstrap(enabled()).bootstrap();

		verify(centers, never()).insert(anyString(), anyString());
		verify(admins).insert("existing", "boss", HASH);
	}

	// Given two centers with the same name and region
	// When the bootstrap runs
	// Then it fails without naming a value, nothing is inserted, and the lock is released
	@Test
	void reqFuncFarmcc6_tbd18_givenTwoMatchingCenters_whenRunning_thenFailsAndReleasesLock() {
		when(centers.findIdsByNameAndRegion("Kandy", "Central")).thenReturn(List.of("a", "b"));

		assertThatThrownBy(() -> bootstrap(enabled()).bootstrap()).isInstanceOf(IllegalStateException.class)
				.hasMessageNotContaining("Kandy").hasMessageNotContaining("Central");

		verify(admins, never()).insert(anyString(), anyString(), anyString());
		verify(centers).unlock();
	}

	// Given the admin username already exists
	// When the bootstrap runs
	// Then nothing fails and nothing else is changed
	@Test
	void reqFuncFarmcc6_tbd18_givenExistingAdminUsername_whenRunning_thenNoFailure() {
		when(admins.insert(anyString(), anyString(), anyString())).thenReturn(false);

		assertThatCode(() -> bootstrap(enabled()).bootstrap()).doesNotThrowAnyException();

		verify(centers).unlock();
	}

	// Given the lock is held by another instance
	// When the bootstrap runs
	// Then it is skipped without failing, and nothing is read or written
	@Test
	void reqFuncFarmcc6_tbd18_givenLockNotObtained_whenRunning_thenSkipped() {
		when(centers.tryLock(anyInt())).thenReturn(false);

		assertThatCode(() -> bootstrap(enabled()).bootstrap()).doesNotThrowAnyException();

		verify(centers, never()).findIdsByNameAndRegion(anyString(), anyString());
		verify(centers, never()).unlock();
		verifyNoInteractions(admins);
	}

	// Given the admin insert throws
	// When the bootstrap runs
	// Then the exception propagates and the lock is still released
	@Test
	void reqFuncFarmcc6_tbd18_givenExceptionDuringWork_whenRunning_thenLockReleased() {
		when(admins.insert(any(), any(), any())).thenThrow(new IllegalStateException("boom"));

		assertThatThrownBy(() -> bootstrap(enabled()).bootstrap()).isInstanceOf(IllegalStateException.class);

		verify(centers).unlock();
	}
}
