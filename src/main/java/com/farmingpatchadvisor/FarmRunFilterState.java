package com.farmingpatchadvisor;

import javax.inject.Singleton;

@Singleton
final class FarmRunFilterState
{
	private volatile FarmRunFilter selected = FarmRunFilter.ALL;

	FarmRunFilter getSelected()
	{
		return selected;
	}

	void setSelected(FarmRunFilter selected)
	{
		this.selected = selected == null ? FarmRunFilter.ALL : selected;
	}

	boolean includes(PatchType patchType)
	{
		FarmRunFilter current = selected;
		return !current.isCompostOnly() && current.includes(FarmRunType.forPatchType(patchType));
	}

	boolean includesCompost(boolean includeWithAll)
	{
		return selected.includesCompost(includeWithAll);
	}
}
