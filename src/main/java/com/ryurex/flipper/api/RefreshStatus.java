package com.ryurex.flipper.api;

import lombok.Data;

/** GET /api/v1/plugin/refresh-status: when the 1-minute price collector last ran. Timestamps are epoch seconds. */
@Data
public class RefreshStatus
{
	private Long lastTs;
	private int intervalSec = 60;
	private Long nextTs;
	private int written;
	private boolean ok;
}
