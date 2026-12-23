package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import javax.inject.Inject;
import javax.inject.Singleton;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Item icons for the panel. RuneLite's own item sprites need the game cache, which is not there before login,
 * so icons come from RuneLite's public static mirror on jsDelivr. Each icon is downloaded at most once, then
 * kept on disk (and in memory) so the mirror is never asked twice. The key is never sent here.
 */
@Slf4j
@Singleton
public class IconCache
{
	static final String BASE = "https://cdn.jsdelivr.net/gh/runelite/static.runelite.net@gh-pages/cache/item/icon/";
	private static final int MAX_BYTES = 64 * 1024;

	private final OkHttpClient http;
	private final RyurexFlipperConfig config;
	private final Map<Integer, ImageIcon> memory = new ConcurrentHashMap<>();
	private final Set<Integer> loading = Collections.synchronizedSet(new HashSet<>());
	/** Ids the mirror does not have; not asked again this session. */
	private final Set<Integer> missing = Collections.synchronizedSet(new HashSet<>());
	/** One thread: reads/writes the disk folder and keeps downloads gentle. */
	private volatile ExecutorService worker = newWorker();

	private static ExecutorService newWorker()
	{
		return Executors.newSingleThreadExecutor(r ->
		{
		Thread t = new Thread(r, "ryurex-icons");
		t.setDaemon(true);
		return t;
		});
	}

	private volatile Filepath dir;

	@Inject
	public IconCache(OkHttpClient http, RyurexFlipperConfig config)
	{
		this.http = http;
		this.config = config;
	}

	/** Folder for saved icons; call once at startup. Without it icons are kept in memory only. */
	public void start(Filepath folder)
	{
		if (worker.isShutdown())
		{
			worker = newWorker();   // the plugin was switched off and on again
		}
		loading.clear();
		try
		{
			if (!folder.exists())
			{
				folder.createDirectories();
			}
			dir = folder;
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not create icon folder: {}", e.getClass().getSimpleName());
		}
	}

	public void stop()
	{
		worker.shutdownNow();
	}

	/** Show the icon on the label as soon as it is available (now if cached, later otherwise). */
	public void bind(int itemId, JLabel label)
	{
		if (itemId <= 0)
		{
			return;
		}
		ImageIcon cached = memory.get(itemId);
		if (cached != null)
		{
			label.setIcon(cached);
			return;
		}
		if (missing.contains(itemId) || !loading.add(itemId))
		{
			// already loading: another label will get it; this one is filled on its next refresh
			if (!missing.contains(itemId))
			{
				worker.execute(() -> Edt.run(() ->
				{
					ImageIcon i = memory.get(itemId);
					if (i != null)
					{
						label.setIcon(i);
					}
				}));
			}
			return;
		}
		try
		{
			worker.execute(() -> load(itemId, label));
		}
		catch (RuntimeException e)
		{
			loading.remove(itemId);
		}
	}

	private void load(int itemId, JLabel label)
	{
		try
		{
			byte[] bytes = readDisk(itemId);
			if (bytes == null)
			{
				if (!config.syncEnabled())
				{
					return; // no network before the user accepted the notice; asked again on the next refresh
				}
				bytes = download(itemId);
				if (bytes != null)
				{
					writeDisk(itemId, bytes);
				}
			}
			BufferedImage img = bytes == null ? null : ImageIO.read(new ByteArrayInputStream(bytes));
			if (img == null)
			{
				missing.add(itemId);
				return;
			}
			ImageIcon icon = new ImageIcon(img);
			memory.put(itemId, icon);
			Edt.run(() -> label.setIcon(icon));
		}
		catch (IOException | RuntimeException e)
		{
			log.debug("Ryurex icon {} failed: {}", itemId, e.getClass().getSimpleName());
		}
		finally
		{
			loading.remove(itemId);
		}
	}

	private byte[] readDisk(int itemId)
	{
		Filepath d = dir;
		if (d == null)
		{
			return null;
		}
		try
		{
			Filepath f = d.join(itemId + ".png");
			if (!f.exists() || f.size() > MAX_BYTES)
			{
				return null;
			}
			try (InputStream in = f.openInputStream())
			{
				return readAll(in);
			}
		}
		catch (IOException e)
		{
			return null;
		}
	}

	private void writeDisk(int itemId, byte[] bytes)
	{
		Filepath d = dir;
		if (d == null)
		{
			return;
		}
		try
		{
			d.join(itemId + ".png").write(bytes);
		}
		catch (IOException e)
		{
			log.debug("Ryurex could not save icon {}", itemId);
		}
	}

	/** Blocking download; only ever runs on the icon worker, never the client or Swing thread. */
	private byte[] download(int itemId) throws IOException
	{
		HttpUrl url = HttpUrl.parse(BASE + itemId + ".png");
		if (url == null)
		{
			return null;
		}
		Request req = new Request.Builder().url(url).header("User-Agent", "RyurexFlipper (RuneLite)").build();
		try (Response r = http.newCall(req).execute())
		{
			if (r.code() == 404)
			{
				missing.add(itemId);
				return null;
			}
			if (!r.isSuccessful() || r.body() == null)
			{
				return null;
			}
			try (InputStream in = r.body().byteStream())
			{
				return readAll(in);
			}
		}
	}

	private static byte[] readAll(InputStream in) throws IOException
	{
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		byte[] buf = new byte[4096];
		int n;
		while ((n = in.read(buf)) > 0)
		{
			out.write(buf, 0, n);
			if (out.size() > MAX_BYTES)
			{
				throw new IOException("icon too large");
			}
		}
		return out.toByteArray();
	}
}
