package com.farmingpatchadvisor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Stroke;
import java.awt.geom.Area;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;

final class FarmingPatchOverlay extends Overlay
{
	private static final Stroke BOUNDARY_STROKE = new BasicStroke(2);
	private static final Color CONTRACT_CLEAR_COLOR = new Color(255, 152, 31);
	private final Client client;
	private final FarmingPatchAdvisorPlugin plugin;
	private final FarmingPatchAdvisorConfig config;
	private final FarmingLoadout farmingLoadout;
	private final FarmingContractManager contractManager;
	private final PatchTimerManager timerManager;
	private final FarmRunFilterState runFilterState;
	private List<PatchObject> layoutInput = List.of();
	private List<PatchGroup> layout = List.of();

	void clearLayout()
	{
		layoutInput = List.of();
		layout = List.of();
	}

	@Inject
	private FarmingPatchOverlay(Client client, FarmingPatchAdvisorPlugin plugin, FarmingPatchAdvisorConfig config,
		FarmingLoadout farmingLoadout, FarmingContractManager contractManager,
		PatchTimerManager timerManager, FarmRunFilterState runFilterState)
	{
		this.client = client;
		this.plugin = plugin;
		this.config = config;
		this.farmingLoadout = farmingLoadout;
		this.contractManager = contractManager;
		this.timerManager = timerManager;
		this.runFilterState = runFilterState;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_SCENE);
		setPriority(PRIORITY_LOW);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		long benchmarkStart = BenchmarkProbe.begin();
		boolean failed = false;
		try
		{
			return renderMeasured(graphics);
		}
		catch (RuntimeException | Error ex)
		{
			failed = true;
			throw ex;
		}
		finally
		{
			BenchmarkProbe.end(BenchmarkProbe.Metric.PATCH_OVERLAY, benchmarkStart, failed);
		}
	}

	private Dimension renderMeasured(Graphics2D graphics)
	{
		if (!config.showPatchLabels() || plugin.getPatchObjects().isEmpty())
		{
			clearLayout();
			return null;
		}

		Set<ChecklistPatch> selectedPatches = ChecklistPatch.selected(config);
		List<FarmRunPatch> route = farmingLoadout.activeRoute();
		// Share recommendations within the frame and reuse generation-cached crop data.
		EnumMap<PatchType, Crop> recommendations = new EnumMap<>(PatchType.class);
		List<PatchObject> remaining = new ArrayList<>();
		FarmingContract contract = config.showFarmingContract() && config.highlightContractPatch()
			? contractManager.getContract() : null;
		PatchTimer plantedContract = null;
		boolean contractTimerChecked = false;
		for (GameObject object : plugin.getPatchObjects())
		{
			if (object.getWorldView() == null || object.getPlane() != object.getWorldView().getPlane())
			{
				continue;
			}

			PatchType patchType = plugin.getPatchType(object);
			if (!shouldHighlight(patchType, selectedPatches, runFilterState))
			{
				continue;
			}
			Crop contractCrop = null;
			if (contract != null && contract.getCrop().getPatchType() == patchType
				&& "Farming Guild".equals(PatchLocationCatalog.name(object.getWorldLocation())))
			{
				if (!contractTimerChecked)
				{
					plantedContract = plantedContractTimer(contract);
					contractTimerChecked = true;
				}
				if (plantedContract == null || belongsToPlantedContractPatch(
					object.getWorldLocation(), plantedContract.getPatchLocation()))
				{
					contractCrop = contract.getCrop();
				}
			}
			if (contractCrop == null && !recommendations.containsKey(patchType))
			{
				recommendations.put(patchType, farmingLoadout.recommendedCrop(patchType));
			}
			Crop crop = contractCrop != null ? contractCrop
				: recommendations.get(patchType);
			if (crop == null)
			{
				continue;
			}

			remaining.add(new PatchObject(object, patchType, crop, contractCrop != null));
		}

		// Cache only scene-space geometry. Camera projection, timers, crop state and color remain live.
		if (!layoutInput.equals(remaining))
		{
			BenchmarkProbe.count(BenchmarkProbe.Counter.PATCH_LAYOUT_REBUILD);
			layoutInput = List.copyOf(remaining);
			List<PatchGroup> groups = new ArrayList<>();
			while (!remaining.isEmpty())
			{
				PatchObject first = remaining.remove(remaining.size() - 1);
				List<PatchObject> group = collectConnectedPatch(first, remaining);
				PatchObject representative = group.stream().filter(patch -> patch.contractPatch)
					.findFirst().orElse(first);
				Set<PatchTile> tiles = patchTiles(group);
				groups.add(new PatchGroup(representative, tiles, boundaryEdges(tiles)));
			}
			layout = List.copyOf(groups);
		}
		Instant now = Instant.now();
		for (PatchGroup group : layout)
		{
			PatchObject representative = group.representative;
			PatchTimer timer = timerManager.findTimer(representative.object.getWorldLocation(),
				representative.patchType, 4);
			Crop observedCrop = plugin.getPatchCrop(representative.object, representative.patchType);
			Crop currentCrop = observedCrop != null ? observedCrop : timer == null ? null : timer.getCrop();
			boolean clearForContract = representative.contractPatch
				&& requiresClearingForContract(currentCrop, representative.crop);
			Area patchArea = canvasArea(group.tiles, representative.object);

			if (!patchArea.isEmpty())
			{
				Color color = timer != null && timer.isDead() ? Color.RED
					: timer != null && timer.isDiseased() ? Color.YELLOW
						: timer != null && timer.isPicked() ? Color.WHITE
						: clearForContract ? CONTRACT_CLEAR_COLOR : config.seedColor();
				renderPatchBoundary(graphics, patchArea, group.edges, representative.object, color);

				Rectangle bounds = patchArea.getBounds();
				List<String> lines = new ArrayList<>();
				String location = PatchLocationCatalog.name(representative.object.getWorldLocation());
				for (int i = 0; i < route.size(); i++)
				{
					if (route.get(i).getLocation().equals(location)
						&& route.get(i).getPatchType() == representative.patchType)
					{
						lines.add("Patch #" + (i + 1));
						break;
					}
				}
				if (clearForContract)
				{
					lines.add("Clear patch for contract");
					lines.add("Next: " + representative.crop.getItemName() + " x"
						+ representative.crop.getQuantity());
				}
				else
				{
					if (currentCrop != null)
					{
						lines.add("Plant: " + currentCrop.getName());
						lines.add("Time remaining: " + patchTimeRemaining(timer, now));
					}
					else
					{
						lines.add(representative.crop.getItemName() + " x" + representative.crop.getQuantity()
							+ " (Lvl " + representative.crop.getLevel() + ")");
					}
				}
				boolean growing = timer != null && !timer.isDead() && !timer.isDiseased()
					&& now.isBefore(timer.getReadyAt());
				if (growing && (timer.needsCompost() || timer.needsWater()))
				{
					StringBuilder needs = new StringBuilder("Needs: ");
					if (timer.needsCompost())
					{
						needs.append("Compost");
					}
					if (timer.needsWater())
					{
						if (needs.length() > 7)
						{
							needs.append(" + ");
						}
						needs.append("Water");
					}
					lines.add(needs.toString());
				}
				int lineHeight = graphics.getFontMetrics().getHeight();
				int textY = bounds.y + bounds.height / 2 - (lines.size() - 1) * lineHeight / 2;
				for (String line : lines)
				{
					int textX = bounds.x + (bounds.width - graphics.getFontMetrics().stringWidth(line)) / 2;
					OverlayUtil.renderTextLocation(graphics, new Point(textX, textY), line, color);
					textY += lineHeight;
				}
			}
		}
		return null;
	}

	static boolean shouldHighlight(PatchType patchType, Set<ChecklistPatch> selectedPatches,
		FarmRunFilterState runFilterState)
	{
		return patchType != null
			&& ChecklistPatch.includes(selectedPatches, patchType)
			&& runFilterState.includes(patchType);
	}

	private PatchTimer plantedContractTimer(FarmingContract contract)
	{
		for (PatchTimer timer : timerManager.getTimers())
		{
			if (!timer.isDead() && timer.getCrop().equals(contract.getCrop())
				&& "Farming Guild".equals(PatchLocationCatalog.name(timer.getPatchLocation())))
			{
				return timer;
			}
		}
		return null;
	}

	static boolean belongsToPlantedContractPatch(WorldPoint objectLocation, WorldPoint timerLocation)
	{
		return objectLocation.getPlane() == timerLocation.getPlane()
			&& Math.abs(objectLocation.getX() - timerLocation.getX()) <= 1
			&& Math.abs(objectLocation.getY() - timerLocation.getY()) <= 1;
	}

	static boolean requiresClearingForContract(Crop currentCrop, Crop contractCrop)
	{
		return currentCrop != null && contractCrop != null && !contractCrop.equals(currentCrop);
	}

	static boolean usesContractGroundOutline(boolean contractPatch, Crop currentCrop)
	{
		return contractPatch && currentCrop != null;
	}

	static String patchTimeRemaining(PatchTimer timer, Instant now)
	{
		if (timer == null)
		{
			return "Inspect patch";
		}
		if (timer.isDead())
		{
			return "DEAD";
		}
		if (timer.isDiseased())
		{
			return "DISEASED";
		}
		if (timer.isPicked())
		{
			return "PICKED";
		}
		if (!now.isBefore(timer.getReadyAt()))
		{
			return "READY";
		}
		return PatchTimerOverlay.formatRemaining(Duration.between(now, timer.getReadyAt()));
	}

	private Set<PatchTile> patchTiles(List<PatchObject> group)
	{
		Set<PatchTile> tiles = new HashSet<>();
		for (PatchObject patchObject : group)
		{
			Point min = patchObject.min;
			Point max = patchObject.max;
			if (min == null || max == null)
			{
				if (patchObject.fallbackTile != null) { tiles.add(patchObject.fallbackTile); }
				continue;
			}
			for (int x = min.getX(); x <= max.getX(); x++)
			{
				for (int y = min.getY(); y <= max.getY(); y++)
				{
					tiles.add(new PatchTile(x, y));
				}
			}
		}
		return tiles;
	}

	private Area canvasArea(Set<PatchTile> tiles, GameObject reference)
	{
		Area area = new Area();
		for (PatchTile tile : tiles)
		{
			java.awt.Polygon polygon = Perspective.getCanvasTilePoly(client,
				LocalPoint.fromScene(tile.x, tile.y, reference.getWorldView()), reference.getPlane());
			if (polygon != null)
			{
				area.add(new Area(polygon));
			}
		}
		return area;
	}

	private void renderPatchBoundary(Graphics2D graphics, Area area, List<Edge> edges,
		GameObject reference, Color color)
	{
		Color previousColor = graphics.getColor();
		Stroke previousStroke = graphics.getStroke();
		graphics.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 25));
		graphics.fill(area);
		graphics.setColor(color);
		graphics.setStroke(BOUNDARY_STROKE);
		for (Edge edge : edges)
		{
			drawEdge(graphics, reference, edge.startX, edge.startY, edge.endX, edge.endY);
		}
		graphics.setStroke(previousStroke);
		graphics.setColor(previousColor);
	}

	static List<Edge> boundaryEdges(Set<PatchTile> tiles)
	{
		List<Edge> edges = new ArrayList<>();
		for (PatchTile tile : tiles)
		{
			if (!tiles.contains(new PatchTile(tile.x, tile.y - 1)))
			{
				edges.add(new Edge(tile.x, tile.y, tile.x + 1, tile.y));
			}
			if (!tiles.contains(new PatchTile(tile.x + 1, tile.y)))
			{
				edges.add(new Edge(tile.x + 1, tile.y, tile.x + 1, tile.y + 1));
			}
			if (!tiles.contains(new PatchTile(tile.x, tile.y + 1)))
			{
				edges.add(new Edge(tile.x + 1, tile.y + 1, tile.x, tile.y + 1));
			}
			if (!tiles.contains(new PatchTile(tile.x - 1, tile.y)))
			{
				edges.add(new Edge(tile.x, tile.y + 1, tile.x, tile.y));
			}
		}
		return List.copyOf(edges);
	}

	private void drawEdge(Graphics2D graphics, GameObject reference,
		int startX, int startY, int endX, int endY)
	{
		Point start = canvasCorner(reference, startX, startY);
		Point end = canvasCorner(reference, endX, endY);
		if (start != null && end != null)
		{
			graphics.drawLine(start.getX(), start.getY(), end.getX(), end.getY());
		}
	}

	private Point canvasCorner(GameObject reference, int sceneX, int sceneY)
	{
		LocalPoint tileCenter = LocalPoint.fromScene(sceneX, sceneY, reference.getWorldView());
		return Perspective.localToCanvas(client,
			tileCenter.plus(-Perspective.LOCAL_HALF_TILE_SIZE, -Perspective.LOCAL_HALF_TILE_SIZE),
			reference.getPlane());
	}

	private static List<PatchObject> collectConnectedPatch(PatchObject first, List<PatchObject> remaining)
	{
		List<PatchObject> group = new ArrayList<>();
		ArrayDeque<PatchObject> queue = new ArrayDeque<>();
		Set<GameObject> queued = new HashSet<>();
		queue.add(first);
		queued.add(first.object);

		while (!queue.isEmpty())
		{
			PatchObject current = queue.removeFirst();
			group.add(current);
			Iterator<PatchObject> iterator = remaining.iterator();
			while (iterator.hasNext())
			{
				PatchObject candidate = iterator.next();
				if (isAdjacent(current, candidate) && queued.add(candidate.object))
				{
					queue.addLast(candidate);
					iterator.remove();
				}
			}
		}
		return group;
	}

	private static boolean isAdjacent(PatchObject first, PatchObject second)
	{
		if (first.patchType != second.patchType
			|| first.view != second.view
			|| first.plane != second.plane)
		{
			return false;
		}

		Point firstMin = first.min;
		Point firstMax = first.max;
		Point secondMin = second.min;
		Point secondMax = second.max;
		if (firstMin != null && firstMax != null && secondMin != null && secondMax != null)
		{
			return sceneAreasTouch(firstMin, firstMax, secondMin, secondMax);
		}

		WorldPoint a = first.location;
		WorldPoint b = second.location;
		return Math.abs(a.getX() - b.getX()) <= 1 && Math.abs(a.getY() - b.getY()) <= 1;
	}

	static boolean sceneAreasTouch(Point firstMin, Point firstMax, Point secondMin, Point secondMax)
	{
		return firstMin.getX() <= secondMax.getX() + 1
			&& secondMin.getX() <= firstMax.getX() + 1
			&& firstMin.getY() <= secondMax.getY() + 1
			&& secondMin.getY() <= firstMax.getY() + 1;
	}

	private static final class PatchObject
	{
		private final GameObject object;
		private final PatchType patchType;
		private final Crop crop;
		private final boolean contractPatch;
		private final WorldView view;
		private final int plane;
		private final Point min;
		private final Point max;
		private final WorldPoint location;
		private final PatchTile fallbackTile;

		private PatchObject(GameObject object, PatchType patchType, Crop crop, boolean contractPatch)
		{
			this.object = object;
			this.patchType = patchType;
			this.crop = crop;
			this.contractPatch = contractPatch;
			view = object.getWorldView();
			plane = object.getPlane();
			min = object.getSceneMinLocation();
			max = object.getSceneMaxLocation();
			location = object.getWorldLocation();
			LocalPoint local = min == null || max == null ? object.getLocalLocation() : null;
			fallbackTile = local == null ? null : new PatchTile(local.getSceneX(), local.getSceneY());
		}

		@Override
		public boolean equals(Object other)
		{
			if (!(other instanceof PatchObject)) { return false; }
			PatchObject patch = (PatchObject) other;
			return object == patch.object && patchType == patch.patchType && crop == patch.crop
				&& contractPatch == patch.contractPatch && view == patch.view && plane == patch.plane
				&& Objects.equals(min, patch.min) && Objects.equals(max, patch.max)
				&& location.equals(patch.location) && Objects.equals(fallbackTile, patch.fallbackTile);
		}

		@Override
		public int hashCode()
		{
			return System.identityHashCode(object);
		}
	}

	private static final class PatchGroup
	{
		private final PatchObject representative;
		private final Set<PatchTile> tiles;
		private final List<Edge> edges;

		private PatchGroup(PatchObject representative, Set<PatchTile> tiles, List<Edge> edges)
		{
			this.representative = representative;
			this.tiles = tiles;
			this.edges = edges;
		}
	}

	static final class Edge
	{
		final int startX, startY, endX, endY;

		private Edge(int startX, int startY, int endX, int endY)
		{
			this.startX = startX;
			this.startY = startY;
			this.endX = endX;
			this.endY = endY;
		}
	}

	static final class PatchTile
	{
		private final int x;
		private final int y;

		PatchTile(int x, int y)
		{
			this.x = x;
			this.y = y;
		}

		@Override
		public boolean equals(Object other)
		{
			return other instanceof PatchTile && ((PatchTile) other).x == x && ((PatchTile) other).y == y;
		}

		@Override
		public int hashCode()
		{
			return 31 * x + y;
		}
	}
}
