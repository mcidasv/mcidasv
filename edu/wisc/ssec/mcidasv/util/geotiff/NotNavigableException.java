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
 * Thrown when an image cannot be given latitudes and longitudes: no part of
 * it shows the Earth, or the display it was captured from is not a flat,
 * overhead map.
 *
 * <p>The message is written for the person using McIDAS-V, and can be shown
 * as it is.
 */
public class NotNavigableException extends Exception {

    private static final long serialVersionUID = 1L;

    /**
     * @param message What is wrong and, where possible, what to do about it,
     * in words meant for the user.
     */
    public NotNavigableException(String message) {
        super(message);
    }
}
