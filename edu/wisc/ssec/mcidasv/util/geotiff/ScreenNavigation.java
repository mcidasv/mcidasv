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

/**
 * Says where on Earth each point of a captured map image is, and the other
 * way around.
 *
 * <p>Image positions are in pixels, measured from the upper left corner of
 * the image, x to the right and y down. They are continuous: the upper left
 * pixel covers 0 to 1 in x and y, and its center is at (0.5, 0.5).
 * Latitudes and longitudes are in degrees, north and east positive. A
 * longitude may be given in any 360 degree range (-180 to 180, 0 to 360).
 *
 * <p>Both methods work on arrays of points and store their answers in arrays
 * supplied by the caller, so a whole row of an image can be converted with
 * one call. Where there is no answer (a point of the image that shows empty
 * space next to the Earth, a place that is not on the image) both output
 * values are {@code NaN}.
 */
public interface ScreenNavigation {

    /**
     * Find the latitude and longitude shown at positions in the image.
     *
     * @param x Image x positions, in pixels. Not changed.
     * @param y Image y positions, in pixels. Not changed.
     * @param lat Receives the latitudes, in degrees.
     * @param lon Receives the longitudes, in degrees.
     */
    void screenToLatLon(double[] x, double[] y, double[] lat, double[] lon);

    /**
     * Find the positions in the image that show the given places.
     *
     * @param lat Latitudes, in degrees. Not changed.
     * @param lon Longitudes, in degrees. Not changed.
     * @param x Receives the image x positions, in pixels.
     * @param y Receives the image y positions, in pixels.
     */
    void latLonToScreen(double[] lat, double[] lon, double[] x, double[] y);
}
