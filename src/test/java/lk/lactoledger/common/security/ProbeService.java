package lk.lactoledger.common.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/** Stands in for a service layer that denies access from inside a controller call. */
@Component
public class ProbeService {

	void denied() {
		throw new AccessDeniedException("not allowed for reasons that must stay private");
	}
}
