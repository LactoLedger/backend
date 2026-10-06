package lk.lactoledger.collectioncenter;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Creates the first Collection Center and its first Admin from environment variables (TBD-18 assumption, ADR-0006 D2
 * and addendum 3). Idempotent: an existing center is reused, an existing admin username changes nothing. No
 * plaintext password is ever handled: the Admin's BCrypt hash comes ready-made from configuration. A @Component, not a
 * @Service: it is not a request-time service, so the role-annotation rule of ADR-0005 G4 does not apply.
 * Logs say what happened, never a name, region, username or hash.
 */
@Component
public class FirstAdminBootstrap implements ApplicationRunner {

	static final int LOCK_SECONDS = 10;

	private static final Logger log = LoggerFactory.getLogger(FirstAdminBootstrap.class);

	private final BootstrapProperties properties;
	private final BootstrapCenterRepository centers;
	private final BootstrapAdminRepository admins;
	private final TransactionOperations transactions;

	public FirstAdminBootstrap(BootstrapProperties properties, BootstrapCenterRepository centers,
			BootstrapAdminRepository admins, TransactionOperations transactions) {
		this.properties = properties;
		this.centers = centers;
		this.admins = admins;
		this.transactions = transactions;
	}

	@Override
	public void run(ApplicationArguments args) {
		bootstrap();
	}

	/** @throws IllegalStateException when several centers share the configured name and region */
	public void bootstrap() {
		if (!properties.enabled()) {
			log.info("First-Admin bootstrap is disabled");
			return;
		}
		transactions.execute(status -> {
			provision();
			return null;
		});
	}

	private void provision() {
		if (!centers.tryLock(LOCK_SECONDS)) {
			log.warn("First-Admin bootstrap could not get its lock, skipped");
			return;
		}
		// The lock is bound to this connection. It is released only after the transaction has ended, so another
		// instance that waits for it sees the committed rows. Without a transaction, the finally block releases it.
		boolean deferred = TransactionSynchronizationManager.isSynchronizationActive();
		if (deferred) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCompletion(int status) {
					unlockQuietly();
				}
			});
		}
		try {
			String centerId = findOrCreateCenter();
			if (admins.insert(centerId, properties.adminUsername(), properties.adminPasswordHash())) {
				log.info("First-Admin bootstrap created the first Admin");
			}
			else {
				log.warn("First-Admin bootstrap admin username already exists, nothing changed");
			}
		}
		finally {
			if (!deferred) {
				unlockQuietly();
			}
		}
	}

	private String findOrCreateCenter() {
		List<String> ids = centers.findIdsByNameAndRegion(properties.centerName(), properties.centerRegion());
		if (ids.size() > 1) {
			throw new IllegalStateException(
					"Several Collection Centers share the bootstrap name and region; startup stopped");
		}
		if (ids.size() == 1) {
			log.info("First-Admin bootstrap reused the existing Collection Center");
			return ids.get(0);
		}
		log.info("First-Admin bootstrap created the Collection Center");
		return centers.insert(properties.centerName(), properties.centerRegion());
	}

	private void unlockQuietly() {
		try {
			centers.unlock();
		}
		catch (RuntimeException e) {
			log.warn("First-Admin bootstrap could not release its lock");
		}
	}
}
