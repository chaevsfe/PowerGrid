/*
 * Copyright 2026 chaevsfe
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.patryk3211.powergrid.electricity.transformer;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class BrokenTransformerLinks extends SavedData {
    private final Set<Side> sides = new HashSet<>();

    private BrokenTransformerLinks() {}

    private BrokenTransformerLinks(CompoundTag tag) {
        for(var side : tag.getList("Sides", Tag.TAG_COMPOUND)) {
            var compound = (CompoundTag) side;
            sides.add(new Side(compound.getUUID("Link"), compound.getBoolean("Secondary")));
        }
    }

    public static BrokenTransformerLinks of(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(BrokenTransformerLinks::new, BrokenTransformerLinks::new, "powergrid_broken_transformer_links");
    }

    public void add(UUID link, boolean secondary) {
        if(sides.add(new Side(link, secondary)))
            setDirty();
    }

    public boolean remove(UUID link, boolean secondary) {
        if(sides.isEmpty() || !sides.remove(new Side(link, secondary)))
            return false;
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        var list = new ListTag();
        for(var side : sides) {
            var compound = new CompoundTag();
            compound.putUUID("Link", side.link);
            compound.putBoolean("Secondary", side.secondary);
            list.add(compound);
        }
        tag.put("Sides", list);
        return tag;
    }

    private record Side(UUID link, boolean secondary) {}
}
