package com.ryurex.flipper.tracking;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import net.runelite.client.util.Filepath;

/** Stores entries as files in the plugin's own folder. All file access goes through RuneLite's Filepath. */
public final class FilepathStore implements StateStore
{
	private final Filepath dir;

	public FilepathStore(Filepath dir) throws IOException
	{
		this.dir = dir;
		if (!dir.exists())
		{
			dir.createDirectories();
		}
	}

	@Override
	public String read(String name) throws IOException
	{
		Filepath file = dir.join(name);
		if (!file.exists())
		{
			return null;
		}
		StringBuilder sb = new StringBuilder();
		try (BufferedReader r = file.openBufferedReader())
		{
			char[] buf = new char[4096];
			int n;
			while ((n = r.read(buf)) > 0)
			{
				sb.append(buf, 0, n);
			}
		}
		return sb.toString();
	}

	@Override
	public void write(String name, String content) throws IOException
	{
		// Write a temp file then swap it in, so a crash mid-write never leaves a half-written save.
		Filepath tmp = dir.join(name + ".tmp");
		tmp.write(content, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
		tmp.moveTo(dir.join(name), StandardCopyOption.REPLACE_EXISTING);
	}
}
