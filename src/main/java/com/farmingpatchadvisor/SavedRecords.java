package com.farmingpatchadvisor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.runelite.client.config.ConfigManager;

/** Decode independent records without sacrificing good records to a damaged neighbour. */
final class SavedRecords
{
	private SavedRecords() { }

	static <T> Result<T> decode(String stored, Function<String, T> parser)
	{
		List<T> valid = new ArrayList<>();
		int rejected = 0;
		if (stored != null && !stored.isEmpty())
		{
			for (String record : stored.split(";", -1))
			{
				try { valid.add(parser.apply(record)); }
				catch (IllegalArgumentException ex) { rejected++; }
			}
		}
		return new Result<>(List.copyOf(valid), rejected);
	}

	// Retain the first damaged source for manual recovery, even after valid records are saved again.
	static void preserve(ConfigManager config, String group, String profile, String key, String raw)
	{
		String recovery = key + "Recovery";
		if (profile != null && raw != null && config.getConfiguration(group, profile, recovery) == null)
		{
			config.setConfiguration(group, profile, recovery, raw);
		}
	}

	static void require(boolean condition, String reason)
	{
		if (!condition) { throw new IllegalArgumentException(reason); }
	}

	static final class Result<T>
	{
		final List<T> valid;
		final int rejected;

		private Result(List<T> valid, int rejected)
		{
			this.valid = valid;
			this.rejected = rejected;
		}
	}
}
