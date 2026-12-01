/*
 * Copyright 2025 patryk3211
 * Modified 2026 by chaevsfe for the unofficial Fabric 1.20.1 port.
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
package org.patryk3211.powergrid.equipment.fabric;

import com.simibubi.create.AllRecipeTypes;
import io.github.fabricators_of_create.porting_lib.transfer.item.ItemStackHandlerContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.Level;

public class ItemBoostUtilsImpl {
    public static Recipe<?> findRecipe(Level level, ItemStack chip, ItemStack toBoost) {
        var inv = new ItemStackHandlerContainer(2);
        inv.setItem(0, toBoost);
        inv.setItem(1, chip);
        var recipes = level.getRecipeManager().getRecipeFor(AllRecipeTypes.DEPLOYING.getType(), inv, level);
        return recipes.orElse(null);
    }
}
