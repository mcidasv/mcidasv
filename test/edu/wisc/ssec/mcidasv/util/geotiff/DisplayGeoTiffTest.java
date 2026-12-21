/*
 * This file is part of McIDAS-V
 *
 * Copyright 2007-2026
 * Space Science and Engineering Center (SSEC)
 * University of Wisconsin - Madison
 * 1225 W. Dayton Street, Madison, WI 53706, USA
 * https://www.ssec.wisc.edu/mcidas/
 * 
 * All Rights Reserved
 * 
 * McIDAS-V is built on Unidata's IDV and SSEC's VisAD libraries, and
 * some McIDAS-V source code is based on IDV and VisAD source code.  
 * 
 * McIDAS-V is free software; you can redistribute it and/or modify
 * it under the terms of the GNU Lesser Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 * 
 * McIDAS-V is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser Public License for more details.
 * 
 * You should have received a copy of the GNU Lesser Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/.
 */

package edu.wisc.ssec.mcidasv.util.geotiff;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Rectangle2D;

import org.junit.jupiter.api.Test;

/**
 * Tests for the arithmetic in {@link DisplayGeoTiff}. The parts of that
 * class that read a live display need a window and a graphics card, and were
 * checked by hand; see McIDAS-V Inquiry 1806.
 *
 * <p>The matrices here take display coordinates (x, y, z) to clip
 * coordinates, in which the canvas runs from -1 (left, bottom) to +1 (right,
 * top). They are written row after row, four numbers per row. The map sheet
 * is at display z = -1.
 */
class DisplayGeoTiffTest {

    private static final double EXACT = 1.0e-12;

    /** Positions on the canvas: fraction across from the left edge, and down from the top edge. */
    private static final double LEFT = 0.0;
    private static final double RIGHT = 1.0;
    private static final double TOP = 0.0;
    private static final double BOTTOM = 1.0;
    private static final double MIDDLE = 0.5;

    @Test
    void plainViewShowsTheSquareFromMinusOneToOne() {
        // clip x = x, clip y = y: the canvas shows display x and y from -1 to 1
        double[] plain = {
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, 1, 0,
            0, 0, 0, 1,
        };

        // display y is up, and "down" on the canvas is the other way
        assertArrayEquals(new double[] { -1.0, 1.0 }, DisplayGeoTiff.mapSheetPointAt(plain, LEFT, TOP), EXACT);
        assertArrayEquals(new double[] { 1.0, -1.0 }, DisplayGeoTiff.mapSheetPointAt(plain, RIGHT, BOTTOM), EXACT);
        assertArrayEquals(new double[] { 0.0, 0.0 }, DisplayGeoTiff.mapSheetPointAt(plain, MIDDLE, MIDDLE), EXACT);
    }

    @Test
    void zoomAndPanAreUndone() {
        // zoomed in 4 times and moved: clip x = 4 x + 0.5, clip y = 4 y - 1
        double[] zoomed = {
            4, 0, 0, 0.5,
            0, 4, 0, -1,
            0, 0, 4, 0,
            0, 0, 0, 1,
        };

        // right edge: 1 = 4 x + 0.5, so x = 0.125; top edge: 1 = 4 y - 1, so y = 0.5
        assertArrayEquals(new double[] { 0.125, 0.5 }, DisplayGeoTiff.mapSheetPointAt(zoomed, RIGHT, TOP), EXACT);
    }

    @Test
    void turnedViewGivesTurnedCorners() {
        // turned a quarter turn in the plane of the map: clip x = -y, clip y = x
        double[] turned = {
            0, -1, 0, 0,
            1, 0, 0, 0,
            0, 0, 1, 0,
            0, 0, 0, 1,
        };

        // right edge, half way down: clip (1, 0), so y = -1 and x = 0
        assertArrayEquals(new double[] { 0.0, -1.0 }, DisplayGeoTiff.mapSheetPointAt(turned, RIGHT, MIDDLE), EXACT);
    }

    @Test
    void depthRowOfTheMatrixDoesNotMatter() {
        // The third row only says how far away things are. Java 3D's can be
        // all but zero when the display is zoomed far out, which made
        // inverting the whole matrix fail.
        double[] flatDepth = {
            0.16, 0, 0, 0,
            0, 0.16, 0, 0,
            0, 0, 0, 0,
            0, 0, 0, 1,
        };

        // right edge: 1 = 0.16 x, so x = 6.25
        assertArrayEquals(new double[] { 6.25, -6.25 }, DisplayGeoTiff.mapSheetPointAt(flatDepth, RIGHT, BOTTOM), EXACT);
    }

    @Test
    void perspectiveViewFromTheTopIsStillFlat() {
        // W = 1 - 0.25 z: things lower down (further from the eye) are
        // divided by more, and look smaller. On the map sheet, z = -1, W is
        // 1.25 everywhere, so clip x = x / 1.25.
        double[] fromTheTop = {
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, 1, 0,
            0, 0, -0.25, 1,
        };
        double[] upperLeft = DisplayGeoTiff.mapSheetPointAt(fromTheTop, LEFT, TOP);
        double[] upperRight = DisplayGeoTiff.mapSheetPointAt(fromTheTop, RIGHT, TOP);
        double[] lowerLeft = DisplayGeoTiff.mapSheetPointAt(fromTheTop, LEFT, BOTTOM);
        double[] lowerRight = DisplayGeoTiff.mapSheetPointAt(fromTheTop, RIGHT, BOTTOM);

        assertArrayEquals(new double[] { 1.25, 1.25 }, upperRight, EXACT);
        assertTrue(DisplayGeoTiff.isWhereCornersPredict(upperLeft, upperRight, lowerLeft, 1.0, 1.0, lowerRight));
    }

    @Test
    void tiltedPerspectiveViewIsNotFlat() {
        // W = 1 + 0.3 y: the top of the map is further away than the bottom,
        // so a pixel near the top covers more of the map
        double[] tilted = {
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, 1, 0,
            0, 0.3, 0, 1,
        };
        double[] upperLeft = DisplayGeoTiff.mapSheetPointAt(tilted, LEFT, TOP);
        double[] upperRight = DisplayGeoTiff.mapSheetPointAt(tilted, RIGHT, TOP);
        double[] lowerLeft = DisplayGeoTiff.mapSheetPointAt(tilted, LEFT, BOTTOM);
        double[] lowerRight = DisplayGeoTiff.mapSheetPointAt(tilted, RIGHT, BOTTOM);

        // top edge: y = 1 + 0.3 y, so y = 1 / 0.7, and x = W = 1 + 0.3 / 0.7
        assertEquals(1.0 / 0.7, upperRight[1], EXACT);
        assertEquals(1.0 + 0.3 / 0.7, upperRight[0], EXACT);
        assertFalse(DisplayGeoTiff.isWhereCornersPredict(upperLeft, upperRight, lowerLeft, 1.0, 1.0, lowerRight));
    }

    @Test
    void sheetSeenEdgeOnHasNoAnswer() {
        // looking along the map sheet: clip y is the height z, and does not
        // depend on where on the sheet a point is
        double[] edgeOn = {
            1, 0, 0, 0,
            0, 0, 1, 0,
            0, 1, 0, 0,
            0, 0, 0, 1,
        };

        assertNull(DisplayGeoTiff.mapSheetPointAt(edgeOn, MIDDLE, MIDDLE));
    }

    @Test
    void cornersPredictPointsOfAnEvenView() {
        double[] upperLeft = { 0.0, 10.0 };
        double[] upperRight = { 20.0, 10.0 };
        double[] lowerLeft = { 0.0, 0.0 };

        // a quarter of the way across and half way down: x = 5, y = 5
        assertTrue(DisplayGeoTiff.isWhereCornersPredict(upperLeft, upperRight, lowerLeft, 0.25, 0.5,
            new double[] { 5.0, 5.0 }));
        // one percent of the width of the view away from there
        assertFalse(DisplayGeoTiff.isWhereCornersPredict(upperLeft, upperRight, lowerLeft, 0.25, 0.5,
            new double[] { 5.2, 5.0 }));
        assertFalse(DisplayGeoTiff.isWhereCornersPredict(upperLeft, upperRight, lowerLeft, 0.25, 0.5,
            new double[] { Double.NaN, 5.0 }));
    }

    @Test
    void scalingAnAreaScalesPositionAndSize() {
        // a canvas at (10, 20) in a panel, 100 x 50, in an image twice as
        // wide and half as high as the panel
        Rectangle2D scaled = DisplayGeoTiff.scale(new Rectangle2D.Double(10.0, 20.0, 100.0, 50.0), 2.0, 0.5);

        assertEquals(20.0, scaled.getX(), EXACT);
        assertEquals(10.0, scaled.getY(), EXACT);
        assertEquals(200.0, scaled.getWidth(), EXACT);
        assertEquals(25.0, scaled.getHeight(), EXACT);
    }
}
