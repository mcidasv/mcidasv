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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.plugins.tiff.BaselineTIFFTagSet;
import javax.imageio.plugins.tiff.GeoTIFFTagSet;
import javax.imageio.plugins.tiff.TIFFDirectory;
import javax.imageio.stream.ImageInputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests for {@link GeoTiffWriter}: files are written, read back with Java's
 * own TIFF reader, and their tags and pixels compared with what went in.
 *
 * <p>This shows the files hold what was intended. That other programs (GDAL,
 * QGIS, Google Earth) place them correctly was checked by hand; see
 * McIDAS-V Inquiry 1806.
 */
class GeoTiffWriterTest {

    /** Same as in {@link GeoTiffWriter}: marks the TIFF plugin that comes with Java. */
    private static final String JAVA_TIFF_METADATA_FORMAT = "javax_imageio_tiff_image_1.0";

    /** Largest difference allowed between a longitude or latitude written and read. */
    private static final double EXACT = 1.0e-12;

    @TempDir
    Path folder;

    /** What was read back from a file. */
    private static final class ReadBack {
        BufferedImage image;
        TIFFDirectory tags;
    }

    private static ReadBack read(File file) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("tiff");
        while (readers.hasNext()) {
            ImageReader reader = readers.next();
            boolean javaReader = JAVA_TIFF_METADATA_FORMAT.equals(
                reader.getOriginatingProvider().getNativeImageMetadataFormatName());
            if (!javaReader) {
                reader.dispose();
                continue;
            }
            try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
                reader.setInput(in);
                ReadBack result = new ReadBack();
                result.image = reader.read(0);
                result.tags = TIFFDirectory.createFromMetadata(reader.getImageMetadata(0));
                return result;
            } finally {
                reader.dispose();
            }
        }
        throw new IOException("Java's TIFF image reader is not available");
    }

    /**
     * An image with a different color in every pixel, so a pixel that ends
     * up in the wrong place, or with its channels swapped, is noticed.
     *
     * @param transparentColumns This many columns at the left are fully
     * transparent.
     */
    private static BufferedImage patternImage(int width, int height, int type, int transparentColumns) {
        BufferedImage image = new BufferedImage(width, height, type);
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                int alpha = (column < transparentColumns) ? 0 : 255;
                int red = column % 256;
                int green = row % 256;
                int blue = (column / 256) * 16 + (row / 256);
                image.setRGB(column, row, (alpha << 24) | (red << 16) | (green << 8) | blue);
            }
        }
        return image;
    }

    @Test
    void tagsPlaceTheUpperLeftCornerAndGiveThePixelSize() throws IOException {
        // 40 x 20 pixels covering 10 degrees of longitude and 4 of latitude
        BufferedImage image = patternImage(40, 20, BufferedImage.TYPE_INT_RGB, 0);
        File file = folder.resolve("tags.tif").toFile();

        GeoTiffWriter.write(new LatLonImage(image, -100.0, -90.0, 30.0, 34.0, true), file);
        TIFFDirectory tags = read(file).tags;

        // pixel size: 10 / 40 degrees of longitude, 4 / 20 of latitude, no height
        assertArrayEquals(new double[] { 0.25, 0.2, 0.0 },
            tags.getTIFFField(GeoTIFFTagSet.TAG_MODEL_PIXEL_SCALE).getAsDoubles(), EXACT);
        // image point (0, 0, 0) is at longitude -100, latitude 34, height 0
        assertArrayEquals(new double[] { 0.0, 0.0, 0.0, -100.0, 34.0, 0.0 },
            tags.getTIFFField(GeoTIFFTagSet.TAG_MODEL_TIE_POINT).getAsDoubles(), EXACT);
    }

    @Test
    void keysSayWgs84LatitudeLongitudeInDegrees() throws IOException {
        BufferedImage image = patternImage(8, 8, BufferedImage.TYPE_INT_RGB, 0);
        File file = folder.resolve("keys.tif").toFile();

        GeoTiffWriter.write(new LatLonImage(image, 0.0, 8.0, 0.0, 8.0, false), file);
        TIFFDirectory tags = read(file).tags;

        // four numbers per line: the header (version 1, revision 1.0, five
        // keys), then each key as id, location, count, value
        int[] expected = {
            1, 1, 0, 5,
            1024, 0, 1, 2,          // model type: geographic
            1025, 0, 1, 1,          // raster type: pixel is area
            2048, 0, 1, 4326,       // geographic type: EPSG 4326, WGS 84
            2049, 34737, 7, 0,      // citation: 7 characters at offset 0 of the text tag
            2054, 0, 1, 9102,       // angular unit: degree
        };
        assertArrayEquals(expected,
            tags.getTIFFField(GeoTIFFTagSet.TAG_GEO_KEY_DIRECTORY).getAsInts());
        assertEquals("WGS 84|",
            tags.getTIFFField(GeoTIFFTagSet.TAG_GEO_ASCII_PARAMS).getAsString(0));
        assertEquals("McIDAS-V",
            tags.getTIFFField(BaselineTIFFTagSet.TAG_SOFTWARE).getAsString(0));
    }

    @Test
    void opaquePixelsComeBackUnchanged() throws IOException {
        // larger than one 256 pixel tile in both directions, and not a
        // multiple of the tile size, so partly filled edge tiles are covered
        BufferedImage image = patternImage(300, 270, BufferedImage.TYPE_INT_RGB, 0);
        File file = folder.resolve("rgb.tif").toFile();

        GeoTiffWriter.write(new LatLonImage(image, -10.0, 20.0, 40.0, 67.0, true), file);
        BufferedImage back = read(file).image;

        assertEquals(300, back.getWidth());
        assertEquals(270, back.getHeight());
        assertFalse(back.getColorModel().hasAlpha());
        assertSamePixels(image, back);
    }

    @Test
    void transparentPixelsStayTransparent() throws IOException {
        BufferedImage image = patternImage(300, 270, BufferedImage.TYPE_INT_ARGB, 37);
        File file = folder.resolve("rgba.tif").toFile();

        GeoTiffWriter.write(new LatLonImage(image, -10.0, 20.0, 40.0, 67.0, true), file);
        BufferedImage back = read(file).image;

        assertTrue(back.getColorModel().hasAlpha());
        assertSamePixels(image, back);
    }

    @Test
    void otherImageLayoutsAreConverted() throws IOException {
        // an indexed color image, as a GIF would give: not a layout the
        // writer passes straight on
        BufferedImage image = new BufferedImage(20, 10, BufferedImage.TYPE_BYTE_INDEXED);
        image.setRGB(3, 4, 0xffff0000);
        File file = folder.resolve("indexed.tif").toFile();

        GeoTiffWriter.write(new LatLonImage(image, 0.0, 2.0, 0.0, 1.0, false), file);
        BufferedImage back = read(file).image;

        assertEquals(0xffff0000, back.getRGB(3, 4));
        assertEquals(image.getRGB(0, 0), back.getRGB(0, 0));
    }

    @Test
    void replacesALongerFileOfTheSameName() throws IOException {
        File file = folder.resolve("twice.tif").toFile();
        BufferedImage large = patternImage(300, 270, BufferedImage.TYPE_INT_RGB, 0);
        BufferedImage small = patternImage(10, 10, BufferedImage.TYPE_INT_RGB, 0);

        GeoTiffWriter.write(new LatLonImage(large, 0.0, 30.0, 0.0, 27.0, true), file);
        long largeLength = file.length();
        GeoTiffWriter.write(new LatLonImage(small, 0.0, 1.0, 0.0, 1.0, true), file);

        assertTrue(file.length() < largeLength,
            "the second, smaller image left " + file.length() + " bytes; the first was " + largeLength);
        assertSamePixels(small, read(file).image);
    }

    private static void assertSamePixels(BufferedImage expected, BufferedImage actual) {
        assertEquals(expected.getWidth(), actual.getWidth(), "width");
        assertEquals(expected.getHeight(), actual.getHeight(), "height");
        for (int row = 0; row < expected.getHeight(); row++) {
            for (int column = 0; column < expected.getWidth(); column++) {
                int want = expected.getRGB(column, row);
                int got = actual.getRGB(column, row);
                // the color of a fully transparent pixel does not matter
                boolean bothTransparent = ((want >>> 24) == 0) && ((got >>> 24) == 0);
                if (!bothTransparent && (want != got)) {
                    assertEquals(Integer.toHexString(want), Integer.toHexString(got),
                        "pixel at column " + column + ", row " + row);
                }
            }
        }
    }
}
