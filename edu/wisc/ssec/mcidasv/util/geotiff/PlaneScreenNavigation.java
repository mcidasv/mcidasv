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

import java.awt.geom.Rectangle2D;

/**
 * Navigation for a capture of a flat map seen from straight above.
 *
 * <p>Such a display has two steps between a point of the image and a place
 * on the Earth:
 * <ol>
 *   <li>The map is a flat sheet with its own x and y coordinates
 *       ({@literal "plane coordinates"}). Seen from straight above, the part
 *       of the image that shows the map is a parallelogram of that sheet:
 *       moving a pixel to the right always moves the same distance and
 *       direction over the sheet, and the same for a pixel down. So three
 *       corners of the map area fix the position of every pixel.</li>
 *   <li>The map projection turns plane coordinates into latitude and
 *       longitude and back. That is the display's business, and is passed in
 *       as a {@link PlaneProjection}.</li>
 * </ol>
 *
 * <p>The map does not have to fill the image. Points of the image outside
 * the map area (a legend, a border) have no latitude and longitude.
 */
public final class PlaneScreenNavigation implements ScreenNavigation {

    /** The map projection: plane coordinates to and from latitude/longitude. */
    public interface PlaneProjection {

        /**
         * @param x Plane x coordinates. Not changed.
         * @param y Plane y coordinates. Not changed.
         * @param lat Receives the latitudes, in degrees; {@code NaN} where
         * the plane shows no part of the Earth.
         * @param lon Receives the longitudes, in degrees.
         */
        void planeToLatLon(double[] x, double[] y, double[] lat, double[] lon);

        /**
         * @param lat Latitudes, in degrees. Not changed.
         * @param lon Longitudes, in degrees. Not changed.
         * @param x Receives the plane x coordinates; {@code NaN} for a place
         * the projection does not show.
         * @param y Receives the plane y coordinates.
         */
        void latLonToPlane(double[] lat, double[] lon, double[] x, double[] y);
    }

    /** Part of the image that shows the map, in image pixels. */
    private final Rectangle2D mapArea;

    /** Plane coordinates (x, y) of the upper left corner of the map area. */
    private final double originX;
    private final double originY;

    /** Change in plane coordinates from the left edge of the map area to the right edge. */
    private final double acrossX;
    private final double acrossY;

    /** Change in plane coordinates from the top edge of the map area to the bottom edge. */
    private final double downX;
    private final double downY;

    private final PlaneProjection projection;

    /**
     * @param mapArea Part of the image that shows the map: position of its
     * upper left corner and its size, in image pixels.
     * @param upperLeft Plane coordinates (x, y) shown at the upper left
     * corner of the map area.
     * @param upperRight Plane coordinates shown at its upper right corner.
     * @param lowerLeft Plane coordinates shown at its lower left corner.
     * @param projection The map projection.
     *
     * @throws IllegalArgumentException if the map area is empty, or the
     * three corners are on one line (they would not span a plane).
     */
    public PlaneScreenNavigation(Rectangle2D mapArea, double[] upperLeft,
                                 double[] upperRight, double[] lowerLeft,
                                 PlaneProjection projection)
    {
        this.mapArea = mapArea;
        this.originX = upperLeft[0];
        this.originY = upperLeft[1];
        this.acrossX = upperRight[0] - upperLeft[0];
        this.acrossY = upperRight[1] - upperLeft[1];
        this.downX = lowerLeft[0] - upperLeft[0];
        this.downY = lowerLeft[1] - upperLeft[1];
        this.projection = projection;
        // written so that NaN fails as well
        if (!(mapArea.getWidth() > 0.0) || !(mapArea.getHeight() > 0.0)) {
            throw new IllegalArgumentException("Empty map area: " + mapArea);
        }
        if (!(Math.abs(determinant()) > 0.0)) {
            throw new IllegalArgumentException(
                "The corners of the map area do not span a plane");
        }
    }

    /**
     * The {@literal "across"} and {@literal "down"} edges as a 2 x 2 matrix
     * have this determinant. It is the area of the parallelogram they span
     * (negative if y runs upward on the plane and downward in the image,
     * which is the usual case), and zero if they are parallel.
     */
    private double determinant() {
        return acrossX * downY - downX * acrossY;
    }

    @Override public void screenToLatLon(double[] x, double[] y, double[] lat, double[] lon) {
        int count = x.length;
        double[] planeX = new double[count];
        double[] planeY = new double[count];
        boolean[] outside = new boolean[count];
        for (int i = 0; i < count; i++) {
            // fractions of the way across and down the map area: 0 at the
            // left/top edge, 1 at the right/bottom edge
            double across = (x[i] - mapArea.getX()) / mapArea.getWidth();
            double down = (y[i] - mapArea.getY()) / mapArea.getHeight();
            // NaN fails the comparisons and counts as outside
            outside[i] = !((across >= 0.0) && (across <= 1.0)
                && (down >= 0.0) && (down <= 1.0));
            if (outside[i]) {
                // any point of the map will do; the answer is thrown away
                across = 0.0;
                down = 0.0;
            }
            planeX[i] = originX + across * acrossX + down * downX;
            planeY[i] = originY + across * acrossY + down * downY;
        }
        projection.planeToLatLon(planeX, planeY, lat, lon);
        for (int i = 0; i < count; i++) {
            if (outside[i]) {
                lat[i] = Double.NaN;
                lon[i] = Double.NaN;
            }
        }
    }

    @Override public void latLonToScreen(double[] lat, double[] lon, double[] x, double[] y) {
        int count = lat.length;
        double[] planeX = new double[count];
        double[] planeY = new double[count];
        projection.latLonToPlane(lat, lon, planeX, planeY);
        double determinant = determinant();
        for (int i = 0; i < count; i++) {
            // Solve
            //   planeX - originX = across * acrossX + down * downX
            //   planeY - originY = across * acrossY + down * downY
            // for across and down (Cramer's rule for two equations).
            double fromOriginX = planeX[i] - originX;
            double fromOriginY = planeY[i] - originY;
            double across = (fromOriginX * downY - downX * fromOriginY) / determinant;
            double down = (acrossX * fromOriginY - fromOriginX * acrossY) / determinant;
            boolean inside = (across >= 0.0) && (across <= 1.0)
                && (down >= 0.0) && (down <= 1.0);
            if (inside) {
                x[i] = mapArea.getX() + across * mapArea.getWidth();
                y[i] = mapArea.getY() + down * mapArea.getHeight();
            } else {
                x[i] = Double.NaN;
                y[i] = Double.NaN;
            }
        }
    }
}
