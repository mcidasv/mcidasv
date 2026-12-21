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

import java.awt.Graphics2D;
import java.awt.Transparency;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Iterator;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.plugins.tiff.BaselineTIFFTagSet;
import javax.imageio.plugins.tiff.GeoTIFFTagSet;
import javax.imageio.plugins.tiff.TIFFDirectory;
import javax.imageio.plugins.tiff.TIFFField;
import javax.imageio.plugins.tiff.TIFFTag;
import javax.imageio.spi.ImageWriterSpi;
import javax.imageio.stream.ImageOutputStream;

/**
 * Writes a {@link LatLonImage} as a GeoTIFF file, using only the TIFF support
 * that comes with Java ({@code javax.imageio.plugins.tiff}).
 *
 * <p>A GeoTIFF is an ordinary TIFF image with a few extra tags that say where
 * the image is on the Earth. For an image on a regular latitude/longitude
 * grid three of them are enough:
 * <ul>
 *   <li>{@code ModelTiepointTag}: one point of the image and the longitude
 *       and latitude it is at (here the upper left corner);</li>
 *   <li>{@code ModelPixelScaleTag}: the size of a pixel, in degrees;</li>
 *   <li>{@code GeoKeyDirectoryTag}: a list of numbered {@literal "keys"}
 *       saying that those numbers are WGS 84 longitudes and latitudes.</li>
 * </ul>
 * The key numbers and values are from the OGC GeoTIFF standard (OGC 19-008r4,
 * Annex C and D; the same numbers as the original GeoTIFF 1.0 specification).
 */
public final class GeoTiffWriter {

    /**
     * Name of the image metadata format the TIFF writer shipped with Java
     * reads and writes. Other TIFF plugins (JAI Image I/O, imageio-ext) use
     * their own formats and do not accept {@link TIFFDirectory} metadata, so
     * this is how the right writer is recognised when several are installed.
     */
    private static final String JAVA_TIFF_METADATA_FORMAT =
        "javax_imageio_tiff_image_1.0";

    /** Lossless, and read by every GeoTIFF reader. */
    private static final String COMPRESSION = "LZW";

    /**
     * Value of the TIFF {@code Predictor} tag meaning that each sample is
     * stored as the difference from the sample to its left, which makes
     * smooth images such as satellite imagery compress noticeably better.
     */
    private static final int PREDICTOR_HORIZONTAL_DIFFERENCING = 2;

    /** Width and height, in pixels, of the tiles the image is stored in. */
    private static final int TILE_SIZE = 256;

    /** Value written to the TIFF {@code Software} tag. */
    private static final String SOFTWARE = "McIDAS-V";

    // The GeoKey directory starts with four numbers: the directory version,
    // the key revision (major, minor), and the number of keys that follow.
    private static final int KEY_DIRECTORY_VERSION = 1;
    private static final int KEY_REVISION_MAJOR = 1;
    private static final int KEY_REVISION_MINOR = 0;

    /** Key: is the image in geographic (lat/lon) or projected coordinates? */
    private static final int GT_MODEL_TYPE_GEO_KEY = 1024;

    /** Key: does a pixel stand for an area or for a point? */
    private static final int GT_RASTER_TYPE_GEO_KEY = 1025;

    /** Key: which geographic coordinate system, as an EPSG code. */
    private static final int GEOGRAPHIC_TYPE_GEO_KEY = 2048;

    /** Key: name of the geographic coordinate system, as text. */
    private static final int GEOG_CITATION_GEO_KEY = 2049;

    /** Key: unit of the longitudes and latitudes. */
    private static final int GEOG_ANGULAR_UNITS_GEO_KEY = 2054;

    /** {@code GTModelType} value: geographic latitude/longitude. */
    private static final int MODEL_TYPE_GEOGRAPHIC = 2;

    /**
     * {@code GTRasterType} value: a pixel covers an area, so the tie point
     * (0, 0) is the outer corner of the upper left pixel, not its center.
     */
    private static final int RASTER_PIXEL_IS_AREA = 1;

    /** EPSG code of the WGS 84 geographic coordinate system. */
    private static final int EPSG_WGS_84 = 4326;

    /** EPSG code of the unit {@literal "degree"}. */
    private static final int EPSG_ANGULAR_DEGREE = 9102;

    /**
     * Text of the {@code GeogCitation} key. GeoTIFF keeps all text keys in
     * one string ({@code GeoAsciiParamsTag}) and ends each with a bar.
     */
    private static final String WGS_84_CITATION = "WGS 84|";

    /**
     * In a key entry, a tag location of zero means the value is the fourth
     * number of the entry itself, not stored in another tag.
     */
    private static final int VALUE_IN_ENTRY = 0;

    private GeoTiffWriter() {
        // static methods only
    }

    /**
     * Write an image and its position on the Earth to a GeoTIFF file.
     *
     * @param geoImage Image and the longitudes and latitudes of its edges.
     * @param file File to write. Replaced if it exists.
     *
     * @throws IOException if the file cannot be written.
     */
    public static void write(LatLonImage geoImage, File file)
        throws IOException
    {
        BufferedImage image = toWritableType(geoImage.getImage());
        ImageWriter writer = findJavaTiffWriter();
        try {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionType(COMPRESSION);
            param.setTilingMode(ImageWriteParam.MODE_EXPLICIT);
            param.setTiling(TILE_SIZE, TILE_SIZE, 0, 0);

            // start from the tags the writer would write anyway (size,
            // sample layout, compression), and add ours
            IIOMetadata defaults = writer.getDefaultImageMetadata(
                ImageTypeSpecifier.createFromRenderedImage(image), param);
            TIFFDirectory directory = TIFFDirectory.createFromMetadata(defaults);
            addBaselineTags(directory);
            addGeoTags(directory, geoImage);

            // an ImageOutputStream on an existing file overwrites it from
            // the start but does not shorten it, which would leave the tail
            // of a longer old file behind
            Files.deleteIfExists(file.toPath());
            try (ImageOutputStream out = ImageIO.createImageOutputStream(file)) {
                if (out == null) {
                    throw new IOException("Could not open " + file + " for writing");
                }
                writer.setOutput(out);
                writer.write(null,
                    new IIOImage(image, null, directory.getAsMetadata()),
                    param);
            }
        } finally {
            writer.dispose();
        }
    }

    /**
     * Add the tags that are not about geography.
     *
     * @param directory Tags of the image being written.
     */
    private static void addBaselineTags(TIFFDirectory directory) {
        BaselineTIFFTagSet baseline = BaselineTIFFTagSet.getInstance();
        directory.addTIFFField(new TIFFField(
            baseline.getTag(BaselineTIFFTagSet.TAG_SOFTWARE),
            TIFFTag.TIFF_ASCII, 1, new String[] { SOFTWARE }));
        directory.addTIFFField(new TIFFField(
            baseline.getTag(BaselineTIFFTagSet.TAG_PREDICTOR),
            TIFFTag.TIFF_SHORT, 1,
            new char[] { (char) PREDICTOR_HORIZONTAL_DIFFERENCING }));
    }

    /**
     * Add the tags that place the image on the Earth.
     *
     * @param directory Tags of the image being written.
     * @param geoImage Image and the longitudes and latitudes of its edges.
     */
    private static void addGeoTags(TIFFDirectory directory, LatLonImage geoImage) {
        GeoTIFFTagSet geo = GeoTIFFTagSet.getInstance();
        directory.addTagSet(geo);

        // pixel size in x (degrees of longitude), y (degrees of latitude)
        // and z (unused)
        double[] pixelScale = {
            geoImage.getDegreesPerPixelX(), geoImage.getDegreesPerPixelY(), 0.0
        };
        directory.addTIFFField(new TIFFField(
            geo.getTag(GeoTIFFTagSet.TAG_MODEL_PIXEL_SCALE),
            TIFFTag.TIFF_DOUBLE, pixelScale.length, pixelScale));

        // a tie point is six numbers: column, row and height of a point in
        // the image, then the longitude, latitude and height it is at. Ours
        // is the upper left corner: image point (0, 0) is at (west, north).
        double[] tiePoint = {
            0.0, 0.0, 0.0, geoImage.getWest(), geoImage.getNorth(), 0.0
        };
        directory.addTIFFField(new TIFFField(
            geo.getTag(GeoTIFFTagSet.TAG_MODEL_TIE_POINT),
            TIFFTag.TIFF_DOUBLE, tiePoint.length, tiePoint));

        // The key directory is a list of 16 bit numbers, four per line: a
        // header, then one line per key, in increasing order of key id. A
        // key line is: key id, the tag that holds the value (or
        // VALUE_IN_ENTRY), how many values, and the value itself or, for
        // text, where it starts in GeoAsciiParamsTag.
        int numberOfKeys = 5;
        char[] keys = {
            KEY_DIRECTORY_VERSION, KEY_REVISION_MAJOR, KEY_REVISION_MINOR, (char) numberOfKeys,
            GT_MODEL_TYPE_GEO_KEY, VALUE_IN_ENTRY, 1, MODEL_TYPE_GEOGRAPHIC,
            GT_RASTER_TYPE_GEO_KEY, VALUE_IN_ENTRY, 1, RASTER_PIXEL_IS_AREA,
            GEOGRAPHIC_TYPE_GEO_KEY, VALUE_IN_ENTRY, 1, EPSG_WGS_84,
            GEOG_CITATION_GEO_KEY, (char) GeoTIFFTagSet.TAG_GEO_ASCII_PARAMS, (char) WGS_84_CITATION.length(), 0,
            GEOG_ANGULAR_UNITS_GEO_KEY, VALUE_IN_ENTRY, 1, EPSG_ANGULAR_DEGREE,
        };
        directory.addTIFFField(new TIFFField(
            geo.getTag(GeoTIFFTagSet.TAG_GEO_KEY_DIRECTORY),
            TIFFTag.TIFF_SHORT, keys.length, keys));
        directory.addTIFFField(new TIFFField(
            geo.getTag(GeoTIFFTagSet.TAG_GEO_ASCII_PARAMS),
            TIFFTag.TIFF_ASCII, 1, new String[] { WGS_84_CITATION }));
    }

    /**
     * Find the TIFF writer that comes with Java.
     *
     * @return A new writer. The caller disposes of it.
     *
     * @throws IOException if Java's TIFF writer is not available (it has been
     * part of the {@code java.desktop} module since Java 9).
     */
    private static ImageWriter findJavaTiffWriter() throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("tiff");
        while (writers.hasNext()) {
            ImageWriter writer = writers.next();
            ImageWriterSpi provider = writer.getOriginatingProvider();
            if ((provider != null)
                && JAVA_TIFF_METADATA_FORMAT.equals(provider.getNativeImageMetadataFormatName()))
            {
                return writer;
            }
            writer.dispose();
        }
        throw new IOException("Java's TIFF image writer is not available");
    }

    /**
     * Images come in many internal layouts. Pass on the common ones the TIFF
     * writer stores as plain 8 bit red, green, blue (and alpha) samples, and
     * copy anything else into one of those.
     *
     * @param image Any image.
     *
     * @return {@code image} itself, or a copy with 8 bit samples.
     */
    private static BufferedImage toWritableType(BufferedImage image) {
        switch (image.getType()) {
            case BufferedImage.TYPE_INT_RGB:
            case BufferedImage.TYPE_INT_ARGB:
            case BufferedImage.TYPE_3BYTE_BGR:
            case BufferedImage.TYPE_4BYTE_ABGR:
                return image;
            default:
                boolean opaque = image.getTransparency() == Transparency.OPAQUE;
                BufferedImage copy = new BufferedImage(
                    image.getWidth(), image.getHeight(),
                    opaque ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
                Graphics2D graphics = copy.createGraphics();
                try {
                    graphics.drawImage(image, 0, 0, null);
                } finally {
                    graphics.dispose();
                }
                return copy;
        }
    }
}
