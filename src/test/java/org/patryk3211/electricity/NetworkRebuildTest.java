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
package org.patryk3211.electricity;

import com.sun.management.ThreadMXBean;
import org.ejml.data.DMatrixRMaj;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.patryk3211.powergrid.electricity.sim.ElectricWire;
import org.patryk3211.powergrid.electricity.sim.ElectricalNetwork;
import org.patryk3211.powergrid.electricity.sim.node.FloatingNode;
import org.patryk3211.powergrid.electricity.sim.node.VoltageSourceCoupling;
import org.patryk3211.powergrid.electricity.sim.solver.DynamicallyTypedMatrix;

import java.lang.management.ManagementFactory;
import java.util.Random;

public class NetworkRebuildTest extends TestHelper {
    private static final DynamicallyTypedMatrix.Solver LU = DynamicallyTypedMatrix.Solver.LU;

    private static void assertSame(double expected, double actual, String message) {
        Assertions.assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual), message);
    }

    @Test
    void collectedMatrixMatchesDense() {
        var random = new Random(1225);
        for(int size : new int[] { 1, 3, 6, 7, 8, 20, 60 }) {
            var dense = new DynamicallyTypedMatrix(size, size, LU);
            var collected = DynamicallyTypedMatrix.empty(size, LU);
            for(int round = 0; round < 3; ++round) {
                dense.denseZero();
                collected.beginCollect();
                for(int i = 0; i < size * 6; ++i) {
                    int row = random.nextInt(size);
                    int column = random.nextInt(size);
                    double value = Math.pow(10, random.nextInt(24) - 18) * (random.nextDouble() - 0.5);
                    dense.add(row, column, value);
                    collected.add(row, column, value);
                    if(random.nextInt(4) == 0) {
                        dense.add(row, column, -value);
                        collected.add(row, column, -value);
                    }
                }
                dense.optimize();
                collected.finishCollect();
                Assertions.assertEquals(dense.getState(), collected.getState());

                var sums = collected.rowSquareSums();
                for(int row = 0; row < size; ++row) {
                    double sum = 0;
                    for(int column = 0; column < size; ++column) {
                        var value = dense.get(row, column);
                        assertSame(value, collected.get(row, column), "Matrix entry differs");
                        sum += value * value;
                    }
                    assertSame(sum, sums[row], "Row sum differs");
                }

                var b = new DMatrixRMaj(size, 1);
                for(int i = 0; i < size; ++i) {
                    dense.add(i, i, 10);
                    collected.add(i, i, 10);
                    b.set(i, 0, random.nextDouble());
                }
                var x1 = new DMatrixRMaj(size, 1);
                var x2 = new DMatrixRMaj(size, 1);
                dense.solve(b, x1);
                collected.solve(b, x2);
                for(int i = 0; i < size; ++i)
                    assertSame(x1.get(i, 0), x2.get(i, 0), "Solution differs");
            }
        }
    }

    private static FloatingNode[][] buildRails(ElectricalNetwork network, int machines) {
        var rails = new FloatingNode[2][machines];
        for(int i = 0; i < machines; ++i) {
            for(var rail : rails) {
                rail[i] = new FloatingNode();
                network.addNode(rail[i]);
                if(i > 0)
                    network.addWire(new ElectricWire(0.01f, rail[i - 1], rail[i]));
            }
            network.addWire(new ElectricWire(1000f, rails[0][i], rails[1][i]));
        }
        network.addNode(new VoltageSourceCoupling(rails[0][0], rails[1][0], 0.01f, 120f));
        return rails;
    }

    private static long allocatedByRebuild(int machines) {
        var network = new ElectricalNetwork(true);
        var rails = buildRails(network, machines);
        for(int i = 0; i < 10; ++i)
            network.calculate(1);

        var threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long least = Long.MAX_VALUE;
        for(int i = 0; i < 5; ++i) {
            var node = new FloatingNode();
            long before = threads.getCurrentThreadAllocatedBytes();
            network.addNode(node);
            network.addWire(new ElectricWire(1000f, rails[0][machines / 2], node));
            network.calculate(1);
            least = Math.min(least, threads.getCurrentThreadAllocatedBytes() - before);
        }
        return least;
    }

    @Test
    void rebuildCostFollowsNodeCount() {
        long small = allocatedByRebuild(250);
        long large = allocatedByRebuild(1000);
        Assertions.assertTrue(large < 8 * 1024 * 1024, "Adding a node to a network of 2000 nodes allocated " + large + " bytes");
        Assertions.assertTrue(large < small * 8, "Four times the nodes took " + small + " to " + large + " bytes");
    }
}
