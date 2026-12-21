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

package ucar.unidata.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests for the McIDAS-V changes in the local override of
 * {@link ImageUtils}.
 */
class ImageUtilsTest {

    // ---- McIDAS Inquiry #1806: TIFF files

    @Test
    void tifAndTiffNamesAreGeoTiffFiles() {
        assertTrue(ImageUtils.isGeoTiffFile("map.tif"));
        assertTrue(ImageUtils.isGeoTiffFile("map.tiff"));
        assertTrue(ImageUtils.isGeoTiffFile("MAP.TIF"));
        assertTrue(ImageUtils.isGeoTiffFile("/some/dir/map.Tiff"));
    }

    @Test
    void otherNamesAreNotGeoTiffFiles() {
        assertFalse(ImageUtils.isGeoTiffFile("map.png"));
        assertFalse(ImageUtils.isGeoTiffFile("map.tif.png"));
        assertFalse(ImageUtils.isGeoTiffFile("tif"));
        assertFalse(ImageUtils.isGeoTiffFile(null));
    }

    /**
     * An ordinary (not geographic) TIFF is still written, by Java's own
     * TIFF support. This used to be done by a library that came with
     * GeoTools, which McIDAS-V no longer ships.
     */
    @Test
    void ordinaryTiffIsWrittenAndCanBeReadBack(@TempDir Path directory) throws Exception {
        int width = 40;
        int height = 30;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        // a different, known color in every pixel: red from the column,
        // green from the row
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                image.setRGB(column, row, opaque(column * 6, row * 8, 77));
            }
        }
        File file = directory.resolve("picture.tif").toFile();

        ImageUtils.writeImageToFile(image, file.getPath());

        BufferedImage readBack = ImageIO.read(file);
        assertNotNull(readBack, "Java could not read the TIFF it wrote");
        assertEquals(width, readBack.getWidth());
        assertEquals(height, readBack.getHeight());
        assertEquals(opaque(0, 0, 77), readBack.getRGB(0, 0));
        assertEquals(opaque(39 * 6, 0, 77), readBack.getRGB(39, 0));
        assertEquals(opaque(17 * 6, 29 * 8, 77), readBack.getRGB(17, 29));
    }

    /** An opaque color as {@code BufferedImage.getRGB} gives it: alpha, red, green, blue, one byte each. */
    private static int opaque(int red, int green, int blue) {
        return (0xFF << 24) | (red << 16) | (green << 8) | blue;
    }
}
