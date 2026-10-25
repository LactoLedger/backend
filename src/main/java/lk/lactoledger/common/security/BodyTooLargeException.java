package lk.lactoledger.common.security;

import java.io.IOException;

/**
 * Thrown by the limited request stream when a body is over the limit. An IOException on purpose: Spring turns an
 * unreadable body into HttpMessageNotReadableException, which already answers 400 "Invalid request". The message is
 * fixed and carries no part of the request.
 */
class BodyTooLargeException extends IOException {

	BodyTooLargeException() {
		super("Request body too large");
	}
}
