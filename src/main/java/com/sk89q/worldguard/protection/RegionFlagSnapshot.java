package com.sk89q.worldguard.protection;

import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.RegionGroup;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

final class RegionFlagSnapshot {
    static final Object DYNAMIC = new Object();
    private static final Object ABSENT = new Object();
    public final long flagsRevision;
    public final long structureRevision;
    public final boolean unknownRegions;
    private static final Value SUBJECT_DEPENDENT = new Value();
    private final IdentityHashMap<Flag<?>, Value> values = new IdentityHashMap<>(4);

    private static final class Value {
        private volatile Object state;
    }

    RegionFlagSnapshot(List<ProtectedRegion> regions, ProtectedRegion global, long flagsRevision,
                       long structureRevision) {
        this.flagsRevision = flagsRevision;
        this.structureRevision = structureRevision;
        Set<ProtectedRegion> visited = null;
        boolean unknown = false;
        for (int i = 0; i <= regions.size(); i++) {
            ProtectedRegion region = i == regions.size() ? global : regions.get(i);
            if (region == null) continue;
            if (visited == null && region.getParent() != null) {
                visited = Collections.newSetFromMap(new IdentityHashMap<>(4));
            }
            while (region != null && (visited == null || visited.add(region))) {
                unknown |= collect(region);
                if (visited == null) break;
                region = region.getParent();
            }
        }
        unknownRegions = unknown;
    }

    private boolean collect(ProtectedRegion region) {
        Class<?> type = region.getClass();
        if (type != ProtectedCuboidRegion.class && type != ProtectedPolygonalRegion.class
                && type != GlobalProtectedRegion.class) return true;
        if (!region.getFlags().isEmpty()) {
            region.getFlags().forEach((flag, value) -> {
                var groupFlag = flag.getRegionGroupFlag();
                if (groupFlag != null) {
                    RegionGroup group = region.getFlag(groupFlag);
                    if ((group == null ? groupFlag.getDefault() : group) != RegionGroup.ALL) {
                        values.put(flag, SUBJECT_DEPENDENT);
                        return;
                    }
                }
                values.computeIfAbsent(flag, ignored -> new Value());
            });
        }
        return false;
    }

    boolean contains(Flag<?> flag) {
        return values.containsKey(flag);
    }

    boolean dynamic(Flag<?> flag) {
        return values.get(flag) == SUBJECT_DEPENDENT;
    }

    Object state(StateFlag flag, FlagValueCalculator calculator) {
        if (unknownRegions || flag == Flags.PASSTHROUGH) return DYNAMIC;
        Value slot = values.get(flag);
        if (slot == null) return flag.getDefault();
        if (slot == SUBJECT_DEPENDENT) return DYNAMIC;
        Object value = slot.state;
        if (value == null) {
            Object computed = calculator.queryValue(null, flag);
            slot.state = value = computed == null ? ABSENT : computed;
        }
        return value == ABSENT ? null : value;
    }
}
