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

package ucar.unidata.idv.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

import ucar.unidata.xml.XmlUtil;

/**
 * Tests for the McIDAS-V changes in the local override of
 * {@link ImageGenerator}.
 */
class ImageGeneratorTest {

    private static Element parse(String xml) throws Exception {
        return XmlUtil.getRoot(xml);
    }

    // ---- McIDAS-V [1806]: which script captures can be written as GeoTIFF

    @Test
    void plainCaptureLeavesTheMapInPlace() throws Exception {
        assertFalse(ImageGenerator.movesMapWithinImage(parse("<image file=\"a.tif\"/>")));
    }

    @Test
    void resizeAndDrawingOnTheImageLeaveTheMapInPlace() throws Exception {
        Element node = parse("<image file=\"a.tif\">"
            + "<resize width=\"400\" height=\"300\"/>"
            + "<backgroundtransparent/>"
            + "<overlay text=\"hello\" place=\"ul\"/>"
            + "<colorbar display=\"layer1\" width=\"200\"/>"
            + "<displaylist valign=\"bottom\"/>"
            + "</image>");

        assertFalse(ImageGenerator.movesMapWithinImage(node));
    }

    @Test
    void matteMovesTheMap() throws Exception {
        assertTrue(ImageGenerator.movesMapWithinImage(
            parse("<image file=\"a.tif\"><matte space=\"20\"/></image>")));
    }

    @Test
    void clipMovesTheMap() throws Exception {
        assertTrue(ImageGenerator.movesMapWithinImage(
            parse("<image file=\"a.tif\"><clip north=\"50\" south=\"20\" east=\"-60\" west=\"-130\"/></image>")));
    }

    @Test
    void latLonLabelsMoveTheMap() throws Exception {
        assertTrue(ImageGenerator.movesMapWithinImage(
            parse("<image file=\"a.tif\"><latlonlabels/></image>")));
    }

    @Test
    void displayListWithItsOwnStripMovesTheMap() throws Exception {
        assertTrue(ImageGenerator.movesMapWithinImage(
            parse("<image file=\"a.tif\"><displaylist mattebg=\"white\"/></image>")));
    }

    @Test
    void captureWithoutAViewCannotBeAGeoTiff() throws Exception {
        String problem = ImageGenerator.whyNotGeoTiff(null, parse("<image file=\"a.tif\"/>"));

        assertEquals("The image is not of a map display.", problem);
    }

    @Test
    void tagsInsideOtherTagsCount() throws Exception {
        assertTrue(ImageGenerator.movesMapWithinImage(
            parse("<image file=\"a.tif\"><resize width=\"400\"><matte space=\"5\"/></resize></image>")));
    }
}
