/*
 * Copyright 2025 patryk3211
 * Modified 2026 by chaevsfe for the unofficial Fabric / Create Fly 26.2 port.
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
package org.patryk3211.powergrid.circuits.circuitboard;

import com.zurrtum.create.catnip.theme.Color;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.circuits.components.ComponentRegistry;
import org.patryk3211.powergrid.circuits.schematic.CircuitSchematic;
import org.patryk3211.powergrid.collections.ModdedBlocks;
import org.patryk3211.powergrid.collections.ModdedItems;
import org.patryk3211.powergrid.utility.ClientSideAccess;
import org.patryk3211.powergrid.utility.Lang;

import java.util.HashMap;
import java.util.List;
import java.util.function.Consumer;

public class IncompleteCircuitItem extends Item {
    public IncompleteCircuitItem(Properties settings) {
        super(settings.stacksTo(1));
    }

    private static CompoundTag makeAssemblyTag(HolderLookup.Provider registries, CompoundTag schematicTag) {
        var schematic = CircuitSchematic.fromNbt(registries, schematicTag);
        var componentAmounts = new HashMap<org.patryk3211.powergrid.circuits.components.Component, Integer>();
        int componentCount = 0;
        for(var placed : schematic.components()) {
            componentAmounts.compute(placed.component, (key, current) -> current == null ? 1 : current + 1);
            ++componentCount;
        }
        var componentTag = new CompoundTag();
        componentAmounts.forEach((component, count) -> {
            var id = ComponentRegistry.getId(component);
            componentTag.putInt(id.toString(), count);
        });

        var assemblyTag = new CompoundTag();
        assemblyTag.put("Missing", componentTag);
        assemblyTag.putInt("Inserted", 0);
        assemblyTag.putInt("Total", componentCount);
        return assemblyTag;
    }

    private static boolean insertComponent(Level level, CompoundTag assemblyTag, ItemStack component) {
        var missingComponents = assemblyTag.getCompoundOrEmpty("Missing");
        for(var key : List.copyOf(missingComponents.keySet())) {
            var id = Identifier.tryParse(key);
            if(id == null)
                continue;
            var current = ComponentRegistry.remapId(id).toString();
            if(current.equals(key))
                continue;
            missingComponents.putInt(current, missingComponents.getIntOr(current, 0) + missingComponents.getIntOr(key, 0));
            missingComponents.remove(key);
        }
        var location = ComponentRegistry.getComponentId(level, component);
        if(location == null)
            return false;
        var componentId = location.toString();
        if(!missingComponents.contains(componentId))
            return false;
        int missingAmount = missingComponents.getIntOr(componentId, 0);
        if(--missingAmount <= 0) {
            missingComponents.remove(componentId);
        } else {
            missingComponents.putInt(componentId, missingAmount);
        }
        assemblyTag.putInt("Inserted", assemblyTag.getIntOr("Inserted", 0) + 1);
        return true;
    }

    @Nullable
    public static ItemStack insert(Level level, ItemStack circuit, ItemStack component) {
        if(!circuit.is(ModdedItems.INCOMPLETE_CIRCUIT.get()) || !circuit.has(DataComponents.CUSTOM_DATA))
            return null;
        var tag = circuit.get(DataComponents.CUSTOM_DATA).copyTag();
        if(!tag.contains("Assembly")) {
            tag.put("Assembly", makeAssemblyTag(level.registryAccess(), tag.getCompoundOrEmpty("Schematic")));
        }
        if(!insertComponent(level, tag.getCompoundOrEmpty("Assembly"), component))
            return null;
        var missing = tag.getCompoundOrEmpty("Assembly").getCompoundOrEmpty("Missing");
        ItemStack newStack;
        if(missing.isEmpty()) {
            tag.remove("Assembly");
            newStack = new ItemStack(ModdedBlocks.CIRCUIT_BOARD);
        } else {
            newStack = new ItemStack(ModdedItems.INCOMPLETE_CIRCUIT.get());
        }
        newStack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return newStack;
    }

    public static float getProgress(ItemStack stack) {
        if(!stack.has(DataComponents.CUSTOM_DATA))
            return 0;
        var data = stack.get(DataComponents.CUSTOM_DATA).copyTag();
        if(!data.contains("Assembly"))
            return 0;
        var assemblyTag = data.getCompoundOrEmpty("Assembly");
        return (float) assemblyTag.getIntOr("Inserted", 0) / assemblyTag.getIntOr("Total", 1);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13 * getProgress(stack));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return Color.mixColors(0xFFFFC074, 0xFF46FFE0, getProgress(stack));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag tooltipFlag) {
        if(!stack.has(DataComponents.CUSTOM_DATA))
            return;
        var data = stack.get(DataComponents.CUSTOM_DATA).copyTag();
        CompoundTag assemblyTag;
        if(!data.contains("Assembly")) {
            if(!data.contains("Schematic"))
                return;
            var level = ClientSideAccess.world();
            if (level == null) return;
            assemblyTag = makeAssemblyTag(level.registryAccess(), data.getCompoundOrEmpty("Schematic"));
        } else {
            assemblyTag = data.getCompoundOrEmpty("Assembly");
        }
        tooltip.accept(Component.empty());
        tooltip.accept(Lang.translate("tooltip.circuit_assembly")
                .style(ChatFormatting.GRAY)
                .component());

        var inserted = assemblyTag.getIntOr("Inserted", 0);
        var total = assemblyTag.getIntOr("Total", 0);
        tooltip.accept(Lang.translate("tooltip.circuit_assembly.progress")
                .add(Component.literal(String.format(": %d/%d", inserted, total)))
                .style(ChatFormatting.DARK_GRAY)
                .component());
        var missing = assemblyTag.getCompoundOrEmpty("Missing");
        int index = 0;
        for(var componentId : missing.keySet()) {
            var component = ComponentRegistry.get(Identifier.parse(componentId));
            var item = ComponentRegistry.getItem(component);
            var key = item.getDescriptionId();
            var line = switch(index) {
                case 0 -> Lang.translate("tooltip.circuit_assembly.insert")
                        .add(Component.literal(" "))
                        .add(Component.translatable(key))
                        .style(ChatFormatting.AQUA)
                        .component();
                case 1 -> Lang.text("-> ")
                        .add(Lang.translate("tooltip.circuit_assembly.insert"))
                        .add(Component.literal(" "))
                        .add(Component.translatable(key))
                        .style(ChatFormatting.DARK_AQUA)
                        .component();
                default -> throw new IllegalStateException();
            };
            tooltip.accept(line);
            if(++index >= 2)
                break;
        }
    }
}
