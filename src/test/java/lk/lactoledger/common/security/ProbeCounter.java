package lk.lactoledger.common.security;

import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;

/** Counts how many times any ProbeController handler body ran. */
@Component
public class ProbeCounter {

	private final AtomicInteger hits = new AtomicInteger();

	public void hit() {
		hits.incrementAndGet();
	}

	public int hits() {
		return hits.get();
	}

	public void reset() {
		hits.set(0);
	}
}
