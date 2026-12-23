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

import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Turns a captured map image, in whatever map projection the display was
 * using, into an image on a regular latitude/longitude grid.
 *
 * <p>Why this is needed: a GeoTIFF that says {@literal "this is a WGS 84
 * latitude/longitude image"} promises that longitude changes evenly along
 * every row and latitude evenly down every column. A capture of a display in
 * a satellite, Lambert or polar projection does not keep that promise, and
 * labelling it with the latitude and longitude of its corners puts everything
 * between the corners in the wrong place (by hundreds of kilometers for a map
 * of the United States).
 *
 * <p>How it works:
 * <ol>
 *   <li><b>Survey.</b> Ask the {@link ScreenNavigation} for the latitude and
 *       longitude of the corners of every pixel of the capture. That gives
 *       the area the capture covers, and how many degrees its smallest
 *       pixels are across.</li>
 *   <li><b>Pass through.</b> If the capture turns out to be on a regular
 *       latitude/longitude grid already, with north up, it is returned as it
 *       is, with exact bounds.</li>
 *   <li><b>Resample.</b> Otherwise lay a new grid over the covered area. For
 *       each pixel of the new grid, ask the navigation where its latitude
 *       and longitude is in the capture, and take the color found there.
 *       Pixels of the new grid that are not in the capture (off the edge of
 *       the display, or in the empty space around a satellite view of the
 *       Earth) stay transparent.</li>
 * </ol>
 */
public final class LatLonResampler {

    /** Degrees in a full circle of longitude. */
    private static final double FULL_CIRCLE = 360.0;

    /** Highest latitude there is, in degrees. */
    private static final double POLE = 90.0;

    /**
     * The new grid is made as fine as the smallest pixels of the capture, so
     * no detail is lost where the capture is sharpest. {@literal "Smallest"}
     * is this fraction of the way up the sorted list of pixel sizes (0.05 =
     * the 5th percentile), not the single smallest, so one odd pixel does
     * not decide the size of the whole image.
     */
    private static final double SMALLEST_PIXEL_FRACTION = 0.05;

    /**
     * Pixel sizes are measured at every this many pixels, along rows and
     * down columns. Measuring at every pixel would not change the answer.
     */
    private static final int PIXEL_SIZE_SAMPLE_STEP = 8;

    /** Two longitudes this close together, in degrees, are taken to be the same. */
    private static final double SAME_LONGITUDE_DEGREES = 1.0e-9;

    /**
     * When the navigation says a pole is in the capture, the place it gives
     * must convert back to within this many degrees of the pole.
     */
    private static final double POLE_ROUND_TRIP_TOLERANCE_DEGREES = 1.0;

    /**
     * The new image may have at most this many times as many pixels as the
     * capture. A view that reaches the edge of the Earth's disk covers a
     * huge range of longitudes with a few pixels; without a limit the fine
     * grid would be enormous and mostly a smear.
     */
    private static final double MAX_PIXEL_GROWTH = 4.0;

    /**
     * A capture counts as already being a regular latitude/longitude grid if
     * no pixel is further than this fraction of a pixel from where a regular
     * grid would put it.
     */
    private static final double REGULAR_GRID_TOLERANCE_PIXELS = 0.25;

    /**
     * Each pixel of the new grid is checked by converting the place the
     * navigation found for it in the capture back to latitude/longitude.
     * The two must agree to within one new pixel, but never less than this
     * many degrees, which allows for projections that compute in single
     * precision.
     */
    private static final double MIN_ROUND_TRIP_TOLERANCE_DEGREES = 1.0e-4;

    /** Used for a pixel size when there is nothing to measure it from. */
    private static final double FALLBACK_DEGREES_PER_PIXEL = 0.01;

    private LatLonResampler() {
        // static methods only
    }

    /**
     * Put a captured map image on a regular latitude/longitude grid.
     *
     * @param capture The captured image.
     * @param navigation Where each point of {@code capture} is on the Earth.
     *
     * @return The same picture on a latitude/longitude grid. If the capture
     * was on such a grid already this holds {@code capture} itself.
     *
     * @throws NotNavigableException if no pixel of the capture has a
     * latitude and longitude.
     */
    public static LatLonImage resample(BufferedImage capture, ScreenNavigation navigation)
        throws NotNavigableException
    {
        Survey survey = survey(capture.getWidth(), capture.getHeight(), navigation);
        if (survey.navigablePoints == 0) {
            throw new NotNavigableException(
                "No part of the image has a latitude and longitude, so it "
                + "cannot be saved as a GeoTIFF. Make sure some of the Earth "
                + "is visible in the display.");
        }
        if (survey.regularGrid) {
            return new LatLonImage(capture, survey.gridWest, survey.gridEast,
                survey.gridSouth, survey.gridNorth, false);
        }
        return warp(capture, navigation, survey);
    }

    /** What the first pass over the capture found. */
    private static final class Survey {

        /** Number of pixel corners that have a latitude and longitude. */
        long navigablePoints = 0;

        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;

        /** Range of the longitudes when each is written as -180 to 180. */
        double minLon180 = Double.POSITIVE_INFINITY;
        double maxLon180 = Double.NEGATIVE_INFINITY;

        /** Range of the same longitudes when each is written as 0 to 360. */
        double minLon360 = Double.POSITIVE_INFINITY;
        double maxLon360 = Double.NEGATIVE_INFINITY;

        /** Does some pixel lie across the 180 degree meridian? */
        boolean crossesDateLine = false;

        /** Does some pixel lie across the 0 degree meridian? */
        boolean crossesGreenwich = false;

        /**
         * Size of the capture's smallest pixels, in degrees: the length of
         * the shorter side of a pixel when it is drawn on a
         * latitude/longitude grid. Zero if it could not be measured.
         */
        double smallestPixelDegrees = 0.0;

        /** Is the capture a north-up regular latitude/longitude grid? */
        boolean regularGrid = false;

        /** Edges of the capture, if {@link #regularGrid}. */
        double gridWest;
        double gridEast;
        double gridSouth;
        double gridNorth;
    }

    /**
     * First pass: get the latitude and longitude of every pixel corner of
     * the capture, one row of corners at a time.
     *
     * <p>Corners, not centers, because the corners of the outer pixels are
     * the edge of the capture. A capture of {@code width} by {@code height}
     * pixels has {@code width + 1} by {@code height + 1} corners, at the
     * whole-number positions 0 to {@code width} and 0 to {@code height}.
     *
     * @param width Width of the capture, in pixels.
     * @param height Height of the capture, in pixels.
     * @param navigation Where each point of the capture is on the Earth.
     *
     * @return What area the capture covers and how small its pixels are.
     */
    private static Survey survey(int width, int height, ScreenNavigation navigation) {
        Survey survey = new Survey();
        RegularGridTest gridTest = new RegularGridTest(width, height, navigation);

        int cornersAcross = width + 1;
        int cornersDown = height + 1;
        double[] x = new double[cornersAcross];
        double[] y = new double[cornersAcross];
        for (int column = 0; column < cornersAcross; column++) {
            x[column] = column;
        }
        double[] lat = new double[cornersAcross];
        double[] lon = new double[cornersAcross];
        // the row of corners above the current one
        double[] latAbove = new double[cornersAcross];
        double[] lonAbove = new double[cornersAcross];

        // room for one measurement at every sampled corner
        int sampledColumns = cornersAcross / PIXEL_SIZE_SAMPLE_STEP + 1;
        int sampledRows = cornersDown / PIXEL_SIZE_SAMPLE_STEP + 1;
        double[] pixelSizes = new double[sampledColumns * sampledRows];
        int pixelSizeCount = 0;

        for (int row = 0; row < cornersDown; row++) {
            Arrays.fill(y, row);
            navigation.screenToLatLon(x, y, lat, lon);

            for (int column = 0; column < cornersAcross; column++) {
                if (!isOnEarth(lat[column], lon[column])) {
                    // mark it, so the neighbor tests below are simple
                    lat[column] = Double.NaN;
                    lon[column] = Double.NaN;
                    gridTest.fail();
                    continue;
                }
                survey.navigablePoints++;
                survey.minLat = Math.min(survey.minLat, lat[column]);
                survey.maxLat = Math.max(survey.maxLat, lat[column]);
                double lon180 = toMinus180To180(lon[column]);
                survey.minLon180 = Math.min(survey.minLon180, lon180);
                survey.maxLon180 = Math.max(survey.maxLon180, lon180);
                double lon360 = to0To360(lon[column]);
                survey.minLon360 = Math.min(survey.minLon360, lon360);
                survey.maxLon360 = Math.max(survey.maxLon360, lon360);

                gridTest.check(column, row, lat[column], lon[column]);

                // The corner to the left and the corner above, if they are
                // on the Earth (both were visited already, and are NaN if
                // they are not).
                boolean hasLeft = (column > 0) && !Double.isNaN(lat[column - 1]);
                boolean hasAbove = (row > 0) && !Double.isNaN(latAbove[column]);
                if (hasLeft) {
                    noteMeridianCrossings(survey, lon[column], lon[column - 1]);
                }
                if (hasAbove) {
                    noteMeridianCrossings(survey, lon[column], lonAbove[column]);
                }

                boolean sampled = ((column % PIXEL_SIZE_SAMPLE_STEP) == 0)
                    && ((row % PIXEL_SIZE_SAMPLE_STEP) == 0);
                if (sampled && hasLeft && hasAbove) {
                    // The pixel up and to the left of this corner. Drawn on
                    // a latitude/longitude grid, its bottom edge is the
                    // arrow (acrossLon, acrossLat) and its right edge the
                    // arrow (downLon, downLat), in degrees. A new grid with
                    // pixels as small as the shorter of the two keeps the
                    // detail of this pixel in both directions. (Away from
                    // the equator a degree of longitude is shorter on the
                    // ground than a degree of latitude, so a pixel that is
                    // square on the ground is wider than high in degrees.)
                    double acrossLon = toMinus180To180(lon[column] - lon[column - 1]);
                    double acrossLat = lat[column] - lat[column - 1];
                    double downLon = toMinus180To180(lon[column] - lonAbove[column]);
                    double downLat = lat[column] - latAbove[column];
                    double shorterSide = Math.min(Math.hypot(acrossLon, acrossLat),
                        Math.hypot(downLon, downLat));
                    if (shorterSide > 0.0) {
                        pixelSizes[pixelSizeCount++] = shorterSide;
                    }
                }
            }

            // this row becomes "the row above"; reuse the old arrays
            double[] swap = latAbove;
            latAbove = lat;
            lat = swap;
            swap = lonAbove;
            lonAbove = lon;
            lon = swap;
        }

        if (pixelSizeCount > 0) {
            Arrays.sort(pixelSizes, 0, pixelSizeCount);
            survey.smallestPixelDegrees =
                pixelSizes[(int) (pixelSizeCount * SMALLEST_PIXEL_FRACTION)];
        }
        includePoles(survey, width, height, navigation);
        gridTest.finish(survey);
        return survey;
    }

    /**
     * Two neighboring pixel corners are close together on the Earth. If
     * their longitudes, written the same way, are nevertheless more than
     * half a circle apart, the meridian where that way of writing jumps is
     * between them: 180 degrees for -180 to 180, 0 degrees for 0 to 360.
     *
     * @param survey Where to record a crossing.
     * @param lon Longitude of one corner, in degrees.
     * @param neighborLon Longitude of the corner next to it, in degrees.
     */
    private static void noteMeridianCrossings(Survey survey, double lon, double neighborLon) {
        double halfCircle = FULL_CIRCLE / 2.0;
        if (Math.abs(toMinus180To180(lon) - toMinus180To180(neighborLon)) > halfCircle) {
            survey.crossesDateLine = true;
        }
        if (Math.abs(to0To360(lon) - to0To360(neighborLon)) > halfCircle) {
            survey.crossesGreenwich = true;
        }
    }

    /**
     * A pole that is in the capture is usually inside some pixel, not on a
     * pixel corner, so the corners stop a little short of it. Ask the
     * navigation directly whether each pole is in the capture.
     *
     * @param survey Latitude range to extend.
     * @param width Width of the capture, in pixels.
     * @param height Height of the capture, in pixels.
     * @param navigation Where each point of the capture is on the Earth.
     */
    private static void includePoles(Survey survey, int width, int height, ScreenNavigation navigation) {
        if (survey.navigablePoints == 0) {
            return;
        }
        // index 0 is the north pole, index 1 the south pole
        double[] lat = { POLE, -POLE };
        double[] lon = { 0.0, 0.0 };
        double[] x = new double[lat.length];
        double[] y = new double[lat.length];
        navigation.latLonToScreen(lat, lon, x, y);
        // a projection can give an answer for a place it does not show, so
        // convert the answer back and see whether it is the pole
        double[] latBack = new double[lat.length];
        double[] lonBack = new double[lat.length];
        navigation.screenToLatLon(x, y, latBack, lonBack);
        boolean[] inCapture = new boolean[lat.length];
        for (int pole = 0; pole < lat.length; pole++) {
            // NaN fails these comparisons
            inCapture[pole] = (x[pole] >= 0.0) && (x[pole] <= width)
                && (y[pole] >= 0.0) && (y[pole] <= height)
                && (Math.abs(latBack[pole] - lat[pole]) <= POLE_ROUND_TRIP_TOLERANCE_DEGREES);
        }
        if (inCapture[0]) {
            survey.maxLat = POLE;
        }
        if (inCapture[1]) {
            survey.minLat = -POLE;
        }
    }

    /**
     * Decides, during the survey, whether the capture is a north-up regular
     * latitude/longitude grid. The grid is predicted from three corners of
     * the capture, and then every pixel corner is compared with the
     * prediction.
     */
    private static final class RegularGridTest {

        private final int width;
        private final int height;

        /** Still possible that the capture is a regular grid? */
        private boolean possible;

        /** Latitude and longitude of the upper left corner of the capture. */
        private double firstLat;
        private double firstLon;

        /** Degrees of longitude per pixel (eastward) and of latitude per pixel (southward). */
        private double lonStep;
        private double latStep;

        RegularGridTest(int width, int height, ScreenNavigation navigation) {
            this.width = width;
            this.height = height;
            // the upper left, upper right and lower left corners of the capture
            double[] x = { 0.0, width, 0.0 };
            double[] y = { 0.0, 0.0, height };
            double[] lat = new double[x.length];
            double[] lon = new double[x.length];
            navigation.screenToLatLon(x, y, lat, lon);
            if (!isOnEarth(lat[0], lon[0]) || !isOnEarth(lat[1], lon[1])
                || !isOnEarth(lat[2], lon[2]))
            {
                possible = false;
                return;
            }
            firstLat = lat[0];
            firstLon = lon[0];
            // Going east from the left edge to the right edge covers between
            // 0 and 360 degrees. The same longitude on both edges means once
            // around the globe; if it really means "no width at all", the
            // corners in between will not fit and the test fails later.
            double eastward = to0To360(lon[1] - lon[0]);
            if ((eastward < SAME_LONGITUDE_DEGREES)
                || (eastward > FULL_CIRCLE - SAME_LONGITUDE_DEGREES))
            {
                eastward = FULL_CIRCLE;
            }
            lonStep = eastward / width;
            latStep = (lat[0] - lat[2]) / height;
            possible = (lonStep > 0.0) && (latStep > 0.0);
        }

        void fail() {
            possible = false;
        }

        /** Compare one pixel corner with where the regular grid would put it. */
        void check(int column, int row, double lat, double lon) {
            if (!possible) {
                return;
            }
            double expectedLat = firstLat - row * latStep;
            double expectedLon = firstLon + column * lonStep;
            double latError = Math.abs(lat - expectedLat);
            double lonError = Math.abs(toMinus180To180(lon - expectedLon));
            if ((latError > REGULAR_GRID_TOLERANCE_PIXELS * latStep)
                || (lonError > REGULAR_GRID_TOLERANCE_PIXELS * lonStep))
            {
                possible = false;
            }
        }

        /** Store the verdict, and the edges of the grid, in the survey. */
        void finish(Survey survey) {
            if (!possible) {
                return;
            }
            double west = toMinus180To180(firstLon);
            double east = west + width * lonStep;
            double north = firstLat;
            double south = north - height * latStep;

            // A capture of the whole world may start anywhere, for example at
            // 90 E, running to "450 E". That is left to the resampling step,
            // which lays out the world from -180 to 180 as readers of the
            // file expect. So is anything else that would end beyond 360. A
            // capture of part of the world that crosses the 180 degree
            // meridian (150 to 210) is fine as it is.
            double tolerance = REGULAR_GRID_TOLERANCE_PIXELS * lonStep;
            boolean wholeWorld = (east - west) > (FULL_CIRCLE - tolerance);
            boolean startsAtDateLine = Math.abs(west + FULL_CIRCLE / 2.0) < tolerance;
            if (wholeWorld && !startsAtDateLine) {
                return;
            }
            if (east > FULL_CIRCLE + tolerance) {
                return;
            }
            survey.regularGrid = true;
            survey.gridWest = west;
            survey.gridEast = east;
            survey.gridSouth = south;
            survey.gridNorth = north;
        }
    }

    /**
     * Second pass: build the image on a new latitude/longitude grid.
     *
     * @param capture The captured image.
     * @param navigation Where each point of {@code capture} is on the Earth.
     * @param survey Result of the first pass.
     *
     * @return The new image.
     */
    private static LatLonImage warp(BufferedImage capture, ScreenNavigation navigation, Survey survey) {
        int width = capture.getWidth();
        int height = capture.getHeight();

        // ---- which way to write longitudes. A view across the Pacific,
        // say 150 E to 150 W, is 60 degrees wide written as 0 to 360 (150 to
        // 210), but written as -180 to 180 it seems to run from -180 to 180.
        // Use the way of writing whose jump is not inside the capture. If
        // both jumps are (the whole world, a view of a pole, or a view more
        // than half the world wide) use the whole circle; longitudes the
        // capture does not show stay transparent.
        double west;
        double east;
        if (!survey.crossesDateLine) {
            west = survey.minLon180;
            east = survey.maxLon180;
        } else if (!survey.crossesGreenwich) {
            west = survey.minLon360;
            east = survey.maxLon360;
        } else {
            west = -FULL_CIRCLE / 2.0;
            east = FULL_CIRCLE / 2.0;
        }
        double north = survey.maxLat;
        double south = survey.minLat;

        // ---- pixel size of the new grid, in degrees. The same number is
        // used for longitude and latitude, as in most lat/lon GeoTIFFs.
        double pixelDegrees = survey.smallestPixelDegrees;
        if (pixelDegrees <= 0.0) {
            // nothing to measure it from (a sliver, or scattered pixels)
            pixelDegrees = Math.max(east - west, north - south) / Math.max(width, height);
        }
        if (pixelDegrees <= 0.0) {
            pixelDegrees = FALLBACK_DEGREES_PER_PIXEL;
        }
        // a capture with a single navigable point has no area; give it one pixel
        if ((east - west) < pixelDegrees) {
            double middle = (east + west) / 2.0;
            west = middle - pixelDegrees / 2.0;
            east = middle + pixelDegrees / 2.0;
        }
        if ((north - south) < pixelDegrees) {
            double middle = Math.max(-POLE + pixelDegrees / 2.0,
                Math.min(POLE - pixelDegrees / 2.0, (north + south) / 2.0));
            south = middle - pixelDegrees / 2.0;
            north = middle + pixelDegrees / 2.0;
        }
        double wantedPixels = ((east - west) / pixelDegrees) * ((north - south) / pixelDegrees);
        double allowedPixels = MAX_PIXEL_GROWTH * width * height;
        if (wantedPixels > allowedPixels) {
            // pixel count goes with the square of the pixel size
            pixelDegrees *= Math.sqrt(wantedPixels / allowedPixels);
        }

        // whole numbers of pixels; the grid keeps its edges, so the pixels
        // come out a touch smaller than pixelDegrees
        int newWidth = Math.max(1, (int) Math.ceil((east - west) / pixelDegrees));
        int newHeight = Math.max(1, (int) Math.ceil((north - south) / pixelDegrees));
        BufferedImage image =
            new BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_ARGB);
        LatLonImage result = new LatLonImage(image, west, east, south, north, true);

        double tolerance = Math.max(MIN_ROUND_TRIP_TOLERANCE_DEGREES,
            Math.max(result.getDegreesPerPixelX(), result.getDegreesPerPixelY()));

        // the capture's pixels as packed alpha, red, green, blue values, row
        // after row: pixel (column, row) is at index row * width + column
        int[] source = capture.getRGB(0, 0, width, height, null, 0, width);

        double[] lat = new double[newWidth];
        double[] lon = new double[newWidth];
        double[] x = new double[newWidth];
        double[] y = new double[newWidth];
        double[] latBack = new double[newWidth];
        double[] lonBack = new double[newWidth];
        int[] newRow = new int[newWidth];
        for (int column = 0; column < newWidth; column++) {
            lon[column] = toMinus180To180(result.longitudeOfColumn(column));
        }

        for (int row = 0; row < newHeight; row++) {
            Arrays.fill(lat, result.latitudeOfRow(row));
            // where in the capture is each pixel of this row? ...
            navigation.latLonToScreen(lat, lon, x, y);
            // ... and does the capture really show that place there? A
            // projection can give an answer for a place it does not show
            // (the far side of the Earth, a second trip around the globe).
            navigation.screenToLatLon(x, y, latBack, lonBack);

            for (int column = 0; column < newWidth; column++) {
                newRow[column] = 0;     // transparent
                boolean inCapture = (x[column] >= 0.0) && (x[column] <= width)
                    && (y[column] >= 0.0) && (y[column] <= height);
                if (!inCapture || !isOnEarth(latBack[column], lonBack[column])) {
                    continue;
                }
                double roundTripError = arcDegrees(lat[column], lon[column],
                    latBack[column], lonBack[column]);
                if (roundTripError > tolerance) {
                    continue;
                }
                newRow[column] = interpolate(source, width, height, x[column], y[column]);
            }
            image.setRGB(0, row, newWidth, 1, newRow, 0, newWidth);
        }
        return result;
    }

    /**
     * Color of an image at a position between pixel centers, blended from
     * the four pixels around it (bilinear interpolation).
     *
     * @param pixels Packed alpha, red, green, blue values, row after row.
     * @param width Width of the image, in pixels.
     * @param height Height of the image, in pixels.
     * @param x Position, in pixels from the left edge (0.5 = center of the
     * first column).
     * @param y Position, in pixels from the top edge.
     *
     * @return Packed alpha, red, green, blue value.
     */
    private static int interpolate(int[] pixels, int width, int height, double x, double y) {
        // Pixel centers are at whole numbers plus one half, so shifting by a
        // half gives "columns from the center of column 0". The position is
        // then between column left and left + 1, a fraction fx of the way.
        double fromFirstColumn = x - 0.5;
        double fromFirstRow = y - 0.5;
        int left = (int) Math.floor(fromFirstColumn);
        int top = (int) Math.floor(fromFirstRow);
        double fx = fromFirstColumn - left;
        double fy = fromFirstRow - top;

        // in the outer half of the edge pixels there is no neighbor on one
        // side; use the edge pixel itself
        int right = Math.min(left + 1, width - 1);
        int bottom = Math.min(top + 1, height - 1);
        left = Math.max(left, 0);
        top = Math.max(top, 0);

        int[] corners = {
            pixels[top * width + left], pixels[top * width + right],
            pixels[bottom * width + left], pixels[bottom * width + right],
        };
        double[] weights = {
            (1.0 - fx) * (1.0 - fy), fx * (1.0 - fy),
            (1.0 - fx) * fy, fx * fy,
        };

        // Colors are weighted by their opacity as well, so a transparent
        // neighbor (whose color means nothing) does not tint the result.
        double alpha = 0.0;
        double red = 0.0;
        double green = 0.0;
        double blue = 0.0;
        for (int i = 0; i < corners.length; i++) {
            int argb = corners[i];
            double opacity = weights[i] * ((argb >>> 24) & 0xff);
            alpha += opacity;
            red += opacity * ((argb >>> 16) & 0xff);
            green += opacity * ((argb >>> 8) & 0xff);
            blue += opacity * (argb & 0xff);
        }
        if (alpha <= 0.0) {
            return 0;
        }
        int a = (int) Math.round(alpha);
        int r = (int) Math.round(red / alpha);
        int g = (int) Math.round(green / alpha);
        int b = (int) Math.round(blue / alpha);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * @param lat Latitude, in degrees.
     * @param lon Longitude, in degrees.
     *
     * @return {@code true} if both are numbers and the latitude is between
     * the poles.
     */
    private static boolean isOnEarth(double lat, double lon) {
        // NaN fails every comparison, so it is rejected here as well
        return (Math.abs(lat) <= POLE) && (Math.abs(lon) < Double.POSITIVE_INFINITY);
    }

    /**
     * @param lon Longitude, in degrees, in any range.
     *
     * @return The same longitude, from -180 up to (not including) 180.
     */
    static double toMinus180To180(double lon) {
        return to0To360(lon + FULL_CIRCLE / 2.0) - FULL_CIRCLE / 2.0;
    }

    /**
     * @param lon Longitude, in degrees, in any range.
     *
     * @return The same longitude, from 0 up to (not including) 360.
     */
    static double to0To360(double lon) {
        double wrapped = lon % FULL_CIRCLE;
        if (wrapped < 0.0) {
            wrapped += FULL_CIRCLE;
        }
        // a tiny negative number plus 360 rounds to exactly 360
        if (wrapped >= FULL_CIRCLE) {
            wrapped = 0.0;
        }
        return wrapped;
    }

    /**
     * Distance between two places, as the angle between them seen from the
     * center of the Earth (haversine formula, which stays accurate for
     * places that are close together).
     *
     * @param lat1 Latitude of the first place, in degrees.
     * @param lon1 Longitude of the first place, in degrees.
     * @param lat2 Latitude of the second place, in degrees.
     * @param lon2 Longitude of the second place, in degrees.
     *
     * @return Angle in degrees; one degree is about 111 km on the ground.
     */
    static double arcDegrees(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double halfDeltaPhi = (phi2 - phi1) / 2.0;
        double halfDeltaLambda = Math.toRadians(lon2 - lon1) / 2.0;
        double haversine = Math.sin(halfDeltaPhi) * Math.sin(halfDeltaPhi)
            + Math.cos(phi1) * Math.cos(phi2)
              * Math.sin(halfDeltaLambda) * Math.sin(halfDeltaLambda);
        double angle = 2.0 * Math.asin(Math.min(1.0, Math.sqrt(haversine)));
        return Math.toDegrees(angle);
    }
}
