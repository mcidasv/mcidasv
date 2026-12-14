//
// VisADLineArray.java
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
   VisADLineArray stands in for j3d.LineArray
   and is Serializable.<P>
*/
public class VisADLineArray extends VisADGeometryArray {

  /**
   * Merge an array of VisADLineArrays into a single VisADLineArray.
   * @param  arrays  array of VisADLineArrays (may be null)
   * @return a single VisADLineArray with all the info of arrays.
   *         returns null if input is null.
   */
  public static VisADLineArray merge(VisADLineArray[] arrays)
         throws VisADException {
    if (arrays == null || arrays.length == 0) return null;
    VisADLineArray array = new VisADLineArray();
    merge(arrays, array);
/*
    int n = arrays.length;
    int count = 0;
    boolean color_flag = (arrays[0].colors != null);
    for (int i=0; i<n; i++) {
      count += arrays[i].vertexCount;
      if (color_flag != (arrays[i].colors != null)) {
        throw new DisplayException("VisADLineArray.merge: formats don't match");
      }
    }
    float[] coordinates = new float[3 * count];
    byte[] colors = null;
    if (color_flag) {
      colors = new byte[3 * count];
    }
    int k = 0;
    int m = 0;
    for (int i=0; i<n; i++) {
      float[] c = arrays[i].coordinates;
      for (int j=0; j<3*arrays[i].vertexCount; j++) {
        coordinates[k++] = c[j];
      }
      if (color_flag) {
        byte[] b = arrays[i].colors;
        for (int j=0; j<3*arrays[i].vertexCount; j++) {
          colors[m++] = b[j];
        }
      }
    }
    VisADLineArray array = new VisADLineArray();
    array.vertexCount = count;
    array.coordinates = coordinates;
    array.colors = colors;
    array.vertexFormat = arrays[0].vertexFormat;
*/
    return array;
  }

  public VisADGeometryArray adjustLongitude(DataRenderer renderer)
         throws VisADException {
    float[] lons = getLongitudes(renderer);
    if (any_longitude_rotate) {
      VisADLineArray array = new VisADLineArray();
      array.vertexCount = vertexCount;
      array.coordinates = coordinates;
      array.colors = colors;
      return array;
    }
    else {
      return this;
    }
  }


  /** a vector is looked at more closely when the middle of its path,
      taken through the display-side CoordinateSystem, lands further
      than this fraction of its length from its own middle */
  private final static double SEAM_TEST = 0.25;

  /** number of parts a path is divided into at each step of the
      search for a seam, and the number of steps */
  private final static int SEAM_PARTS = 8;
  private final static int SEAM_STEPS = 8;

  /** a vector is cut only if the two vectors that replace it are
      together shorter than this fraction of its length */
  private final static double SEAM_CUT = 0.95;

  /** cut any vectors crossing seams of map projections, defined by
      display-side CoordinateSystems, into a vector up to the seam
      and a vector on from it [McIDAS-V Inquiry 3199] */
  public VisADGeometryArray adjustSeam(DataRenderer renderer)
         throws VisADException {
    CoordinateSystem coord_sys = renderer.getDisplayCoordinateSystem();
    if (coord_sys == null || 
        coord_sys instanceof SphericalCoordinateSystem ||
        coord_sys instanceof CylindricalCoordinateSystem ||
        coordinates == null) {
      return this;
    }

    int len = coordinates.length / 3;

    // WLH 15 March 2000
    if (len < 6) return this;

    int nseg = len / 2;
    int[] firsts = new int[nseg];
    for (int i=0; i<nseg; i++) firsts[i] = 2 * i;
    float[][] cuts = findSeamCuts(coord_sys, coordinates, firsts, nseg);
    if (cuts == null) return this;

    int ncut = 0;
    for (int i=0; i<nseg; i++) {
      if (cuts[i] != null) ncut++;
    }
    int color_length = 0;
    if (colors != null) {
      color_length = 3;
      if (colors.length != coordinates.length) color_length = 4;
    }

    // each vector that is cut becomes two
    float[] coords = new float[6 * (nseg + ncut)];
    byte[] cols = null;
    if (colors != null) cols = new byte[2 * color_length * (nseg + ncut)];
    int ki = 0;
    int kj = 0;
    for (int i=0; i<nseg; i++) {
      int ci = 6 * i;
      int cj = 2 * color_length * i;
      float[] cut = cuts[i];
      if (cut == null) {
        System.arraycopy(coordinates, ci, coords, ki, 6);
        ki += 6;
        if (colors != null) {
          System.arraycopy(colors, cj, cols, kj, 2 * color_length);
          kj += 2 * color_length;
        }
      }
      else {
        // first vertex to the near side of the seam
        System.arraycopy(coordinates, ci, coords, ki, 3);
        System.arraycopy(cut, 0, coords, ki + 3, 3);
        // far side of the seam to second vertex
        System.arraycopy(cut, 4, coords, ki + 6, 3);
        System.arraycopy(coordinates, ci + 3, coords, ki + 9, 3);
        ki += 12;
        if (colors != null) {
          int cj2 = cj + color_length;
          System.arraycopy(colors, cj, cols, kj, color_length);
          mixColors(colors, cj, cj2, color_length, cut[3],
                    cols, kj + color_length);
          mixColors(colors, cj, cj2, color_length, cut[7],
                    cols, kj + 2 * color_length);
          System.arraycopy(colors, cj2, cols, kj + 3 * color_length,
                           color_length);
          kj += 4 * color_length;
        }
      }
    }

    VisADLineArray array = new VisADLineArray();
    array.vertexCount = ki / 3;
    array.coordinates = coords;
    array.colors = cols;
    return array;
  }

  /** stop any vectors crossing seams of map projections, defined by
      display-side CoordinateSystems, on the near side of the seam, so
      there are as many vectors as before; this is for vectors drawn
      from a location toward another that may be across a seam, such
      as the pieces of a contour line on either side of its label,
      however few they are [McIDAS-V Inquiry 3199] */
  public VisADLineArray stopAtSeam(DataRenderer renderer)
         throws VisADException {
    CoordinateSystem coord_sys = renderer.getDisplayCoordinateSystem();
    if (coord_sys == null ||
        coord_sys instanceof SphericalCoordinateSystem ||
        coord_sys instanceof CylindricalCoordinateSystem ||
        coordinates == null) {
      return this;
    }

    int nseg = coordinates.length / 6;
    if (nseg == 0) return this;
    int[] firsts = new int[nseg];
    for (int i=0; i<nseg; i++) firsts[i] = 2 * i;
    float[][] cuts = findSeamCuts(coord_sys, coordinates, firsts, nseg);
    if (cuts == null) return this;

    int color_length = 0;
    if (colors != null) {
      color_length = 3;
      if (colors.length != coordinates.length) color_length = 4;
    }
    VisADLineArray array = new VisADLineArray();
    array.vertexCount = vertexCount;
    array.coordinates = (float[]) coordinates.clone();
    if (colors != null) array.colors = (byte[]) colors.clone();
    for (int i=0; i<nseg; i++) {
      if (cuts[i] == null) continue;
      System.arraycopy(cuts[i], 0, array.coordinates, 6 * i + 3, 3);
      if (colors != null) {
        int cj = 2 * color_length * i;
        mixColors(colors, cj, cj + color_length, color_length, cuts[i][3],
                  array.colors, cj + color_length);
      }
    }
    return array;
  }

  /** find the vectors that cross a seam of a display-side
      CoordinateSystem and where to cut them; firsts holds the index
      of the first vertex of each of the nseg vectors, the second
      vertex being the one after it; return null if no vector is to
      be cut, otherwise an array with null for each vector to leave
      alone and, for each vector to cut, the x, y and z of where the
      part from its first vertex stops and how far along the vector
      that is (0 to 1), then the same four values for where the part
      to its second vertex starts */
  static float[][] findSeamCuts(CoordinateSystem coord_sys,
                                float[] coordinates, int[] firsts,
                                int nseg)
         throws VisADException {
    int len = coordinates.length / 3;
    double[][] cs = new double[3][len];
    int j = 0;
    for (int i=0; i<len; i++) {
      cs[0][i] = coordinates[j++];
      cs[1][i] = coordinates[j++];
      cs[2][i] = coordinates[j++];
    }
    // rs may be shared with a cache, so it is only read
    double[][] rs = coord_sys.fromReference(Set.copyDoubles (cs));

    // a coordinate that is an angle goes the short way round, however
    // the CoordinateSystem happens to number it (0 to 360, say)
    double[] turns = seamTurns(coord_sys);

    // TEST: a vector is a straight line in the display, but what it
    // stands for is the path between its ends on the other side of
    // the CoordinateSystem; across a seam the two are far apart
    double[][] steps = new double[3][nseg];
    double[][] mids = new double[3][nseg];
    for (int i=0; i<nseg; i++) {
      int v = firsts[i];
      for (int k=0; k<3; k++) {
        double step = rs[k][v+1] - rs[k][v];
        if (turns[k] > 0.0) step -= turns[k] * Math.rint(step / turns[k]);
        steps[k][i] = step;
        mids[k][i] = rs[k][v] + 0.5 * step;
      }
    }
    double[][] ms = coord_sys.toReference(mids);
    int[] found = new int[nseg];
    int nfound = 0;
    for (int i=0; i<nseg; i++) {
      int v = firsts[i];
      double a0 = cs[0][v+1] - cs[0][v];
      double a1 = cs[1][v+1] - cs[1][v];
      double a2 = cs[2][v+1] - cs[2][v];
      double m0 = ms[0][i] - 0.5 * (cs[0][v+1] + cs[0][v]);
      double m1 = ms[1][i] - 0.5 * (cs[1][v+1] + cs[1][v]);
      double m2 = ms[2][i] - 0.5 * (cs[2][v+1] + cs[2][v]);
      double aa = a0 * a0 + a1 * a1 + a2 * a2;
      double mm = m0 * m0 + m1 * m1 + m2 * m2;
      // false if any coordinate is missing
      if (aa > 0.0 && mm > SEAM_TEST * SEAM_TEST * aa) found[nfound++] = i;
    }
    mids = null;
    ms = null;
    if (nfound == 0) return null;

    // SEARCH: divide each path into parts and keep the part whose
    // ends land furthest apart in the display, which is where a
    // seam is if there is one, until that part is as good as a point
    double[] los = new double[nfound];
    double[] his = new double[nfound];
    double[][] plos = new double[3][nfound];
    double[][] phis = new double[3][nfound];
    boolean[] lost = new boolean[nfound];
    for (int q=0; q<nfound; q++) {
      int v = firsts[found[q]];
      los[q] = 0.0;
      his[q] = 1.0;
      for (int k=0; k<3; k++) {
        plos[k][q] = cs[k][v];
        phis[k][q] = cs[k][v+1];
      }
    }
    int inner = SEAM_PARTS - 1;
    for (int step=0; step<SEAM_STEPS; step++) {
      double[][] ts = new double[3][nfound * inner];
      for (int q=0; q<nfound; q++) {
        int i = found[q];
        int v = firsts[i];
        for (int p=0; p<inner; p++) {
          double t = los[q] + (his[q] - los[q]) * (p + 1) / SEAM_PARTS;
          for (int k=0; k<3; k++) {
            ts[k][q * inner + p] = rs[k][v] + t * steps[k][i];
          }
        }
      }
      double[][] ps = coord_sys.toReference(ts);
      for (int q=0; q<nfound; q++) {
        if (lost[q]) continue;
        int base = q * inner;
        int widest = -1;
        double widest_dd = -1.0;
        double x = plos[0][q];
        double y = plos[1][q];
        double z = plos[2][q];
        for (int p=0; p<SEAM_PARTS; p++) {
          double nx = (p < inner) ? ps[0][base + p] : phis[0][q];
          double ny = (p < inner) ? ps[1][base + p] : phis[1][q];
          double nz = (p < inner) ? ps[2][base + p] : phis[2][q];
          double dd = (nx - x) * (nx - x) + (ny - y) * (ny - y) +
                      (nz - z) * (nz - z);
          if (!(dd <= Double.MAX_VALUE)) {
            // the path leaves the display here, so leave the vector alone
            widest = -1;
            break;
          }
          if (dd > widest_dd) {
            widest_dd = dd;
            widest = p;
          }
          x = nx;
          y = ny;
          z = nz;
        }
        if (widest < 0) {
          lost[q] = true;
          continue;
        }
        double part = (his[q] - los[q]) / SEAM_PARTS;
        double lo = los[q] + widest * part;
        if (widest < inner) {
          his[q] = lo + part;
          for (int k=0; k<3; k++) phis[k][q] = ps[k][base + widest];
        }
        if (widest > 0) {
          los[q] = lo;
          for (int k=0; k<3; k++) plos[k][q] = ps[k][base + widest - 1];
        }
      }
    }

    // CUT: only where that makes what is drawn shorter; a path that
    // does not cross a seam comes out longer than its vector, and a
    // vector that runs off the edge of the display stays as it is
    float[][] cuts = null;
    for (int q=0; q<nfound; q++) {
      if (lost[q]) continue;
      int i = found[q];
      int v = firsts[i];
      double before = 0.0;
      double after = 0.0;
      double whole = 0.0;
      for (int k=0; k<3; k++) {
        before += (plos[k][q] - cs[k][v]) * (plos[k][q] - cs[k][v]);
        after += (cs[k][v+1] - phis[k][q]) * (cs[k][v+1] - phis[k][q]);
        whole += (cs[k][v+1] - cs[k][v]) * (cs[k][v+1] - cs[k][v]);
      }
      if (Math.sqrt(before) + Math.sqrt(after) < SEAM_CUT * Math.sqrt(whole)) {
        if (cuts == null) cuts = new float[nseg][];
        cuts[i] = new float[]
          {(float) plos[0][q], (float) plos[1][q], (float) plos[2][q],
           (float) los[q],
           (float) phis[0][q], (float) phis[1][q], (float) phis[2][q],
           (float) his[q]};
      }
    }
    return cuts;
  }

  /** for each of the three coordinates of a display-side
      CoordinateSystem, the size of a full turn if it is an angle
      and zero if it is not */
  static double[] seamTurns(CoordinateSystem coord_sys) {
    double[] turns = {0.0, 0.0, 0.0};
    Unit[] units = coord_sys.getCoordinateSystemUnits();
    for (int k=0; k<3; k++) {
      if (units == null || k >= units.length || units[k] == null) continue;
      if (units[k].equals(CommonUnit.degree)) turns[k] = 360.0;
      else if (units[k].equals(CommonUnit.radian)) turns[k] = 2.0 * Math.PI;
    }
    return turns;
  }

  /** set the color at index k of cols to the color the given fraction
      of the way between the colors at indices from and to of colors */
  static void mixColors(byte[] colors, int from, int to, int color_length,
                        float fraction, byte[] cols, int k) {
    for (int c=0; c<color_length; c++) {
      cols[k + c] = ShadowType.floatToByte(
        (1.0f - fraction) * ShadowType.byteToFloat(colors[from + c]) +
        fraction * ShadowType.byteToFloat(colors[to + c]));
    }
  }

  public VisADGeometryArray removeMissing() {
    VisADLineArray array = new VisADLineArray();
    float[] coords = new float[coordinates.length];
    int color_length = 3;
    byte[] cols = null;
    if (colors != null) {
      cols = new byte[colors.length];
      if (colors.length != coordinates.length) color_length = 4;
    }
    int k = 0;
    int m = 0;
    int j = 0;
    boolean any_missing = false;
    for (int i=0; i<coordinates.length; i+=6) {
      if (coordinates[i] == coordinates[i] &&
          coordinates[i+1] == coordinates[i+1] &&
          coordinates[i+2] == coordinates[i+2] &&
          coordinates[i+3] == coordinates[i+3] &&
          coordinates[i+4] == coordinates[i+4] &&
          coordinates[i+5] == coordinates[i+5] &&
          !Float.isInfinite(coordinates[i]) &&
          !Float.isInfinite(coordinates[i+1]) &&
          !Float.isInfinite(coordinates[i+2]) &&
          !Float.isInfinite(coordinates[i+3]) &&
          !Float.isInfinite(coordinates[i+4]) &&
          !Float.isInfinite(coordinates[i+5])) {
        coords[k] = coordinates[i];
        coords[k+1] = coordinates[i+1];
        coords[k+2] = coordinates[i+2];
        coords[k+3] = coordinates[i+3];
        coords[k+4] = coordinates[i+4];
        coords[k+5] = coordinates[i+5];
        if (colors != null) {
          cols[m] = colors[j];
          cols[m+1] = colors[j+1];
          cols[m+2] = colors[j+2];
          m += 3;
          if (color_length == 4) {
            cols[m++] = colors[j+3];
          }
          cols[m] = colors[j+color_length];
          cols[m+1] = colors[j+color_length+1];
          cols[m+2] = colors[j+color_length+2];
          m += 3;
          if (color_length == 4) {
            cols[m++] = colors[j+color_length+3];
          }
        }
        k += 6;
      }
      else { // missing coordinates values
        any_missing = true;
      }
      j += 2 * color_length;
    }
    if (!any_missing) {
      return this;
    }
    else {
      array.coordinates = new float[k];
      System.arraycopy(coords, 0, array.coordinates, 0, k);
      if (colors != null) {
        array.colors = new byte[m];
        System.arraycopy(cols, 0, array.colors, 0, m);
      }
      return array;
    }
  }

  /**
   * Clone this VisADLineArray
   * @return clone of this
   */
  public Object clone() {
    VisADLineArray array = new VisADLineArray();
    copy(array);
    return array;
  }

}

