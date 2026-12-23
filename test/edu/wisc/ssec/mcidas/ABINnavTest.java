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

package edu.wisc.ssec.mcidas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

import visad.VisADException;
import visad.data.mcidas.AREACoordinateSystem;

/**
 * Tests for the McIDAS-V change to the {@link ABINnav} override (Inquiry
 * 2921): two ABI navigations are equal only if their navigation parameters
 * match.
 *
 * <p>Why it matters: VisAD does not reproject an image when the coordinate
 * system of the data equals the one the display is in. The ADDE servers
 * start the image lines and elements of every mesoscale sector at 1 1
 * wherever the sector is, and put its position in the navigation offsets.
 * While the comparison ignored those offsets, a sector that had moved since
 * a bundle was saved compared equal to the sector in the saved display, and
 * its image was drawn at the old location.
 */
class ABINnavTest {

    /**
     * Radians of scan angle from one line or element to the next for a
     * 2 km ABI band, in the units of the navigation block (1.0e-8 radian).
     */
    private static final int SCAN_STEP = 5600;

    /** Sub-satellite longitude of GOES-East, in tenths of a degree. */
    private static final int GOES_EAST = -750;

    /** Image lines and elements (0.5 km) per line and element of a 2 km band. */
    private static final int BASE_RESOLUTION = 4;

    /** Lines and elements in a mesoscale sector of a 2 km band. */
    private static final int SECTOR_SIZE = 500;

    /**
     * Line and column offsets (scan angle of the first line and element, in
     * 1.0e-8 radian) that center a sector near 31.5 N, 99.2 W.
     */
    private static final int TEXAS_LINE_OFFSET = 10283400;
    private static final int TEXAS_COLUMN_OFFSET = -7367500;

    /** The same for a sector centered near 36.1 N, 78.4 W. */
    private static final int CAROLINA_LINE_OFFSET = 11462600;
    private static final int CAROLINA_COLUMN_OFFSET = -2222500;

    /**
     * Navigation block in the order {@link ABINnav} reads it: type, line
     * offset, column offset, line factor, column factor, sub-satellite
     * longitude, base resolution. The line factor is negative because scan
     * angle decreases from the top line down.
     */
    private static int[] navigationBlock(int lineOffset, int columnOffset) {
        return new int[] {
            AREAnav.ABIN, lineOffset, columnOffset, -SCAN_STEP, SCAN_STEP,
            GOES_EAST, BASE_RESOLUTION
        };
    }

    /**
     * The directory words {@link AREACoordinateSystem} reads. They are the
     * same for every position of the sector, which is what let two
     * positions pass for one.
     */
    private static int[] directoryBlock() {
        int directoryWords = 64;
        int[] directory = new int[directoryWords];
        directory[5] = 1;                   // image line of the first line
        directory[6] = 1;                   // image element of the first element
        directory[8] = SECTOR_SIZE;         // number of lines
        directory[9] = SECTOR_SIZE;         // number of elements
        directory[11] = BASE_RESOLUTION;    // line resolution
        directory[12] = BASE_RESOLUTION;    // element resolution
        return directory;
    }

    /** A navigation set up the way {@link AREACoordinateSystem} sets one up. */
    private static ABINnav sectorNavigation(int[] navigationBlock) {
        ABINnav navigation = new ABINnav(navigationBlock);
        navigation.setImageStart(1, 1);
        navigation.setRes(BASE_RESOLUTION, BASE_RESOLUTION);
        navigation.setStart(0, 0);
        navigation.setMag(1, 1);
        return navigation;
    }

    private static ABINnav texas() {
        return sectorNavigation(navigationBlock(TEXAS_LINE_OFFSET, TEXAS_COLUMN_OFFSET));
    }

    private static ABINnav carolina() {
        return sectorNavigation(navigationBlock(CAROLINA_LINE_OFFSET, CAROLINA_COLUMN_OFFSET));
    }

    /** Latitude and longitude of the middle of a sector, in degrees. */
    private static double[] centerOf(AREACoordinateSystem sector) throws VisADException {
        // coordinates are element, line; the middle is the same counted
        // from the top or the bottom line
        double middle = SECTOR_SIZE / 2.0;
        double[][] latLon = sector.toReference(new double[][] { { middle }, { middle } });
        return new double[] { latLon[0][0], latLon[1][0] };
    }

    @Test
    void theTwoTestSectorsAreInDifferentPlaces() throws VisADException {
        double[] texasCenter = centerOf(new AREACoordinateSystem(directoryBlock(),
            navigationBlock(TEXAS_LINE_OFFSET, TEXAS_COLUMN_OFFSET)));
        double[] carolinaCenter = centerOf(new AREACoordinateSystem(directoryBlock(),
            navigationBlock(CAROLINA_LINE_OFFSET, CAROLINA_COLUMN_OFFSET)));

        double tolerance = 0.1;     // degrees
        assertEquals(31.5, texasCenter[0], tolerance);
        assertEquals(-99.2, texasCenter[1], tolerance);
        assertEquals(36.1, carolinaCenter[0], tolerance);
        assertEquals(-78.4, carolinaCenter[1], tolerance);
    }

    @Test
    void sectorThatHasMovedIsADifferentNavigation() {
        assertNotEquals(texas(), carolina());
    }

    /** The comparison VisAD makes when it decides whether to reproject. */
    @Test
    void sectorThatHasMovedIsADifferentCoordinateSystem() throws VisADException {
        AREACoordinateSystem saved = new AREACoordinateSystem(directoryBlock(),
            navigationBlock(TEXAS_LINE_OFFSET, TEXAS_COLUMN_OFFSET));
        AREACoordinateSystem moved = new AREACoordinateSystem(directoryBlock(),
            navigationBlock(CAROLINA_LINE_OFFSET, CAROLINA_COLUMN_OFFSET));

        assertNotEquals(saved, moved);
    }

    @Test
    void sectorThatHasNotMovedIsTheSameNavigation() throws VisADException {
        assertEquals(texas(), texas());
        assertEquals(texas().hashCode(), texas().hashCode());

        // and so VisAD still skips the reprojection it does not need
        AREACoordinateSystem saved = new AREACoordinateSystem(directoryBlock(),
            navigationBlock(TEXAS_LINE_OFFSET, TEXAS_COLUMN_OFFSET));
        AREACoordinateSystem loadedAgain = new AREACoordinateSystem(directoryBlock(),
            navigationBlock(TEXAS_LINE_OFFSET, TEXAS_COLUMN_OFFSET));
        assertEquals(saved, loadedAgain);
    }

    @Test
    void everyNavigationParameterIsCompared() {
        int[] original = navigationBlock(TEXAS_LINE_OFFSET, TEXAS_COLUMN_OFFSET);
        // word 0 is the navigation type; words 1 to 6 are the parameters
        for (int word = 1; word < original.length; word++) {
            int[] changed = original.clone();
            changed[word] += 1;
            assertNotEquals(sectorNavigation(original), sectorNavigation(changed),
                "navigation word " + word + " is not compared");
        }
    }

    @Test
    void imageGeometryIsStillCompared() {
        ABINnav halfResolution = texas();
        halfResolution.setRes(2 * BASE_RESOLUTION, 2 * BASE_RESOLUTION);

        assertNotEquals(texas(), halfResolution);
    }
}
