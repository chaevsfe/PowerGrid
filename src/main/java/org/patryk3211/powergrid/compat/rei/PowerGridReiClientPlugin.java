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
package org.patryk3211.powergrid.compat.rei;

import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.gui.drag.DraggableStack;
import me.shedaniel.rei.api.client.gui.drag.DraggableStackVisitor;
import me.shedaniel.rei.api.client.gui.drag.DraggedAcceptorResult;
import me.shedaniel.rei.api.client.gui.drag.DraggingContext;
import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.screen.DisplayBoundsProvider;
import me.shedaniel.rei.api.client.registry.screen.ScreenRegistry;
import me.shedaniel.rei.api.common.entry.type.VanillaEntryTypes;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.patryk3211.powergrid.circuits.components.ComponentRegistry;
import org.patryk3211.powergrid.circuits.editor.CircuitDesignTableEditScreen;

import java.util.stream.Stream;

@Environment(EnvType.CLIENT)
public final class PowerGridReiClientPlugin implements REIClientPlugin {
    @Override
    public void registerScreens(ScreenRegistry registry) {
        registry.registerDecider(new CircuitEditorBounds());
        registry.registerDraggableStackVisitor(new CircuitComponentVisitor());
    }

    private static Rectangle rectangle(Rect2i area) {
        return new Rectangle(area.getX(), area.getY(), area.getWidth(), area.getHeight());
    }

    private static final class CircuitComponentVisitor implements DraggableStackVisitor<CircuitDesignTableEditScreen<?>> {
        @Override
        public <R extends Screen> boolean isHandingScreen(R screen) {
            return screen instanceof CircuitDesignTableEditScreen<?>;
        }

        @Override
        public Stream<BoundsProvider> getDraggableAcceptingBounds(DraggingContext<CircuitDesignTableEditScreen<?>> context, DraggableStack stack) {
            if(component(stack) == null)
                return Stream.empty();
            return Stream.of(BoundsProvider.ofRectangle(rectangle(context.getScreen().ghostTarget())));
        }

        @Override
        public DraggedAcceptorResult acceptDraggedStack(DraggingContext<CircuitDesignTableEditScreen<?>> context, DraggableStack stack) {
            var item = component(stack);
            var position = context.getCurrentPosition();
            if(item == null || position == null || !rectangle(context.getScreen().ghostTarget()).contains(position))
                return DraggedAcceptorResult.PASS;
            context.getScreen().toolSelect(item);
            return DraggedAcceptorResult.ACCEPTED;
        }

        private static Item component(DraggableStack stack) {
            var entry = stack.getStack();
            if(entry.getType() != VanillaEntryTypes.ITEM)
                return null;
            var item = entry.<ItemStack>castValue().getItem();
            return ComponentRegistry.getComponent(item) == null ? null : item;
        }
    }

    private static final class CircuitEditorBounds implements DisplayBoundsProvider<CircuitDesignTableEditScreen<?>> {
        @Override
        public <R extends Screen> boolean isHandingScreen(Class<R> screen) {
            return CircuitDesignTableEditScreen.class.isAssignableFrom(screen);
        }

        @Override
        public Rectangle getScreenBounds(CircuitDesignTableEditScreen<?> screen) {
            Rectangle bounds = rectangle(screen.getWindowArea());
            for(Rect2i area : screen.getExtraAreas())
                bounds = bounds.union(rectangle(area));
            return bounds;
        }
    }
}
