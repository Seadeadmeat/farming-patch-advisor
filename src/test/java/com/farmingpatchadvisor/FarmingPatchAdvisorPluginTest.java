package com.farmingpatchadvisor;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

public class FarmingPatchAdvisorPluginTest
{
	public static void main(String[] args) throws Exception
	{
		if (Boolean.getBoolean("fpa.benchmark") && java.util.Arrays.asList(args).contains("--developer-mode"))
		{
			BenchmarkProbe.install(new DevBenchmarkRecorder(System.getProperty("fpa.version", "1.16.1")));
		}
		ExternalPluginManager.loadBuiltin(FarmingPatchAdvisorPlugin.class);
		RuneLite.main(args);
	}
}
