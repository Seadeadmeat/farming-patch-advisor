package com.farmingpatchadvisor;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class StorageScanReminderOverlayTest
{
	@Test
	public void identifiesTheStorageSourceThatStillNeedsScanning()
	{
		assertEquals("Check Seed Vault and bank to update",
			StorageScanReminderOverlay.scanInstruction(false, false));
		assertEquals("Check Seed Vault to update",
			StorageScanReminderOverlay.scanInstruction(true, false));
		assertEquals("Check bank to update",
			StorageScanReminderOverlay.scanInstruction(false, true));
	}
}
