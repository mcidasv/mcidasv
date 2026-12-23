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

/**
 * An image laid out on a regular latitude/longitude grid, north at the top:
 * every column of pixels is one longitude and every row is one latitude,
 * evenly spaced. This is the layout a {@literal "WGS 84"} GeoTIFF describes
 * with nothing more than the position of one corner and the size of a pixel.
 *
 * <p>The bounds are the outer edges of the image, not the centers of the
 * outermost pixels. {@code east} is always greater than {@code west}; an
 * image that crosses the 180 degree meridian has an {@code east} above 180
 * (for example 150 to 210).
 */
public final class LatLonImage {

    private final BufferedImage image;

    private final double west;

    private final double east;

    private final double south;

    private final double north;

    private final boolean resampled;

    /**
     * @param image The pixels. Row 0 is the northernmost row, column 0 the
     * westernmost column.
     * @param west Longitude of the left edge of the image, in degrees.
     * @param east Longitude of the right edge, in degrees. Greater than
     * {@code west}.
     * @param south Latitude of the bottom edge, in degrees.
     * @param north Latitude of the top edge, in degrees. Greater than
     * {@code south}.
     * @param resampled {@code true} if the pixels were computed from another
     * image, {@code false} if {@code image} is the original capture.
     *
     * @throws IllegalArgumentException if the bounds are not numbers or are
     * not in the order described.
     */
    public LatLonImage(BufferedImage image, double west, double east,
                       double south, double north, boolean resampled)
    {
        // written so that a NaN bound fails the test as well
        if (!(east > west) || !(north > south)) {
            throw new IllegalArgumentException(
                "Bad image bounds: west " + west + ", east " + east
                + ", south " + south + ", north " + north);
        }
        this.image = image;
        this.west = west;
        this.east = east;
        this.south = south;
        this.north = north;
        this.resampled = resampled;
    }

    /** @return The pixels; row 0 is the northernmost row. */
    public BufferedImage getImage() {
        return image;
    }

    /** @return Longitude of the left edge, in degrees. */
    public double getWest() {
        return west;
    }

    /** @return Longitude of the right edge, in degrees (may exceed 180). */
    public double getEast() {
        return east;
    }

    /** @return Latitude of the bottom edge, in degrees. */
    public double getSouth() {
        return south;
    }

    /** @return Latitude of the top edge, in degrees. */
    public double getNorth() {
        return north;
    }

    /** @return Width of one pixel, in degrees of longitude. */
    public double getDegreesPerPixelX() {
        return (east - west) / image.getWidth();
    }

    /** @return Height of one pixel, in degrees of latitude. */
    public double getDegreesPerPixelY() {
        return (north - south) / image.getHeight();
    }

    /**
     * @return {@code true} if the pixels were computed from a capture that
     * was in some other map projection, {@code false} if the capture was
     * already on a latitude/longitude grid and is passed on untouched.
     */
    public boolean isResampled() {
        return resampled;
    }

    /**
     * Longitude of the center of a column of pixels.
     *
     * @param column Column number, 0 at the west edge.
     *
     * @return Longitude in degrees, in the range of {@link #getWest()} to
     * {@link #getEast()} (so possibly above 180).
     */
    public double longitudeOfColumn(int column) {
        return west + (column + 0.5) * getDegreesPerPixelX();
    }

    /**
     * Latitude of the center of a row of pixels.
     *
     * @param row Row number, 0 at the north edge.
     *
     * @return Latitude in degrees.
     */
    public double latitudeOfRow(int row) {
        return north - (row + 0.5) * getDegreesPerPixelY();
    }

    @Override public String toString() {
        return String.format(
            "[LatLonImage@%x: %d x %d, lon %.4f to %.4f, lat %.4f to %.4f, resampled=%s]",
            hashCode(), image.getWidth(), image.getHeight(),
            west, east, south, north, resampled);
    }
}
