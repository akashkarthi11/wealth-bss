package com.wealth.bss.config;

// The one failure of every call to an outside API. The message is short and never holds a secret or an answer body.
public class ExternalApiException extends IllegalStateException {

	private static final long serialVersionUID = 1L;

	// TIMEOUT and UNREACHABLE: no answer came. The others: the provider answered, or (CONFIG_ERROR) nothing was sent.
	public enum Code {
		TIMEOUT, UNREACHABLE, AUTH_REFUSED, SLOW_DOWN, REFUSED, REMOTE_ERROR, MAPPING_FAILED, CONFIG_ERROR
	}

	private final Code code;
	private final int httpStatus;

	public ExternalApiException(Code code, String message) {
		this(code, 0, message);
	}

	public ExternalApiException(Code code, int httpStatus, String message) {
		super(message);
		this.code = code;
		this.httpStatus = httpStatus;
	}

	public Code code() {
		return code;
	}

	// The HTTP status of the answer; 0 when there was none.
	public int httpStatus() {
		return httpStatus;
	}

	// The provider said the key, the token or the sign-in is not valid.
	public boolean refused() {
		return code == Code.AUTH_REFUSED;
	}
}
