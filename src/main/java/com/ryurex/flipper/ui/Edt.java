package com.ryurex.flipper.ui;

import javax.swing.SwingUtilities;

/** Run UI work on the Swing event thread, whichever thread calls. */
public final class Edt
{
	private Edt()
	{
	}

	public static void run(Runnable r)
	{
		if (SwingUtilities.isEventDispatchThread())
		{
			r.run();
		}
		else
		{
			SwingUtilities.invokeLater(r);
		}
	}
}
