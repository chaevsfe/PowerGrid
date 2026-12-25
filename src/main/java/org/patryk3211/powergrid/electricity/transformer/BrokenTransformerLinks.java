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

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.patryk3211.powergrid.PowerGrid;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class BrokenTransformerLinks extends SavedData {
    private static final Codec<BrokenTransformerLinks> CODEC = Side.CODEC.listOf().fieldOf("Sides")
            .xmap(BrokenTransformerLinks::new, links -> List.copyOf(links.sides)).codec();
    private static final SavedDataType<BrokenTransformerLinks> TYPE = new SavedDataType<>(
            PowerGrid.asResource("broken_transformer_links"), BrokenTransformerLinks::new, CODEC, null);

    private final Set<Side> sides = new HashSet<>();

    private BrokenTransformerLinks() {}

    private BrokenTransformerLinks(List<Side> sides) {
        this.sides.addAll(sides);
    }

    public static BrokenTransformerLinks of(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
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

    private record Side(UUID link, boolean secondary) {
        private static final Codec<Side> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("Link").forGetter(Side::link),
                Codec.BOOL.fieldOf("Secondary").forGetter(Side::secondary)
        ).apply(instance, Side::new));
    }
}
