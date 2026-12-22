package com.ryurex.flipper.ui;

import javax.swing.JComponent;

/** A sidebar tab that loads its own data. All methods run on the EDT. */
interface Tab
{
	String title();

	JComponent view();

	/** Load data. force=false may skip when data is fresh or a request is already running. */
	void refresh(boolean force);
}
