package com.ryurex.flipper.tracking;

import java.io.IOException;

/** Tiny named-text storage so the sync logic can be tested without a disk. */
public interface StateStore
{
	/** Contents of the named entry, or null when it does not exist. */
	String read(String name) throws IOException;

	void write(String name, String content) throws IOException;
}
