package com.farmingpatchadvisor;

import java.util.concurrent.atomic.AtomicLong;

/** Requests may arrive on any thread; a rebuild only acknowledges the revision it started with. */
final class PanelRefreshState
{
	private final AtomicLong requested = new AtomicLong(1);
	private long rendered;

	void request() { requested.incrementAndGet(); }
	long begin() { return requested.get(); }
	void finish(long started) { rendered = started; }
	boolean pending() { return rendered != requested.get(); }
}
