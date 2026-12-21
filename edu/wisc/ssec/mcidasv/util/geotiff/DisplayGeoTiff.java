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

import java.awt.Component;
import java.awt.Point;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;

import javax.swing.SwingUtilities;

import javax.media.j3d.Canvas3D;
import javax.media.j3d.Transform3D;

import ucar.unidata.view.geoloc.MapProjectionDisplay;
import ucar.unidata.view.geoloc.NavigatedDisplay;

import visad.CoordinateSystem;
import visad.DisplayRenderer;
import visad.VisADException;
import visad.java3d.DisplayRendererJ3D;

/**
 * Saves a captured image of a map display as a GeoTIFF file.
 *
 * <p>This is the part that talks to the live display. It finds out where the
 * map is in the captured image and how the display turns positions on the
 * map into latitude and longitude, and hands that to
 * {@link LatLonResampler} and {@link GeoTiffWriter}, which do the work and
 * have no need of a display.
 */
public final class DisplayGeoTiff {

    /**
     * Height (display z coordinate) of the sheet the map is drawn on: the
     * bottom of the display box, where map lines and images are drawn unless
     * the user moves them. It only matters in perspective view, where things
     * drawn higher up look larger.
     */
    private static final double MAP_SHEET_Z = -1.0;

    /**
     * The corners of the canvas are used to work out which part of the map
     * sheet the image shows, assuming every pixel covers the same amount of
     * the sheet. That is checked at two more points, which must be where the
     * corners predict to within this fraction of the size of the view.
     */
    private static final double FLAT_VIEW_TOLERANCE = 1.0e-4;

    /** Rows, and columns, in the matrices 3D graphics uses for its transforms. */
    private static final int MATRIX_SIZE = 4;

    private static final String MESSAGE_SEEN_FROM_THE_SIDE =
        "The map is seen from the side, so its image cannot be placed on a "
        + "map. Choose View > Viewpoint > Top in the display's menu bar and "
        + "try again.";

    private DisplayGeoTiff() {
        // static methods only
    }

    /**
     * Save an image of a map display as a GeoTIFF file.
     *
     * @param image The captured image.
     * @param mapArea The part of {@code image} that shows the display's
     * canvas: position of its upper left corner and its size, in image
     * pixels. See {@link #canvasAreaInComponentImage} and
     * {@link #canvasAreaInCanvasImage}.
     * @param display The display the image was captured from. It must not
     * have been moved or zoomed since.
     * @param file File to write. Replaced if it exists.
     *
     * @return What was written.
     *
     * @throws NotNavigableException if the image cannot be placed on the
     * Earth. The message says why, in words meant for the user.
     * @throws IOException if the file cannot be written.
     */
    public static LatLonImage write(BufferedImage image, Rectangle2D mapArea,
                                    NavigatedDisplay display, File file)
        throws NotNavigableException, IOException
    {
        ScreenNavigation navigation = navigationFor(display, mapArea);
        LatLonImage geoImage = LatLonResampler.resample(image, navigation);
        GeoTiffWriter.write(geoImage, file);
        return geoImage;
    }

    /**
     * Where the display's canvas is in an image of a component that contains
     * it (a screen capture of the view's panel, say).
     *
     * @param display The display.
     * @param captured The component the image shows.
     * @param imageWidth Width of the image, in pixels. The image may have
     * been scaled, so this need not be the width of the component.
     * @param imageHeight Height of the image, in pixels.
     *
     * @return Upper left corner and size of the canvas, in image pixels.
     *
     * @throws NotNavigableException if the display has no canvas.
     */
    public static Rectangle2D canvasAreaInComponentImage(NavigatedDisplay display,
                                                         Component captured,
                                                         int imageWidth, int imageHeight)
        throws NotNavigableException
    {
        Canvas3D canvas = canvasOf(display);
        // in the component's own units, which are not screen pixels on a
        // high resolution screen
        Point canvasCorner = SwingUtilities.convertPoint(canvas, 0, 0, captured);
        Rectangle2D canvasInComponent = new Rectangle2D.Double(
            canvasCorner.x, canvasCorner.y, canvas.getWidth(), canvas.getHeight());
        return scale(canvasInComponent,
            (double) imageWidth / captured.getWidth(),
            (double) imageHeight / captured.getHeight());
    }

    /**
     * Where the display's canvas is in an image that was read from the
     * canvas itself, as scripts do, and perhaps resized afterwards.
     *
     * <p>Such an image starts at the upper left corner of the canvas and
     * has one pixel for each pixel of the canvas. It can be smaller than the
     * canvas: on a high resolution screen the canvas has more pixels than
     * the size the image was made at, unless Java was started with the
     * matching {@code sun.java2d.uiScale}. The image then shows the upper
     * left part of the display, and the area returned here reaches beyond
     * the image.
     *
     * @param display The display.
     * @param captureWidth Width of the image as it was read from the canvas,
     * in pixels.
     * @param captureHeight Height of the image as it was read.
     * @param imageWidth Width of the image now, after any resizing.
     * @param imageHeight Height of the image now.
     *
     * @return Upper left corner and size of the canvas, in pixels of the
     * image as it is now.
     *
     * @throws NotNavigableException if the display has no canvas.
     */
    public static Rectangle2D canvasAreaInCanvasImage(NavigatedDisplay display,
                                                      int captureWidth, int captureHeight,
                                                      int imageWidth, int imageHeight)
        throws NotNavigableException
    {
        double[] canvasSize = canvasSizeInPixels(canvasOf(display));
        Rectangle2D canvasInCapture =
            new Rectangle2D.Double(0.0, 0.0, canvasSize[0], canvasSize[1]);
        return scale(canvasInCapture,
            (double) imageWidth / captureWidth,
            (double) imageHeight / captureHeight);
    }

    /**
     * @param area A rectangle.
     * @param scaleX Factor for its x position and width.
     * @param scaleY Factor for its y position and height.
     *
     * @return The rectangle as it is after stretching the plane it is on,
     * about the origin, by those factors.
     */
    static Rectangle2D scale(Rectangle2D area, double scaleX, double scaleY) {
        return new Rectangle2D.Double(area.getX() * scaleX, area.getY() * scaleY,
            area.getWidth() * scaleX, area.getHeight() * scaleY);
    }

    /**
     * Work out the latitude and longitude of every point of an image of a
     * map display.
     *
     * @param display The display.
     * @param mapArea The part of the image that shows the display's canvas,
     * in image pixels.
     *
     * @return The navigation of the image.
     *
     * @throws NotNavigableException if this is not a flat map seen in a way
     * that lets every pixel be placed on it.
     */
    public static ScreenNavigation navigationFor(NavigatedDisplay display, Rectangle2D mapArea)
        throws NotNavigableException
    {
        if (!(display instanceof MapProjectionDisplay)) {
            throw new NotNavigableException(
                "A GeoTIFF can only be made from a map display, not from a "
                + "globe display. Switch the display to a map projection "
                + "and try again.");
        }
        CoordinateSystem latLonToDisplay = display.getDisplayCoordinateSystem();
        if (latLonToDisplay == null) {
            throw new NotNavigableException(
                "This display has no map projection, so its image cannot be "
                + "saved as a GeoTIFF.");
        }

        // where on the map sheet are the corners of the canvas? Positions on
        // the canvas are given as fractions: 0 at the left or top edge, 1 at
        // the right or bottom edge.
        double[] displayToClip = displayToClipMatrix(display);
        double[] upperLeft = mapSheetPointAt(displayToClip, 0.0, 0.0);
        double[] upperRight = mapSheetPointAt(displayToClip, 1.0, 0.0);
        double[] lowerLeft = mapSheetPointAt(displayToClip, 0.0, 1.0);
        double[] lowerRight = mapSheetPointAt(displayToClip, 1.0, 1.0);
        double[] middle = mapSheetPointAt(displayToClip, 0.5, 0.5);
        if ((upperLeft == null) || (upperRight == null) || (lowerLeft == null)
            || (lowerRight == null) || (middle == null))
        {
            throw new NotNavigableException(MESSAGE_SEEN_FROM_THE_SIDE);
        }

        // Three corners fix the position of every pixel if all pixels cover
        // the same amount of the map sheet. That holds unless the display
        // is tilted while in perspective view (near things look larger);
        // the fourth corner and the middle show whether it does.
        boolean flat =
            isWhereCornersPredict(upperLeft, upperRight, lowerLeft, 1.0, 1.0, lowerRight)
            && isWhereCornersPredict(upperLeft, upperRight, lowerLeft, 0.5, 0.5, middle);
        if (!flat) {
            throw new NotNavigableException(
                "The display is tilted and in perspective view, so its image "
                + "cannot be placed on a map. Choose View > Viewpoint > Top "
                + "in the display's menu bar, or turn off Perspective View in "
                + "the same menu, and try again.");
        }

        try {
            return new PlaneScreenNavigation(mapArea, upperLeft, upperRight, lowerLeft,
                new DisplayProjection(latLonToDisplay));
        } catch (IllegalArgumentException e) {
            // the corners are on one line
            throw new NotNavigableException(MESSAGE_SEEN_FROM_THE_SIDE);
        }
    }

    /**
     * Is a point of the map sheet where three corners of the view say it
     * should be?
     *
     * @param upperLeft Map sheet position (x, y) seen at the upper left
     * corner of the view.
     * @param upperRight Position seen at the upper right corner.
     * @param lowerLeft Position seen at the lower left corner.
     * @param across How far across the view the point is: 0 at the left
     * edge, 1 at the right edge.
     * @param down How far down the view the point is: 0 at the top edge,
     * 1 at the bottom edge.
     * @param actual The position really seen there.
     *
     * @return {@code true} if it is, to within
     * {@link #FLAT_VIEW_TOLERANCE} of the size of the view.
     */
    static boolean isWhereCornersPredict(double[] upperLeft, double[] upperRight,
                                         double[] lowerLeft, double across, double down,
                                         double[] actual)
    {
        double acrossX = upperRight[0] - upperLeft[0];
        double acrossY = upperRight[1] - upperLeft[1];
        double downX = lowerLeft[0] - upperLeft[0];
        double downY = lowerLeft[1] - upperLeft[1];
        double predictedX = upperLeft[0] + across * acrossX + down * downX;
        double predictedY = upperLeft[1] + across * acrossY + down * downY;
        double error = Math.hypot(actual[0] - predictedX, actual[1] - predictedY);
        double sizeOfView = Math.hypot(acrossX, acrossY) + Math.hypot(downX, downY);
        // written so that NaN fails
        return error <= FLAT_VIEW_TOLERANCE * sizeOfView;
    }

    /**
     * The transform the display is drawn with.
     *
     * <p>To draw, Java 3D takes each point through two steps. First the
     * display's own transform (VisAD's {@literal "projection matrix"}, which
     * holds the zooming, panning and rotating the user has done) takes
     * display coordinates to Java 3D's {@literal "virtual world"}. Then the
     * view's projection takes the virtual world to clip coordinates, in
     * which the picture on the canvas runs from -1 at the left edge to +1 at
     * the right edge, and from -1 at the bottom edge to +1 at the top edge,
     * whatever the size of the canvas in pixels.
     *
     * <p>Using clip coordinates rather than pixel positions avoids having to
     * know how many pixels the canvas has, which is not its width in
     * component units on a high resolution screen.
     *
     * @param display The display.
     *
     * @return The 4 x 4 matrix that takes display coordinates to clip
     * coordinates, row after row: the number in row r, column c (both
     * counted from 0) is at index 4 * r + c.
     *
     * @throws NotNavigableException if the display does not draw on a Java
     * 3D canvas.
     */
    private static double[] displayToClipMatrix(NavigatedDisplay display)
        throws NotNavigableException
    {
        Canvas3D canvas = canvasOf(display);
        DisplayRendererJ3D renderer =
            (DisplayRendererJ3D) display.getDisplay().getDisplayRenderer();

        Transform3D displayToWorld = new Transform3D();
        renderer.getTrans().getTransform(displayToWorld);
        Transform3D worldToClip = new Transform3D();
        Transform3D worldToClipRightEye = new Transform3D();    // stereo only
        canvas.getVworldProjection(worldToClip, worldToClipRightEye);

        // "first to the world, then to clip"; with matrices the step done
        // first is written last
        Transform3D displayToClip = new Transform3D(worldToClip);
        displayToClip.mul(displayToWorld);
        double[] matrix = new double[MATRIX_SIZE * MATRIX_SIZE];
        displayToClip.get(matrix);
        return matrix;
    }

    /**
     * Which point of the map sheet is drawn at a position on the canvas?
     *
     * <p>A point (x, y, z) in display coordinates is drawn where the matrix
     * {@code m} puts it. With four numbers per row of the matrix:
     * <pre>
     *   X = m00 x + m01 y + m02 z + m03
     *   Y = m10 x + m11 y + m12 z + m13
     *   W = m30 x + m31 y + m32 z + m33
     *   clip x = X / W,   clip y = Y / W
     * </pre>
     * (W is 1 in parallel view; in perspective view it grows with distance
     * from the eye, which is what makes distant things small. The third row
     * of the matrix gives the depth, which does not matter here.)
     *
     * <p>Here the clip position is known and so is z, the height of the map
     * sheet. Multiplying out {@code X = clipX * W} and {@code Y = clipY * W}
     * leaves two equations in the two unknowns x and y:
     * <pre>
     *   (m00 - clipX m30) x + (m01 - clipX m31) y = clipX (m32 z + m33) - (m02 z + m03)
     *   (m10 - clipY m30) x + (m11 - clipY m31) y = clipY (m32 z + m33) - (m12 z + m13)
     * </pre>
     *
     * @param m Matrix from display to clip coordinates, see
     * {@link #displayToClipMatrix}.
     * @param across Position on the canvas: 0 at the left edge, 1 at the
     * right edge.
     * @param down Position on the canvas: 0 at the top edge, 1 at the bottom
     * edge.
     *
     * @return Display coordinates (x, y) of that point of the map sheet, or
     * {@code null} if there is none (the sheet is seen exactly edge on).
     */
    static double[] mapSheetPointAt(double[] m, double across, double down) {
        double clipX = 2.0 * across - 1.0;
        double clipY = 1.0 - 2.0 * down;
        double z = MAP_SHEET_Z;

        // names: row and column of the matrix, e.g. m[4 * 1 + 3] is m13
        double wFromZ = m[4 * 3 + 2] * z + m[4 * 3 + 3];
        double a = m[4 * 0 + 0] - clipX * m[4 * 3 + 0];
        double b = m[4 * 0 + 1] - clipX * m[4 * 3 + 1];
        double e = clipX * wFromZ - (m[4 * 0 + 2] * z + m[4 * 0 + 3]);
        double c = m[4 * 1 + 0] - clipY * m[4 * 3 + 0];
        double d = m[4 * 1 + 1] - clipY * m[4 * 3 + 1];
        double f = clipY * wFromZ - (m[4 * 1 + 2] * z + m[4 * 1 + 3]);

        // a x + b y = e and c x + d y = f, solved by Cramer's rule
        double determinant = a * d - b * c;
        double x = (e * d - b * f) / determinant;
        double y = (a * f - e * c) / determinant;
        // a zero determinant gives infinities or NaN, which fail this test
        boolean found = (Math.abs(x) <= Double.MAX_VALUE) && (Math.abs(y) <= Double.MAX_VALUE);
        return found ? new double[] { x, y } : null;
    }

    /**
     * @param display A display.
     *
     * @return The canvas it draws on.
     *
     * @throws NotNavigableException if it does not draw on a Java 3D canvas.
     */
    private static Canvas3D canvasOf(NavigatedDisplay display) throws NotNavigableException {
        DisplayRenderer renderer = display.getDisplay().getDisplayRenderer();
        if (renderer instanceof DisplayRendererJ3D) {
            Canvas3D canvas = ((DisplayRendererJ3D) renderer).getCanvas();
            if (canvas != null) {
                return canvas;
            }
        }
        throw new NotNavigableException(
            "This kind of display cannot be saved as a GeoTIFF.");
    }

    /**
     * Size of a canvas in real screen pixels. On a high resolution screen
     * (a Retina display, or Windows with display scaling) a component's
     * width and height are in larger units, and the canvas has two or more
     * screen pixels for each.
     *
     * @param canvas A canvas.
     *
     * @return Its width and height, in screen pixels.
     */
    private static double[] canvasSizeInPixels(Canvas3D canvas) {
        return new double[] {
            canvas.getWidth() * canvas.getXscale(),
            canvas.getHeight() * canvas.getYscale()
        };
    }

    /**
     * The display's own conversion between positions on the map sheet and
     * latitude/longitude, as used for the cursor readout.
     */
    private static final class DisplayProjection implements PlaneScreenNavigation.PlaneProjection {

        /**
         * Converts (latitude, longitude, altitude) to display (x, y, z)
         * with {@code toReference}, and back with {@code fromReference}.
         * Both change the arrays they are given, so they get copies.
         */
        private final CoordinateSystem latLonToDisplay;

        DisplayProjection(CoordinateSystem latLonToDisplay) {
            this.latLonToDisplay = latLonToDisplay;
        }

        @Override public void planeToLatLon(double[] x, double[] y, double[] lat, double[] lon) {
            double[] z = new double[x.length];
            Arrays.fill(z, MAP_SHEET_Z);
            try {
                double[][] latLonAlt =
                    latLonToDisplay.fromReference(new double[][] { x.clone(), y.clone(), z });
                System.arraycopy(latLonAlt[0], 0, lat, 0, lat.length);
                System.arraycopy(latLonAlt[1], 0, lon, 0, lon.length);
            } catch (VisADException e) {
                throw new IllegalStateException(
                    "The display could not convert map positions to latitude and longitude", e);
            }
        }

        @Override public void latLonToPlane(double[] lat, double[] lon, double[] x, double[] y) {
            // altitude zero; only x and y of the answer are used
            double[] altitude = new double[lat.length];
            try {
                double[][] xyz =
                    latLonToDisplay.toReference(new double[][] { lat.clone(), lon.clone(), altitude });
                System.arraycopy(xyz[0], 0, x, 0, x.length);
                System.arraycopy(xyz[1], 0, y, 0, y.length);
            } catch (VisADException e) {
                throw new IllegalStateException(
                    "The display could not convert latitude and longitude to map positions", e);
            }
        }
    }
}
