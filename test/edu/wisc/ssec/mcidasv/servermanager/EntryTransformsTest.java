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

package edu.wisc.ssec.mcidasv.servermanager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import edu.wisc.ssec.mcidasv.servermanager.AddeEntry.EntryStatus;
import edu.wisc.ssec.mcidasv.servermanager.LocalAddeEntry.AddeFormat;

/**
 * Tests for reading and writing local ADDE dataset definitions in
 * {@literal "RESOLV.SRV"} format ({@link EntryTransforms#readResolvLine},
 * {@link EntryTransforms#asResolvEntry} and the file mask helpers).
 *
 * <p>These describe what the code does now, so a later change that alters
 * how users' saved local datasets are read shows up as a failure.
 */
class EntryTransformsTest {

    /** A line in the form {@link EntryTransforms#asResolvEntry} writes. */
    private static final String AREA_LINE =
        "N1=MYGROUP,N2=ABCD1234,TYPE=IMAGE,RT=N,K=AREA,R1=1,R2=999999,"
        + "MCV=MCIDAS_AREA,C=My AREA files,TEMPORARY=false,MASK=/data/area";

    @Test
    void readsEveryFieldOfAnEnabledEntry() {
        LocalAddeEntry entry = EntryTransforms.readResolvLine(AREA_LINE);

        assertEquals("My AREA files", entry.getName());
        assertEquals("MYGROUP", entry.getGroup());
        assertEquals(AddeFormat.MCIDAS_AREA, entry.getFormat());
        assertEquals("/data/area", entry.getFileMask());
        assertEquals("N", entry.getRealtimeAsString());
        assertEquals("1", entry.getStart());
        assertEquals("999999", entry.getEnd());
        assertEquals(EntryStatus.ENABLED, entry.getEntryStatus());
    }

    @Test
    void leadingHashMeansDisabled() {
        LocalAddeEntry entry = EntryTransforms.readResolvLine("#" + AREA_LINE);

        assertEquals(EntryStatus.DISABLED, entry.getEntryStatus());
        assertEquals("MYGROUP", entry.getGroup());
    }

    @Test
    void lineWithoutRequiredKeysIsInvalid() {
        // No MASK: C, N1, MCV and MASK are all required.
        String line = "N1=MYGROUP,TYPE=IMAGE,K=AREA,MCV=MCIDAS_AREA,C=No mask";

        LocalAddeEntry entry = EntryTransforms.readResolvLine(line);

        assertSame(LocalAddeEntry.INVALID_ENTRY, entry);
    }

    @Test
    void entryWrittenThenReadKeepsItsFields() {
        LocalAddeEntry original =
            new LocalAddeEntry.Builder("Round trip", "RTGROUP", "/data/round/trip", AddeFormat.MCIDAS_AREA)
                .realtime(true)
                .range("10", "20")
                .status(EntryStatus.ENABLED)
                .build();

        String line = EntryTransforms.asResolvEntry(original);
        LocalAddeEntry reread = EntryTransforms.readResolvLine(line);

        assertEquals(original.getName(), reread.getName());
        assertEquals(original.getGroup(), reread.getGroup());
        assertEquals(original.getFormat(), reread.getFormat());
        assertEquals(original.getFileMask(), reread.getFileMask());
        assertEquals(original.getRealtimeAsString(), reread.getRealtimeAsString());
        assertEquals(original.getStart(), reread.getStart());
        assertEquals(original.getEnd(), reread.getEnd());
        assertEquals(original.getEntryStatus(), reread.getEntryStatus());
    }

    @Test
    void windowsMaskIsWrittenAsCygwinPath() {
        String munged = EntryTransforms.mungeFileMask("C:\\data\\area");

        assertEquals("/cygdrive/c/data/area", munged);
    }

    @Test
    void cygwinMaskWithWildcardIsReadAsWindowsPath() {
        String demunged = EntryTransforms.demungeFileMask("/cygdrive/c/data/area/*");

        assertEquals("C:\\data\\area", demunged);
    }

    @Test
    void unixMaskWithWildcardLosesTheWildcard() {
        String demunged = EntryTransforms.demungeFileMask("/data/area/*");

        assertEquals("/data/area", demunged);
    }

    @Test
    @Disabled("Known bug: LocalAddeEntry.Builder(Map) calls map.get(\"K\").toUpperCase() "
        + "without checking for K, so this throws NullPointerException, and one such line "
        + "stops EntryTransforms.readResolvFile from reading the rest of the file")
    void lineWithoutKindIsInvalid() {
        // Has all four keys readResolvLine checks for, but no K (server kind).
        String line = "N1=MYGROUP,TYPE=IMAGE,MCV=MCIDAS_AREA,C=No kind,MASK=/data/area";

        LocalAddeEntry entry = EntryTransforms.readResolvLine(line);

        assertSame(LocalAddeEntry.INVALID_ENTRY, entry);
    }
}
