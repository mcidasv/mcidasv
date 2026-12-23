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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

import edu.wisc.ssec.mcidas.AREAnav;
import visad.CoordinateSystem;
import visad.VisADException;
import visad.data.mcidas.AREACoordinateSystem;

/**
 * Tests for {@link LatLonResampler}.
 *
 * <p>The captures used here are {@literal "position coded"}: the red value
 * of a pixel is its column and the green value its row. Whatever pixel of the
 * capture the resampler puts at some latitude and longitude, its color says
 * which pixel it was, and that is compared with where the navigation says
 * that latitude and longitude is in the capture.
 */
class LatLonResamplerTest {

    /** Largest size, in pixels, for which column and row fit in one color byte. */
    private static final int MAX_CODED_SIZE = 256;

    /**
     * Colors are whole numbers, and are blended from neighboring pixels, so
     * a color can be this far (in pixels) from the exact position.
     */
    private static final double COLOR_ROUNDING = 0.51;

    private static BufferedImage positionCoded(int width, int height) {
        assertTrue((width <= MAX_CODED_SIZE) && (height <= MAX_CODED_SIZE));
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                image.setRGB(column, row, (column << 16) | (row << 8));
            }
        }
        return image;
    }

    /**
     * Check every pixel of a resampled image against the navigation.
     *
     * @return Number of pixels that are not transparent.
     */
    private static int assertEveryPixelShowsItsOwnPlace(LatLonImage result, ScreenNavigation navigation,
                                                        int captureWidth, int captureHeight)
    {
        BufferedImage image = result.getImage();
        int filled = 0;
        double[] lat = new double[1];
        double[] lon = new double[1];
        double[] x = new double[1];
        double[] y = new double[1];
        for (int row = 0; row < image.getHeight(); row++) {
            for (int column = 0; column < image.getWidth(); column++) {
                int argb = image.getRGB(column, row);
                if ((argb >>> 24) == 0) {
                    continue;
                }
                filled++;
                lat[0] = result.latitudeOfRow(row);
                lon[0] = result.longitudeOfColumn(column);
                navigation.latLonToScreen(lat, lon, x, y);
                String where = "pixel at column " + column + ", row " + row
                    + " (lat " + lat[0] + ", lon " + lon[0] + ")";
                assertFalse(Double.isNaN(x[0]), where + " is filled, but is not in the capture");
                // Capture pixel c has its center at c + 0.5 and red value c,
                // so the blended red value at position x is x - 0.5 (and
                // stays at the edge pixel's value in the outer half pixel).
                double wantRed = Math.max(0.0, Math.min(captureWidth - 1.0, x[0] - 0.5));
                double wantGreen = Math.max(0.0, Math.min(captureHeight - 1.0, y[0] - 0.5));
                assertEquals(wantRed, (argb >>> 16) & 0xff, COLOR_ROUNDING, where + ", column in capture");
                assertEquals(wantGreen, (argb >>> 8) & 0xff, COLOR_ROUNDING, where + ", row in capture");
            }
        }
        return filled;
    }

    // ---------------------------------------------------------------- navigations

    /** A north-up latitude/longitude grid: the layout that needs no resampling. */
    private static final class GridNavigation implements ScreenNavigation {
        final double west;
        final double north;
        final double degreesPerPixel;
        final int width;
        final int height;

        GridNavigation(double west, double north, double degreesPerPixel, int width, int height) {
            this.west = west;
            this.north = north;
            this.degreesPerPixel = degreesPerPixel;
            this.width = width;
            this.height = height;
        }

        @Override public void screenToLatLon(double[] x, double[] y, double[] lat, double[] lon) {
            for (int i = 0; i < x.length; i++) {
                lon[i] = west + x[i] * degreesPerPixel;
                lat[i] = north - y[i] * degreesPerPixel;
            }
        }

        @Override public void latLonToScreen(double[] lat, double[] lon, double[] x, double[] y) {
            for (int i = 0; i < lat.length; i++) {
                // degrees east of the west edge, going around the globe if needed
                double east = LatLonResampler.to0To360(lon[i] - west);
                x[i] = east / degreesPerPixel;
                y[i] = (north - lat[i]) / degreesPerPixel;
                if ((x[i] > width) || (y[i] < 0.0) || (y[i] > height)) {
                    x[i] = Double.NaN;
                    y[i] = Double.NaN;
                }
            }
        }
    }

    /** A latitude/longitude grid turned about the middle of the image, so north is not up. */
    private static final class TurnedNavigation implements ScreenNavigation {
        final double centerLat;
        final double centerLon;
        final double degreesPerPixel;
        final double cos;
        final double sin;
        final int width;
        final int height;

        TurnedNavigation(double centerLat, double centerLon, double degreesPerPixel,
                         double turnDegrees, int width, int height)
        {
            this.centerLat = centerLat;
            this.centerLon = centerLon;
            this.degreesPerPixel = degreesPerPixel;
            this.cos = Math.cos(Math.toRadians(turnDegrees));
            this.sin = Math.sin(Math.toRadians(turnDegrees));
            this.width = width;
            this.height = height;
        }

        @Override public void screenToLatLon(double[] x, double[] y, double[] lat, double[] lon) {
            for (int i = 0; i < x.length; i++) {
                // pixels right of and above the middle of the image ...
                double right = x[i] - width / 2.0;
                double up = height / 2.0 - y[i];
                // ... turned, then scaled to degrees
                lon[i] = centerLon + degreesPerPixel * (cos * right - sin * up);
                lat[i] = centerLat + degreesPerPixel * (sin * right + cos * up);
            }
        }

        @Override public void latLonToScreen(double[] lat, double[] lon, double[] x, double[] y) {
            for (int i = 0; i < lat.length; i++) {
                double east = (lon[i] - centerLon) / degreesPerPixel;
                double north = (lat[i] - centerLat) / degreesPerPixel;
                // the turn undone
                double right = cos * east + sin * north;
                double up = -sin * east + cos * north;
                x[i] = width / 2.0 + right;
                y[i] = height / 2.0 - up;
                if ((x[i] < 0.0) || (x[i] > width) || (y[i] < 0.0) || (y[i] > height)) {
                    x[i] = Double.NaN;
                    y[i] = Double.NaN;
                }
            }
        }
    }

    /**
     * The Earth seen from far away (orthographic projection): a disk in the
     * middle of the image with empty space in the corners, like a full disk
     * satellite view. Formulas from J. P. Snyder, "Map Projections: A
     * Working Manual" (USGS Professional Paper 1395), chapter 20, for a
     * sphere of radius 1.
     */
    private static final class DiskNavigation implements ScreenNavigation {
        /** The place in the middle of the disk, in radians. */
        final double centerPhi;
        final double centerLambda;
        final double radiusPixels;
        final int width;
        final int height;

        /**
         * If {@code true}, {@link #latLonToScreen} gives a position on the
         * disk for places on the far side of the Earth too, as some map
         * projections do. Those answers are wrong: the near side is shown.
         */
        final boolean answersForTheFarSide;

        DiskNavigation(double centerLat, double centerLon, double radiusPixels,
                       int width, int height, boolean answersForTheFarSide)
        {
            this.centerPhi = Math.toRadians(centerLat);
            this.centerLambda = Math.toRadians(centerLon);
            this.radiusPixels = radiusPixels;
            this.width = width;
            this.height = height;
            this.answersForTheFarSide = answersForTheFarSide;
        }

        /**
         * @return Cosine of the angle, seen from the center of the Earth,
         * between a place and the middle of the disk: positive on the near
         * side, zero on the edge of the disk, negative on the far side.
         */
        double cosineOfAngleFromCenter(double lat, double lon) {
            double phi = Math.toRadians(lat);
            double lambda = Math.toRadians(lon) - centerLambda;
            return Math.sin(centerPhi) * Math.sin(phi)
                + Math.cos(centerPhi) * Math.cos(phi) * Math.cos(lambda);
        }

        @Override public void screenToLatLon(double[] x, double[] y, double[] lat, double[] lon) {
            for (int i = 0; i < x.length; i++) {
                // position on a disk of radius 1: right and up from its center
                double right = (x[i] - width / 2.0) / radiusPixels;
                double up = (height / 2.0 - y[i]) / radiusPixels;
                double towardViewerSquared = 1.0 - right * right - up * up;
                if (!(towardViewerSquared >= 0.0)) {
                    lat[i] = Double.NaN;        // empty space beside the Earth
                    lon[i] = Double.NaN;
                    continue;
                }
                double towardViewer = Math.sqrt(towardViewerSquared);
                // Snyder (20-14) and (20-15), with sin c = distance from the
                // middle of the disk and cos c = towardViewer
                double sinPhi = towardViewer * Math.sin(centerPhi) + up * Math.cos(centerPhi);
                double phi = Math.asin(Math.max(-1.0, Math.min(1.0, sinPhi)));
                double lambda = centerLambda
                    + Math.atan2(right, towardViewer * Math.cos(centerPhi) - up * Math.sin(centerPhi));
                lat[i] = Math.toDegrees(phi);
                lon[i] = Math.toDegrees(lambda);
            }
        }

        @Override public void latLonToScreen(double[] lat, double[] lon, double[] x, double[] y) {
            for (int i = 0; i < lat.length; i++) {
                boolean farSide = cosineOfAngleFromCenter(lat[i], lon[i]) < 0.0;
                if (farSide && !answersForTheFarSide) {
                    x[i] = Double.NaN;
                    y[i] = Double.NaN;
                    continue;
                }
                double phi = Math.toRadians(lat[i]);
                double lambda = Math.toRadians(lon[i]) - centerLambda;
                // Snyder (20-3) and (20-4)
                double right = Math.cos(phi) * Math.sin(lambda);
                double up = Math.cos(centerPhi) * Math.sin(phi)
                    - Math.sin(centerPhi) * Math.cos(phi) * Math.cos(lambda);
                x[i] = width / 2.0 + radiusPixels * right;
                y[i] = height / 2.0 - radiusPixels * up;
            }
        }
    }

    /** Nothing in the image has a latitude and longitude. */
    private static final class EmptyNavigation implements ScreenNavigation {
        @Override public void screenToLatLon(double[] x, double[] y, double[] lat, double[] lon) {
            java.util.Arrays.fill(lat, Double.NaN);
            java.util.Arrays.fill(lon, Double.NaN);
        }

        @Override public void latLonToScreen(double[] lat, double[] lon, double[] x, double[] y) {
            java.util.Arrays.fill(x, Double.NaN);
            java.util.Arrays.fill(y, Double.NaN);
        }
    }

    // ---------------------------------------------------------------- tests

    @Test
    void latLonCaptureIsPassedOnUntouchedWithExactBounds() throws NotNavigableException {
        // 200 x 100 pixels of 0.1 degrees, upper left corner at 110 W, 50 N
        BufferedImage capture = positionCoded(200, 100);
        ScreenNavigation navigation = new GridNavigation(-110.0, 50.0, 0.1, 200, 100);

        LatLonImage result = LatLonResampler.resample(capture, navigation);

        assertSame(capture, result.getImage());
        assertFalse(result.isResampled());
        assertEquals(-110.0, result.getWest(), 1.0e-9);
        assertEquals(-90.0, result.getEast(), 1.0e-9);
        assertEquals(50.0, result.getNorth(), 1.0e-9);
        assertEquals(40.0, result.getSouth(), 1.0e-9);
    }

    @Test
    void latLonCaptureAcrossTheDateLineHasItsEastEdgeAbove180() throws NotNavigableException {
        // 150 E to 150 W: 60 degrees wide, 0.5 degree pixels
        BufferedImage capture = positionCoded(120, 40);
        ScreenNavigation navigation = new GridNavigation(150.0, 10.0, 0.5, 120, 40);

        LatLonImage result = LatLonResampler.resample(capture, navigation);

        assertSame(capture, result.getImage());
        assertEquals(150.0, result.getWest(), 1.0e-9);
        assertEquals(210.0, result.getEast(), 1.0e-9);
    }

    @Test
    void wholeWorldStartingAt180WestIsPassedOn() throws NotNavigableException {
        BufferedImage capture = positionCoded(180, 90);
        ScreenNavigation navigation = new GridNavigation(-180.0, 90.0, 2.0, 180, 90);

        LatLonImage result = LatLonResampler.resample(capture, navigation);

        assertSame(capture, result.getImage());
        assertEquals(-180.0, result.getWest(), 1.0e-9);
        assertEquals(180.0, result.getEast(), 1.0e-9);
    }

    @Test
    void wholeWorldStartingElsewhereIsRearrangedToStartAt180West() throws NotNavigableException {
        // McIDAS-V's World projection puts 90 W in the middle, so a capture
        // of it starts at 90 E and runs east through the date line
        BufferedImage capture = positionCoded(180, 90);
        ScreenNavigation navigation = new GridNavigation(90.0, 90.0, 2.0, 180, 90);

        LatLonImage result = LatLonResampler.resample(capture, navigation);

        assertTrue(result.isResampled());
        assertEquals(-180.0, result.getWest(), 1.0e-9);
        assertEquals(180.0, result.getEast(), 1.0e-9);
        assertEquals(90.0, result.getNorth(), 1.0e-9);
        assertEquals(-90.0, result.getSouth(), 1.0e-9);
        int filled = assertEveryPixelShowsItsOwnPlace(result, navigation, 180, 90);
        assertEquals(result.getImage().getWidth() * result.getImage().getHeight(), filled,
            "the whole world was captured, so no pixel should be transparent");
    }

    @Test
    void turnedCaptureIsResampledWithNorthUp() throws NotNavigableException {
        int width = 200;
        int height = 120;
        BufferedImage capture = positionCoded(width, height);
        ScreenNavigation navigation = new TurnedNavigation(40.0, -95.0, 0.05, 25.0, width, height);

        LatLonImage result = LatLonResampler.resample(capture, navigation);

        assertTrue(result.isResampled());
        int filled = assertEveryPixelShowsItsOwnPlace(result, navigation, width, height);
        // A turned rectangle fills only part of the upright rectangle around
        // it. Its own area is width x height capture pixels, and the new
        // pixels are about the same size, so about that many are filled.
        assertEquals(width * height, filled, 0.05 * width * height);
        assertEveryCapturePixelIsInTheResult(result, navigation, width, height);
    }

    /** The reverse check: nothing that was in the capture has been left out. */
    private static void assertEveryCapturePixelIsInTheResult(LatLonImage result, ScreenNavigation navigation,
                                                             int width, int height)
    {
        double[] x = new double[1];
        double[] y = new double[1];
        double[] lat = new double[1];
        double[] lon = new double[1];
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                x[0] = column + 0.5;
                y[0] = row + 0.5;
                navigation.screenToLatLon(x, y, lat, lon);
                // which pixel of the result covers that latitude and longitude?
                int newColumn = (int) Math.floor((lon[0] - result.getWest()) / result.getDegreesPerPixelX());
                int newRow = (int) Math.floor((result.getNorth() - lat[0]) / result.getDegreesPerPixelY());
                String where = "capture pixel at column " + column + ", row " + row;
                assertTrue((newColumn >= 0) && (newColumn < result.getImage().getWidth())
                    && (newRow >= 0) && (newRow < result.getImage().getHeight()),
                    where + " is outside the bounds of the result");
                // Its center may fall in a result pixel whose own center is
                // just off the edge of the capture; only edge pixels can.
                boolean onEdge = (column == 0) || (row == 0) || (column == width - 1) || (row == height - 1);
                if (!onEdge) {
                    assertTrue((result.getImage().getRGB(newColumn, newRow) >>> 24) != 0,
                        where + " is missing from the result");
                }
            }
        }
    }

    @Test
    void diskWithEmptySpaceInTheCornersIsResampled() throws NotNavigableException {
        // the case that used to fail with "Envelope must be at least
        // two-dimensional and non-empty" [1806]: the corners of the capture
        // have no latitude and longitude
        int size = 200;
        BufferedImage capture = positionCoded(size, size);
        ScreenNavigation navigation = new DiskNavigation(0.0, -75.0, 90.0, size, size, false);

        LatLonImage result = LatLonResampler.resample(capture, navigation);

        assertTrue(result.isResampled());
        // the disk shows the half of the Earth around 75 W
        assertEquals(-165.0, result.getWest(), 2.0);
        assertEquals(15.0, result.getEast(), 2.0);
        assertEquals(90.0, result.getNorth(), 2.0);
        assertEquals(-90.0, result.getSouth(), 2.0);
        int filled = assertEveryPixelShowsItsOwnPlace(result, navigation, size, size);
        assertTrue(filled > 0);
        // the middle of the disk is at 0 N, 75 W and shows the middle of the capture
        int middleColumn = (int) ((-75.0 - result.getWest()) / result.getDegreesPerPixelX());
        int middleRow = (int) ((result.getNorth() - 0.0) / result.getDegreesPerPixelY());
        int argb = result.getImage().getRGB(middleColumn, middleRow);
        assertEquals(size / 2, (argb >>> 16) & 0xff, 1.5);
        assertEquals(size / 2, (argb >>> 8) & 0xff, 1.5);
    }

    @Test
    void diskAcrossTheDateLineUsesLongitudesAbove180() throws NotNavigableException {
        // like a Himawari full disk: centered near 140 E, reaching past 180
        int size = 200;
        BufferedImage capture = positionCoded(size, size);
        ScreenNavigation navigation = new DiskNavigation(0.0, 140.0, 90.0, size, size, false);

        LatLonImage result = LatLonResampler.resample(capture, navigation);

        assertEquals(50.0, result.getWest(), 2.0);
        assertEquals(230.0, result.getEast(), 2.0);
        assertTrue(assertEveryPixelShowsItsOwnPlace(result, navigation, size, size) > 0);
    }

    @Test
    void viewOfAPoleCoversAllLongitudes() throws NotNavigableException {
        // Looking down on 60 N, 100 W: the North Pole is on the disk, a
        // little above the middle, and every longitude meets there.
        int size = 200;
        BufferedImage capture = positionCoded(size, size);
        ScreenNavigation navigation = new DiskNavigation(60.0, -100.0, 91.0, size, size, false);

        LatLonImage result = LatLonResampler.resample(capture, navigation);

        assertEquals(-180.0, result.getWest(), 0.0);
        assertEquals(180.0, result.getEast(), 0.0);
        // the pole itself is inside a pixel, not on a pixel corner, and must
        // still be the top edge
        assertEquals(90.0, result.getNorth(), 0.0);
        // the edge of the disk is 90 degrees from its middle: 60 - 90 = -30
        assertEquals(-30.0, result.getSouth(), 2.0);
        assertTrue(assertEveryPixelShowsItsOwnPlace(result, navigation, size, size) > 0);
    }

    @Test
    void answersForPlacesTheCaptureDoesNotShowAreNotUsed() throws NotNavigableException {
        // The same view of the pole covers all longitudes, so the area of the
        // result includes places on the far side of the Earth. One
        // navigation says so; the other gives a position on the disk for
        // them anyway (where the near side is shown). The far side must stay
        // empty either way.
        int size = 200;
        BufferedImage capture = positionCoded(size, size);
        DiskNavigation honest = new DiskNavigation(60.0, -100.0, 91.0, size, size, false);
        DiskNavigation claiming = new DiskNavigation(60.0, -100.0, 91.0, size, size, true);

        LatLonImage expected = LatLonResampler.resample(capture, honest);
        LatLonImage result = LatLonResampler.resample(capture, claiming);

        assertEquals(expected.getImage().getWidth(), result.getImage().getWidth());
        assertEquals(expected.getImage().getHeight(), result.getImage().getHeight());
        // Within a pixel or two of the edge of the disk, a far side place
        // and the near side place shown at the same spot are less than a
        // pixel apart, and either answer is right. This is the cosine of
        // the angle from the middle of the disk at two pixels from the edge.
        double nearTheEdge = Math.sin(Math.toRadians(2.0 * result.getDegreesPerPixelX()));
        int farSidePixels = 0;
        for (int row = 0; row < result.getImage().getHeight(); row++) {
            for (int column = 0; column < result.getImage().getWidth(); column++) {
                double cosine = honest.cosineOfAngleFromCenter(
                    result.latitudeOfRow(row), result.longitudeOfColumn(column));
                int argb = result.getImage().getRGB(column, row);
                String where = "pixel at column " + column + ", row " + row;
                if (cosine < -nearTheEdge) {
                    farSidePixels++;
                    assertEquals(0, argb >>> 24, where + " is on the far side and should be empty");
                } else if (cosine > nearTheEdge) {
                    assertEquals(expected.getImage().getRGB(column, row), argb, where);
                }
            }
        }
        assertTrue(farSidePixels > 0, "this test needs far side places in the result");
    }

    @Test
    void resultIsAtMostFourTimesTheSizeOfTheCapture() throws NotNavigableException {
        // A long thin strip, 240 x 20 pixels of 0.05 degrees, turned 45
        // degrees. The upright rectangle around it is about 184 x 184 pixels
        // of that size, 7 times the pixels of the capture and mostly empty.
        int width = 240;
        int height = 20;
        double captureDegreesPerPixel = 0.05;
        BufferedImage capture = positionCoded(width, height);
        ScreenNavigation navigation =
            new TurnedNavigation(40.0, -95.0, captureDegreesPerPixel, 45.0, width, height);

        LatLonImage result = LatLonResampler.resample(capture, navigation);

        long pixels = (long) result.getImage().getWidth() * result.getImage().getHeight();
        long limit = 4L * width * height;
        // whole pixels are rounded up in each direction
        long rounding = result.getImage().getWidth() + result.getImage().getHeight();
        assertTrue(pixels <= limit + rounding, pixels + " pixels, limit " + limit);
        assertTrue(result.getDegreesPerPixelX() > captureDegreesPerPixel,
            "the limit is kept by making the pixels larger");
        assertTrue(assertEveryPixelShowsItsOwnPlace(result, navigation, width, height) > 0);
    }

    @Test
    void captureThatShowsNoEarthIsRefused() {
        BufferedImage capture = positionCoded(20, 20);

        NotNavigableException problem = assertThrows(NotNavigableException.class,
            () -> LatLonResampler.resample(capture, new EmptyNavigation()));

        assertTrue(problem.getMessage().contains("latitude and longitude"), problem.getMessage());
    }

    // ---------------------------------------------------------------- a real satellite projection

    /**
     * The first words of the navigation block of a GOES-East ABI image, as
     * served by ADDE (type {@literal "ABIN"}): line and column offset, line
     * and column scale, longitude of the satellite in tenths of a degree
     * (75.0 W), and the base resolution. The rest of the block is zero.
     */
    private static final int[] ABI_NAVIGATION = { AREAnav.ABIN, 10469200, -7557200, -5600, 5600, -750, 4 };

    /** Lines and elements in that image, and its resolution (every 4th line and element). */
    private static final int ABI_LINES = 500;
    private static final int ABI_ELEMENTS = 528;
    private static final int ABI_RESOLUTION = 4;

    private static CoordinateSystem abiProjection() throws VisADException {
        // an AREA directory is 64 words; these are the ones the navigation reads
        int[] directory = new int[64];
        directory[5] = 1;                   // image line of the first line
        directory[6] = 1;                   // image element of the first element
        directory[8] = ABI_LINES;           // number of lines
        directory[9] = ABI_ELEMENTS;        // number of elements
        directory[11] = ABI_RESOLUTION;     // line resolution
        directory[12] = ABI_RESOLUTION;     // element resolution
        int[] navigation = new int[128];
        System.arraycopy(ABI_NAVIGATION, 0, navigation, 0, ABI_NAVIGATION.length);
        return new AREACoordinateSystem(directory, navigation, null);
    }

    /** Wraps a VisAD coordinate system whose reference is (latitude, longitude). */
    private static PlaneScreenNavigation.PlaneProjection asPlaneProjection(CoordinateSystem system) {
        return new PlaneScreenNavigation.PlaneProjection() {
            @Override public void planeToLatLon(double[] x, double[] y, double[] lat, double[] lon) {
                try {
                    double[][] latLon = system.toReference(new double[][] { x.clone(), y.clone() });
                    System.arraycopy(latLon[0], 0, lat, 0, lat.length);
                    System.arraycopy(latLon[1], 0, lon, 0, lon.length);
                } catch (VisADException e) {
                    throw new IllegalStateException(e);
                }
            }

            @Override public void latLonToPlane(double[] lat, double[] lon, double[] x, double[] y) {
                try {
                    double[][] plane = system.fromReference(new double[][] { lat.clone(), lon.clone() });
                    System.arraycopy(plane[0], 0, x, 0, x.length);
                    System.arraycopy(plane[1], 0, y, 0, y.length);
                } catch (VisADException e) {
                    throw new IllegalStateException(e);
                }
            }
        };
    }

    @Test
    void abiViewWithACornerInSpaceIsResampled() throws Exception {
        // A 200 x 140 pixel view in the satellite's own projection, centered
        // on 52 N, 135 W (the Gulf of Alaska, near the north-west edge of
        // the GOES-East disk), 15 image elements per pixel. Its upper left
        // corner is off the Earth. [1806], Request 5, issue 2.
        int width = 200;
        int height = 140;
        double elementsPerPixel = 15.0;
        CoordinateSystem abi = abiProjection();
        double[][] center = abi.fromReference(new double[][] { { 52.0 }, { -135.0 } });
        double left = center[0][0] - (width / 2.0) * elementsPerPixel;
        double right = center[0][0] + (width / 2.0) * elementsPerPixel;
        // the y coordinate of this projection increases upward
        double top = center[1][0] + (height / 2.0) * elementsPerPixel;
        double bottom = center[1][0] - (height / 2.0) * elementsPerPixel;
        ScreenNavigation navigation = new PlaneScreenNavigation(
            new Rectangle2D.Double(0.0, 0.0, width, height),
            new double[] { left, top }, new double[] { right, top }, new double[] { left, bottom },
            asPlaneProjection(abi));

        double[] cornerLat = new double[1];
        double[] cornerLon = new double[1];
        navigation.screenToLatLon(new double[] { 0.5 }, new double[] { 0.5 }, cornerLat, cornerLon);
        assertTrue(Double.isNaN(cornerLat[0]), "this test needs the upper left corner to be off the Earth");

        BufferedImage capture = positionCoded(width, height);
        LatLonImage result = LatLonResampler.resample(capture, navigation);

        assertTrue(result.isResampled());
        assertTrue(assertEveryPixelShowsItsOwnPlace(result, navigation, width, height) > 0);
        // 52 N, 135 W is in the result, and shows the middle of the capture
        double lon = (result.getWest() > 0.0) ? 225.0 : -135.0;
        int column = (int) ((lon - result.getWest()) / result.getDegreesPerPixelX());
        int row = (int) ((result.getNorth() - 52.0) / result.getDegreesPerPixelY());
        int argb = result.getImage().getRGB(column, row);
        assertEquals(255, argb >>> 24, "52 N, 135 W should be filled");
        assertEquals(width / 2, (argb >>> 16) & 0xff, 1.5);
        assertEquals(height / 2, (argb >>> 8) & 0xff, 1.5);
    }
}
