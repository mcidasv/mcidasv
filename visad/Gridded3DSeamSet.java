//
// Gridded3DSeamSet.java
//

/*
VisAD system for interactive analysis and visualization of numerical
data.  Copyright (C) 1996 - 2023 Bill Hibbard, Curtis Rueden, Tom
Rink, Dave Glowacki, Steve Emmerson, Tom Whittaker, Don Murray, and
Tommy Jasmin.

This library is free software; you can redistribute it and/or
modify it under the terms of the GNU Library General Public
License as published by the Free Software Foundation; either
version 2 of the License, or (at your option) any later version.

This library is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
Library General Public License for more details.

You should have received a copy of the GNU Library General Public
License along with this library; if not, write to the Free
Software Foundation, Inc., 59 Temple Place - Suite 330, Boston,
MA 02111-1307, USA
*/

package visad;

/**
   Gridded3DSeamSet is a Gridded3DSet of locations in a display, with
   manifold dimension 2, whose grid reaches across a seam of a map
   projection defined by a display-side CoordinateSystem. A grid box
   with corners on both sides of a seam covers the display from one
   side of the seam to the other, so a location in the box that is
   interpolated from its corners in the display can be anywhere in
   between, and a contour line through the box is drawn across the
   display. Here the locations in such boxes are interpolated on the
   other side of the CoordinateSystem instead (in latitude and
   longitude, say) and then transformed to the display, which puts
   each of them on its own side of the seam
   [McIDAS-V Inquiry 3199].<P>
*/
public class Gridded3DSeamSet extends Gridded3DSet {

  /** a grid box is taken to be on a seam when the middle of its
      corners, taken through the display-side CoordinateSystem, lands
      further than this fraction of the size of the box from the middle
      of its corners in the display; that is a quarter or more for a
      box on a seam, and next to nothing for any other */
  private final static double SEAM_TEST = 0.125;

  /** the display-side CoordinateSystem */
  private final CoordinateSystem seam_sys;

  /** the samples on the other side of seam_sys; these may be shared
      with a cache, so they are only read */
  private final float[][] seam_values;

  /** for each of seam_values, the size of a full turn if it is an
      angle and zero if it is not */
  private final double[] seam_turns;

  /** whether each grid box is on a seam, LengthX - 1 to a row */
  private final boolean[] seam_boxes;

  private Gridded3DSeamSet(Gridded3DSet set, float[][] samples,
                           CoordinateSystem coord_sys, float[][] values,
                           double[] turns, boolean[] boxes)
          throws VisADException {
    super(set.getType(), samples, set.LengthX, set.LengthY,
          set.getCoordinateSystem(), set.getSetUnits(), set.getSetErrors(),
          false);
    seam_sys = coord_sys;
    seam_values = values;
    seam_turns = turns;
    seam_boxes = boxes;
  }

  /** return a Gridded3DSeamSet with the samples of the given Set if
      that is a Gridded3DSet of display locations with manifold
      dimension 2, and any of its grid boxes is on a seam of the given
      display-side CoordinateSystem; otherwise return the given Set */
  public static Set make(Set set, CoordinateSystem coord_sys)
         throws VisADException {
    if (set == null || set.getClass() != Gridded3DSet.class ||
        coord_sys == null ||
        coord_sys instanceof SphericalCoordinateSystem ||
        coord_sys instanceof CylindricalCoordinateSystem) {
      return set;
    }
    Gridded3DSet grid = (Gridded3DSet) set;
    if (grid.getManifoldDimension() != 2) return set;
    int nx = grid.LengthX;
    int ny = grid.LengthY;
    float[][] samples = grid.getSamples(false);
    if (nx < 2 || ny < 2 || samples == null) return set;

    float[][] values = coord_sys.fromReference(Set.copyFloats(samples));
    double[] turns = VisADLineArray.seamTurns(coord_sys);

    // the middle of the corners of each box on the other side of
    // the CoordinateSystem, and where the display has that
    int nboxes = (nx - 1) * (ny - 1);
    float[][] mids = new float[3][nboxes];
    int box = 0;
    for (int j=0; j<ny-1; j++) {
      for (int i=0; i<nx-1; i++) {
        int s = nx * j + i;
        for (int k=0; k<3; k++) {
          double v = values[k][s];
          mids[k][box] = (float) (v + 0.25 *
            (shortWay(values[k][s + 1] - v, turns[k]) +
             shortWay(values[k][s + nx] - v, turns[k]) +
             shortWay(values[k][s + nx + 1] - v, turns[k])));
        }
        box++;
      }
    }
    mids = coord_sys.toReference(mids);

    boolean[] boxes = null;
    box = 0;
    for (int j=0; j<ny-1; j++) {
      for (int i=0; i<nx-1; i++) {
        int s = nx * j + i;
        double mm = 0.0;
        // squares of the sides and the diagonals
        double d01 = 0.0;
        double d02 = 0.0;
        double d03 = 0.0;
        double d12 = 0.0;
        double d13 = 0.0;
        double d23 = 0.0;
        for (int k=0; k<3; k++) {
          double c0 = samples[k][s];
          double c1 = samples[k][s + 1];
          double c2 = samples[k][s + nx];
          double c3 = samples[k][s + nx + 1];
          double m = mids[k][box] - 0.25 * (c0 + c1 + c2 + c3);
          mm += m * m;
          d01 += (c1 - c0) * (c1 - c0);
          d02 += (c2 - c0) * (c2 - c0);
          d03 += (c3 - c0) * (c3 - c0);
          d12 += (c2 - c1) * (c2 - c1);
          d13 += (c3 - c1) * (c3 - c1);
          d23 += (c3 - c2) * (c3 - c2);
        }
        double size = Math.max(Math.max(d01, d02),
                               Math.max(Math.max(d03, d12),
                                        Math.max(d13, d23)));
        // false if any corner is missing
        if (mm > SEAM_TEST * SEAM_TEST * size) {
          if (boxes == null) boxes = new boolean[nboxes];
          boxes[box] = true;
        }
        box++;
      }
    }
    if (boxes == null) return set;
    return new Gridded3DSeamSet(grid, samples, coord_sys, values, turns,
                                boxes);
  }

  /** the given difference between two values, taken the short way
      round if they are angles with the given size of a full turn */
  private static double shortWay(double step, double turn) {
    return (turn > 0.0) ? step - turn * Math.rint(step / turn) : step;
  }

  /** transform an array of non-integer grid coordinates to an array
      of values in R^DomainDimension, as Gridded3DSet does except in
      grid boxes on a seam */
  public float[][] gridToValue(float[][] grid, boolean altFormat)
         throws VisADException {
    if (altFormat) {
      float[][] value = gridToValue(grid, false);
      int length = value[0].length;
      float[] alt = new float[3 * length];
      for (int i=0; i<length; i++) {
        alt[3 * i] = value[0][i];
        alt[3 * i + 1] = value[1][i];
        alt[3 * i + 2] = value[2][i];
      }
      return new float[][] {alt};
    }

    float[][] value = super.gridToValue(grid, false);
    int length = value[0].length;

    // the locations in boxes on a seam
    int[] where = null;
    int n = 0;
    for (int i=0; i<length; i++) {
      float gx = grid[0][i];
      float gy = grid[1][i];
      // false if missing
      if (!(gx >= -0.5 && gy >= -0.5 &&
            gx <= LengthX - 0.5 && gy <= LengthY - 0.5)) continue;
      int igx = Math.max(0, Math.min(LengthX - 2, (int) gx));
      int igy = Math.max(0, Math.min(LengthY - 2, (int) gy));
      if (!seam_boxes[(LengthX - 1) * igy + igx]) continue;
      if (where == null) where = new int[length];
      where[n++] = i;
    }
    if (n == 0) return value;

    // the same triangles and weights as Gridded3DSet.gridToValue()
    float[][] es = new float[3][n];
    for (int q=0; q<n; q++) {
      float gx = grid[0][where[q]];
      float gy = grid[1][where[q]];
      int igx = Math.max(0, Math.min(LengthX - 2, (int) gx));
      int igy = Math.max(0, Math.min(LengthY - 2, (int) gy));
      int s00 = LengthX * igy + igx;
      int s10 = s00 + 1;
      int s01 = s00 + LengthX;
      int s11 = s01 + 1;
      boolean lower = (gx + gy - igx - igy - 1 <= 0);
      int from = lower ? s00 : s11;
      int a = lower ? s10 : s01;
      int b = lower ? s01 : s10;
      double wa = lower ? gx - igx : 1 + igx - gx;
      double wb = lower ? gy - igy : 1 + igy - gy;
      for (int k=0; k<3; k++) {
        double v = seam_values[k][from];
        es[k][q] = (float) (v +
          wa * shortWay(seam_values[k][a] - v, seam_turns[k]) +
          wb * shortWay(seam_values[k][b] - v, seam_turns[k]));
      }
    }
    float[][] ps = seam_sys.toReference(es);
    for (int q=0; q<n; q++) {
      value[0][where[q]] = ps[0][q];
      value[1][where[q]] = ps[1][q];
      value[2][where[q]] = ps[2][q];
    }
    return value;
  }

}
