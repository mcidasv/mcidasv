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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import visad.VisADException;
import visad.data.mcidas.AREACoordinateSystem;

/**
 * Tests for the McIDAS-V change to the {@link GEOSnav} override (Inquiry
 * 2921): two GEOS navigations are equal only if their navigation parameters
 * match.
 *
 * <p>Why it matters: VisAD does not reproject an image when the coordinate
 * system of the data equals the one the display is in. A Himawari AHI
 * TARGET sector is moved to follow the weather, and its position is in the
 * navigation offsets. While the comparison ignored those offsets, a sector
 * that had moved since a bundle was saved could compare equal to the sector
 * in the saved display, and its image be drawn at the old location.
 */
class GEOSnavTest {

    /**
     * Line and column scaling factor of a 2 km AHI band (LFAC and CFAC,
     * lines per degree of scan angle times 2 to the 16th), in tenths, as
     * the SSEC Himawari server gives it.
     */
    private static final int SCALE_FACTOR_TENTHS = 204662760;

    /** Sub-satellite longitude of Himawari, in tenths of a degree. */
    private static final int HIMAWARI = 1407;

    /** Image lines and elements (0.5 km) per line and element of a 2 km band. */
    private static final int BASE_RESOLUTION = 4;

    /** Value of the last navigation word that selects the AHI half-pixel adjustment. */
    private static final int AHI_PIXEL_OFFSET = 1;

    /** Lines and elements in a target sector of a 2 km band. */
    private static final int SECTOR_SIZE = 500;

    /**
     * Line and column offsets of the Himawari-9 TARGET sector (band 13) as
     * the SSEC server gave them when a test bundle for Inquiry 2921 was
     * saved on 2025-10-23. The offsets are the line and column of the
     * sub-satellite point counted from the first line and element of the
     * sector, in tenths. The bundle recorded the center of the image as
     * 26.8 N, 142.2 E.
     */
    private static final int SAVED_LINE_OFFSET = 16505;
    private static final int SAVED_COLUMN_OFFSET = 1755;

    /**
     * The same sector on 2026-12-23: five lines further south and five
     * elements further west, about 10 km each way.
     */
    private static final int NUDGED_LINE_OFFSET = 16455;
    private static final int NUDGED_COLUMN_OFFSET = 1805;

    /**
     * A made-up position 800 lines further south and 300 elements further
     * west, the kind of move the sector makes to follow a typhoon.
     */
    private static final int FAR_LINE_OFFSET = SAVED_LINE_OFFSET - 8000;
    private static final int FAR_COLUMN_OFFSET = SAVED_COLUMN_OFFSET + 3000;

    /**
     * Navigation block in the order {@link GEOSnav} reads it: type, line
     * offset, column offset, line factor, column factor, sub-satellite
     * longitude, base resolution, pixel offset flag.
     */
    private static int[] navigationBlock(int lineOffset, int columnOffset) {
        return new int[] {
            AREAnav.GEOS, lineOffset, columnOffset, SCALE_FACTOR_TENTHS,
            SCALE_FACTOR_TENTHS, HIMAWARI, BASE_RESOLUTION, AHI_PIXEL_OFFSET
        };
    }

    /**
     * The directory words {@link AREACoordinateSystem} reads. The server
     * gives the same ones for every position of the sector.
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
    private static GEOSnav sectorNavigation(int[] navigationBlock) {
        GEOSnav navigation = new GEOSnav(navigationBlock);
        navigation.setImageStart(1, 1);
        navigation.setRes(BASE_RESOLUTION, BASE_RESOLUTION);
        navigation.setStart(0, 0);
        navigation.setMag(1, 1);
        return navigation;
    }

    private static GEOSnav saved() {
        return sectorNavigation(navigationBlock(SAVED_LINE_OFFSET, SAVED_COLUMN_OFFSET));
    }

    private static GEOSnav nudged() {
        return sectorNavigation(navigationBlock(NUDGED_LINE_OFFSET, NUDGED_COLUMN_OFFSET));
    }

    private static GEOSnav far() {
        return sectorNavigation(navigationBlock(FAR_LINE_OFFSET, FAR_COLUMN_OFFSET));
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
    void theTestSectorsAreWhereTheyShouldBe() throws VisADException {
        double[] savedCenter = centerOf(new AREACoordinateSystem(directoryBlock(),
            navigationBlock(SAVED_LINE_OFFSET, SAVED_COLUMN_OFFSET)));
        double[] nudgedCenter = centerOf(new AREACoordinateSystem(directoryBlock(),
            navigationBlock(NUDGED_LINE_OFFSET, NUDGED_COLUMN_OFFSET)));
        double[] farCenter = centerOf(new AREACoordinateSystem(directoryBlock(),
            navigationBlock(FAR_LINE_OFFSET, FAR_COLUMN_OFFSET)));

        // where the bundle said the image was when it was saved
        double tolerance = 0.1;     // degrees
        assertEquals(26.8, savedCenter[0], tolerance);
        assertEquals(142.2, savedCenter[1], tolerance);

        // five 2 km lines and elements are about a tenth of a degree
        double nudgeSouth = savedCenter[0] - nudgedCenter[0];
        double nudgeWest = savedCenter[1] - nudgedCenter[1];
        assertTrue((nudgeSouth > 0.05) && (nudgeSouth < 0.2), "moved south by " + nudgeSouth);
        assertTrue((nudgeWest > 0.05) && (nudgeWest < 0.2), "moved west by " + nudgeWest);

        // 800 lines are some 1600 km
        double minimumDegreesApart = 10.0;
        assertTrue((savedCenter[0] - farCenter[0]) > minimumDegreesApart,
            "latitudes: " + savedCenter[0] + " and " + farCenter[0]);
    }

    @Test
    void sectorThatHasMovedIsADifferentNavigation() {
        assertNotEquals(saved(), far());
    }

    /** Even the smallest move counts: the image would be drawn 10 km off. */
    @Test
    void sectorFiveLinesAwayIsADifferentNavigation() {
        assertNotEquals(saved(), nudged());
    }

    /** The comparison VisAD makes when it decides whether to reproject. */
    @Test
    void sectorThatHasMovedIsADifferentCoordinateSystem() throws VisADException {
        AREACoordinateSystem saved = new AREACoordinateSystem(directoryBlock(),
            navigationBlock(SAVED_LINE_OFFSET, SAVED_COLUMN_OFFSET));
        AREACoordinateSystem nudged = new AREACoordinateSystem(directoryBlock(),
            navigationBlock(NUDGED_LINE_OFFSET, NUDGED_COLUMN_OFFSET));
        AREACoordinateSystem far = new AREACoordinateSystem(directoryBlock(),
            navigationBlock(FAR_LINE_OFFSET, FAR_COLUMN_OFFSET));

        assertNotEquals(saved, nudged);
        assertNotEquals(saved, far);
    }

    @Test
    void sectorThatHasNotMovedIsTheSameNavigation() throws VisADException {
        assertEquals(saved(), saved());
        assertEquals(saved().hashCode(), saved().hashCode());

        // and so VisAD still skips the reprojection it does not need
        AREACoordinateSystem saved = new AREACoordinateSystem(directoryBlock(),
            navigationBlock(SAVED_LINE_OFFSET, SAVED_COLUMN_OFFSET));
        AREACoordinateSystem loadedAgain = new AREACoordinateSystem(directoryBlock(),
            navigationBlock(SAVED_LINE_OFFSET, SAVED_COLUMN_OFFSET));
        assertEquals(saved, loadedAgain);
    }

    @Test
    void everyNavigationParameterIsCompared() {
        int[] original = navigationBlock(SAVED_LINE_OFFSET, SAVED_COLUMN_OFFSET);
        // word 0 is the navigation type; words 1 to 7 are the parameters
        for (int word = 1; word < original.length; word++) {
            int[] changed = original.clone();
            changed[word] += 1;
            assertNotEquals(sectorNavigation(original), sectorNavigation(changed),
                "navigation word " + word + " is not compared");
        }
    }

    @Test
    void imageGeometryIsStillCompared() {
        GEOSnav halfResolution = saved();
        halfResolution.setRes(2 * BASE_RESOLUTION, 2 * BASE_RESOLUTION);

        assertNotEquals(saved(), halfResolution);
    }

    @Test
    void isNotTheSameAsAnAbiNavigation() {
        // the same numbers read as an ABI navigation are another navigation
        int[] abiBlock = navigationBlock(SAVED_LINE_OFFSET, SAVED_COLUMN_OFFSET);
        abiBlock[0] = AREAnav.ABIN;
        ABINnav abi = new ABINnav(abiBlock);
        abi.setImageStart(1, 1);
        abi.setRes(BASE_RESOLUTION, BASE_RESOLUTION);
        abi.setStart(0, 0);
        abi.setMag(1, 1);

        assertNotEquals(saved(), abi);
        assertNotEquals(abi, saved());
    }
}
