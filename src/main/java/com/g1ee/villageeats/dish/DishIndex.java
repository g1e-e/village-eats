package com.g1ee.villageeats.dish;

import com.g1ee.villageeats.VillageEats;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-dimension index of restaurant dishes (placed food blocks and filled item frames) and their owners.
 * Villagers search this list instead of scanning blocks, so there is no search radius to worry about.
 * Stale entries are dropped lazily when a lookup finds the dish gone.
 */
public class DishIndex extends SavedData {
	public record BlockEntry(long pos, UUID owner) {
		static final Codec<BlockEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.LONG.fieldOf("pos").forGetter(BlockEntry::pos),
				UUIDUtil.CODEC.fieldOf("owner").forGetter(BlockEntry::owner)
		).apply(i, BlockEntry::new));
	}

	public record FrameEntry(UUID frame, long pos, UUID owner) {
		static final Codec<FrameEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
				UUIDUtil.CODEC.fieldOf("frame").forGetter(FrameEntry::frame),
				Codec.LONG.fieldOf("pos").forGetter(FrameEntry::pos),
				UUIDUtil.CODEC.fieldOf("owner").forGetter(FrameEntry::owner)
		).apply(i, FrameEntry::new));
	}

	public static final Codec<DishIndex> CODEC = RecordCodecBuilder.create(i -> i.group(
			BlockEntry.CODEC.listOf().optionalFieldOf("blocks", List.of()).forGetter(DishIndex::blockList),
			FrameEntry.CODEC.listOf().optionalFieldOf("frames", List.of()).forGetter(DishIndex::frameList)
	).apply(i, DishIndex::new));

	public static final SavedDataType<DishIndex> TYPE =
			new SavedDataType<>(VillageEats.id("dishes"), DishIndex::new, CODEC, null);

	private final Long2ObjectOpenHashMap<UUID> blocks = new Long2ObjectOpenHashMap<>();
	private final Map<UUID, FrameEntry> frames = new HashMap<>();

	public DishIndex() {}

	private DishIndex(List<BlockEntry> b, List<FrameEntry> f) {
		for (BlockEntry e : b) blocks.put(e.pos(), e.owner());
		for (FrameEntry e : f) frames.put(e.frame(), e);
	}

	public static DishIndex get(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	private List<BlockEntry> blockList() {
		List<BlockEntry> l = new ArrayList<>(blocks.size());
		blocks.long2ObjectEntrySet().forEach(e -> l.add(new BlockEntry(e.getLongKey(), e.getValue())));
		return l;
	}

	private List<FrameEntry> frameList() {
		return new ArrayList<>(frames.values());
	}

	public boolean isEmpty() {
		return blocks.isEmpty() && frames.isEmpty();
	}

	public void putBlock(BlockPos pos, UUID owner) {
		blocks.put(pos.asLong(), owner);
		setDirty();
	}

	public boolean containsBlock(BlockPos pos) {
		return blocks.containsKey(pos.asLong());
	}

	public void removeBlock(BlockPos pos) {
		if (blocks.remove(pos.asLong()) != null) setDirty();
	}

	public void putFrame(UUID frame, BlockPos pos, UUID owner) {
		frames.put(frame, new FrameEntry(frame, pos.asLong(), owner));
		setDirty();
	}

	public void removeFrame(UUID frame) {
		if (frames.remove(frame) != null) setDirty();
	}

	public void updateFramePos(UUID frame, BlockPos pos) {
		FrameEntry e = frames.get(frame);
		if (e != null && e.pos() != pos.asLong()) {
			frames.put(frame, new FrameEntry(frame, pos.asLong(), e.owner()));
			setDirty();
		}
	}

	/** Snapshot of all dishes (safe to modify the index while iterating it). */
	public List<Dish> snapshot() {
		List<Dish> out = new ArrayList<>(blocks.size() + frames.size());
		blocks.long2ObjectEntrySet().forEach(e -> out.add(new Dish(false, BlockPos.of(e.getLongKey()), null, e.getValue())));
		for (FrameEntry e : frames.values()) out.add(new Dish(true, BlockPos.of(e.pos()), e.frame(), e.owner()));
		return out;
	}
}
