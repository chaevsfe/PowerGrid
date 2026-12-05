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
package org.patryk3211.other;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.patryk3211.powergrid.circuits.components.properties.FloatProperty;

import java.util.Locale;

public class FloatPropertyTests {
    @Test
    public void roundTripUnderCommaLocale() {
        var previous = Locale.getDefault();
        Locale.setDefault(Locale.GERMANY);
        try {
            var property = new FloatProperty("test", "value", 1f, 0f, 1e9f);
            for(float value : new float[] { 0.0015f, 1.5f, 47f, 2200f, 3.3e6f }) {
                var text = property.toString(value);
                Assertions.assertEquals(value, property.parse(text), value * 0.01f, text);
            }
            Assertions.assertEquals(1.5f, property.parse("1,50"), 1e-6f);
        } finally {
            Locale.setDefault(previous);
        }
    }
}
