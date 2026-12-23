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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Rectangle2D;

import org.junit.jupiter.api.Test;

/**
 * Tests for {@link PlaneScreenNavigation}, with the simplest map projection
 * there is: plane x is the longitude and plane y the latitude.
 */
class PlaneScreenNavigationTest {

    private static final double EXACT = 1.0e-9;

    /** Plane x is longitude, plane y is latitude. */
    private static final PlaneScreenNavigation.PlaneProjection LON_LAT_PLANE =
        new PlaneScreenNavigation.PlaneProjection() {
            @Override public void planeToLatLon(double[] x, double[] y, double[] lat, double[] lon) {
                System.arraycopy(x, 0, lon, 0, x.length);
                System.arraycopy(y, 0, lat, 0, y.length);
            }

            @Override public void latLonToPlane(double[] lat, double[] lon, double[] x, double[] y) {
                System.arraycopy(lon, 0, x, 0, lon.length);
                System.arraycopy(lat, 0, y, 0, lat.length);
            }
        };

    /**
     * An image of 400 x 300 pixels in which the map takes up 200 x 100
     * pixels starting at (50, 20), the rest being a border. The map shows
     * 100 W to 80 W and 30 N to 40 N, north up.
     */
    private static PlaneScreenNavigation mapWithABorder() {
        return new PlaneScreenNavigation(
            new Rectangle2D.Double(50.0, 20.0, 200.0, 100.0),
            new double[] { -100.0, 40.0 },      // upper left: 100 W, 40 N
            new double[] { -80.0, 40.0 },       // upper right: 80 W, 40 N
            new double[] { -100.0, 30.0 },      // lower left: 100 W, 30 N
            LON_LAT_PLANE);
    }

    private static double[] latLonAt(ScreenNavigation navigation, double x, double y) {
        double[] lat = new double[1];
        double[] lon = new double[1];
        navigation.screenToLatLon(new double[] { x }, new double[] { y }, lat, lon);
        return new double[] { lat[0], lon[0] };
    }

    private static double[] screenAt(ScreenNavigation navigation, double lat, double lon) {
        double[] x = new double[1];
        double[] y = new double[1];
        navigation.latLonToScreen(new double[] { lat }, new double[] { lon }, x, y);
        return new double[] { x[0], y[0] };
    }

    @Test
    void cornersAndMiddleOfTheMapArea() {
        PlaneScreenNavigation navigation = mapWithABorder();

        assertEquals(40.0, latLonAt(navigation, 50.0, 20.0)[0], EXACT);
        assertEquals(-100.0, latLonAt(navigation, 50.0, 20.0)[1], EXACT);
        assertEquals(30.0, latLonAt(navigation, 250.0, 120.0)[0], EXACT);
        assertEquals(-80.0, latLonAt(navigation, 250.0, 120.0)[1], EXACT);
        // the middle of the map area: 100 pixels across, 50 down
        assertEquals(35.0, latLonAt(navigation, 150.0, 70.0)[0], EXACT);
        assertEquals(-90.0, latLonAt(navigation, 150.0, 70.0)[1], EXACT);
    }

    @Test
    void placesAreFoundBackInTheImage() {
        PlaneScreenNavigation navigation = mapWithABorder();

        // 10 pixels per degree in both directions
        double[] screen = screenAt(navigation, 38.0, -97.5);
        assertEquals(50.0 + 2.5 * 10.0, screen[0], EXACT);
        assertEquals(20.0 + 2.0 * 10.0, screen[1], EXACT);
    }

    @Test
    void theBorderHasNoLatitudeAndLongitude() {
        PlaneScreenNavigation navigation = mapWithABorder();

        assertTrue(Double.isNaN(latLonAt(navigation, 10.0, 70.0)[0]), "left of the map");
        assertTrue(Double.isNaN(latLonAt(navigation, 150.0, 200.0)[1]), "below the map");
        assertTrue(Double.isNaN(latLonAt(navigation, Double.NaN, 70.0)[0]), "not a position");
    }

    @Test
    void placesOffTheMapAreNotInTheImage() {
        PlaneScreenNavigation navigation = mapWithABorder();

        assertTrue(Double.isNaN(screenAt(navigation, 45.0, -90.0)[0]), "north of the map");
        assertTrue(Double.isNaN(screenAt(navigation, 35.0, -70.0)[1]), "east of the map");
    }

    @Test
    void turnedMapGoesThereAndBack() {
        // a map turned so that "across" runs north-east and "down" south-east
        PlaneScreenNavigation navigation = new PlaneScreenNavigation(
            new Rectangle2D.Double(0.0, 0.0, 100.0, 100.0),
            new double[] { 0.0, 10.0 },
            new double[] { 10.0, 20.0 },
            new double[] { 10.0, 0.0 },
            LON_LAT_PLANE);

        // a quarter of the way across and three quarters down:
        // (0, 10) + 0.25 * (10, 10) + 0.75 * (10, -10) = (10, 5)
        double[] latLon = latLonAt(navigation, 25.0, 75.0);
        assertEquals(5.0, latLon[0], EXACT);
        assertEquals(10.0, latLon[1], EXACT);
        double[] screen = screenAt(navigation, latLon[0], latLon[1]);
        assertEquals(25.0, screen[0], EXACT);
        assertEquals(75.0, screen[1], EXACT);
    }

    @Test
    void cornersOnOneLineAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> new PlaneScreenNavigation(
            new Rectangle2D.Double(0.0, 0.0, 100.0, 100.0),
            new double[] { 0.0, 0.0 },
            new double[] { 10.0, 10.0 },
            new double[] { 20.0, 20.0 },
            LON_LAT_PLANE));
    }

    @Test
    void emptyMapAreaIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new PlaneScreenNavigation(
            new Rectangle2D.Double(0.0, 0.0, 0.0, 100.0),
            new double[] { 0.0, 10.0 },
            new double[] { 10.0, 10.0 },
            new double[] { 0.0, 0.0 },
            LON_LAT_PLANE));
    }
}
