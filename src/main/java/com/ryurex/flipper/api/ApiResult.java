package com.ryurex.flipper.api;

import lombok.Value;

/**
 * Outcome of one call to the Ryurex server. Never carries the API key.
 */
@Value
public class ApiResult<T>
{
	public enum Status
	{
		OK,
		/** Key missing, wrong, or revoked (401/403 or authenticated=false). */
		UNAUTHORIZED,
		RATE_LIMITED,
		/** Network failure: DNS, connect, timeout. */
		OFFLINE,
		SERVER_ERROR,
		/** Server answered but body was not the JSON we expected. */
		BAD_RESPONSE,
		/** Request was not sent (sync disabled, no key, bad URL). */
		NOT_SENT,
		/** 304: the data the caller already has is still current. */
		NOT_MODIFIED
	}

	Status status;
	T value;
	int httpCode;
	String message;
	/** ETag header of the response, or "" when absent. */
	String etag;
	/** Seconds the server asked us to wait (Retry-After on a 429), or 0 when it did not say. */
	int retryAfterSec;

	public static <T> ApiResult<T> ok(T value, int code)
	{
		return new ApiResult<>(Status.OK, value, code, "", "", 0);
	}

	public static <T> ApiResult<T> ok(T value, int code, String etag)
	{
		return new ApiResult<>(Status.OK, value, code, "", etag == null ? "" : etag, 0);
	}

	public static <T> ApiResult<T> fail(Status status, int code, String message)
	{
		return new ApiResult<>(status, null, code, message, "", 0);
	}

	public static <T> ApiResult<T> rateLimited(int code, String message, int retryAfterSec)
	{
		return new ApiResult<>(Status.RATE_LIMITED, null, code, message, "", Math.max(0, retryAfterSec));
	}

	public boolean isOk()
	{
		return status == Status.OK;
	}
}
