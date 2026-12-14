package de.maxhenkel.voicechat.screenshare;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class ScreenTileEncoder implements AutoCloseable {

    public static final int TILE_SIZE = 64;
    public static final int MAX_DIMENSION = 0xFFFF;
    private static final int REFRESH_TILES_PER_FRAME = 2;

    private final ImageWriter writer;
    private final ImageWriteParam writeParam;
    private final BufferedImage tileImage;
    private final ByteArrayOutputStream jpegBuffer;
    private int[] previousFrame;
    private int previousWidth;
    private int previousHeight;
    private int refreshCursor;
    private int[] pendingFrame;
    private int pendingWidth;
    private int pendingHeight;
    private int pendingRefreshCursor;

    public ScreenTileEncoder(float quality) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IllegalStateException("No JPEG encoder available");
        }
        writer = writers.next();
        writeParam = writer.getDefaultWriteParam();
        writeParam.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        setQuality(quality);
        tileImage = new BufferedImage(TILE_SIZE, TILE_SIZE, BufferedImage.TYPE_INT_RGB);
        jpegBuffer = new ByteArrayOutputStream(8192);
        previousFrame = new int[0];
    }

    public void setQuality(float quality) {
        writeParam.setCompressionQuality(Math.clamp(quality, 0.05F, 1F));
    }

    public List<byte[]> encode(int[] argb, int width, int height, int frameSequence, boolean keyframe) throws IOException {
        if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION) {
            throw new IllegalArgumentException("Invalid frame size %sx%s".formatted(width, height));
        }
        if (argb.length < width * height) {
            throw new IllegalArgumentException("Pixel buffer too small");
        }
        boolean fullFrame = keyframe || width != previousWidth || height != previousHeight;
        int tilesX = (width + TILE_SIZE - 1) / TILE_SIZE;
        int tilesY = (height + TILE_SIZE - 1) / TILE_SIZE;
        int tileCount = tilesX * tilesY;
        int refreshStart = refreshCursor % tileCount;

        List<byte[]> units = new ArrayList<>();
        for (int tileY = 0; tileY < tilesY; tileY++) {
            for (int tileX = 0; tileX < tilesX; tileX++) {
                int tileIndex = tileY * tilesX + tileX;
                int offsetFromRefresh = Math.floorMod(tileIndex - refreshStart, tileCount);
                boolean refresh = offsetFromRefresh < REFRESH_TILES_PER_FRAME;
                if (fullFrame || refresh || tileChanged(argb, width, height, tileX, tileY)) {
                    units.add(encodeTile(argb, width, height, tileX, tileY, frameSequence, fullFrame));
                }
            }
        }
        pendingFrame = argb;
        pendingWidth = width;
        pendingHeight = height;
        pendingRefreshCursor = (refreshStart + REFRESH_TILES_PER_FRAME) % tileCount;
        return units;
    }

    public void commit() {
        if (pendingFrame == null) {
            return;
        }
        storePrevious(pendingFrame, pendingWidth, pendingHeight);
        refreshCursor = pendingRefreshCursor;
        pendingFrame = null;
    }

    private boolean tileChanged(int[] argb, int width, int height, int tileX, int tileY) {
        int startX = tileX * TILE_SIZE;
        int startY = tileY * TILE_SIZE;
        int endX = Math.min(startX + TILE_SIZE, width);
        int endY = Math.min(startY + TILE_SIZE, height);
        for (int y = startY; y < endY; y++) {
            int rowOffset = y * width;
            for (int x = startX; x < endX; x++) {
                if (((argb[rowOffset + x] ^ previousFrame[rowOffset + x]) & 0xFFFFFF) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private byte[] encodeTile(int[] argb, int width, int height, int tileX, int tileY, int frameSequence, boolean keyframe) throws IOException {
        int startX = tileX * TILE_SIZE;
        int startY = tileY * TILE_SIZE;
        int tileWidth = Math.min(TILE_SIZE, width - startX);
        int tileHeight = Math.min(TILE_SIZE, height - startY);
        BufferedImage image = tileWidth == TILE_SIZE && tileHeight == TILE_SIZE ? tileImage : tileImage.getSubimage(0, 0, tileWidth, tileHeight);
        image.setRGB(0, 0, tileWidth, tileHeight, argb, startY * width + startX, width);

        jpegBuffer.reset();
        DataOutputStream header = new DataOutputStream(jpegBuffer);
        header.writeInt(frameSequence);
        header.writeShort(width);
        header.writeShort(height);
        header.writeShort(tileX);
        header.writeShort(tileY);
        header.writeBoolean(keyframe);
        header.flush();
        try (MemoryCacheImageOutputStream output = new MemoryCacheImageOutputStream(jpegBuffer)) {
            writer.setOutput(output);
            writer.write(null, new IIOImage(image, null, null), writeParam);
        } finally {
            writer.setOutput(null);
        }
        return jpegBuffer.toByteArray();
    }

    private void storePrevious(int[] argb, int width, int height) {
        int size = width * height;
        if (previousFrame.length != size) {
            previousFrame = new int[size];
        }
        System.arraycopy(argb, 0, previousFrame, 0, size);
        previousWidth = width;
        previousHeight = height;
    }

    public void reset() {
        pendingFrame = null;
        previousFrame = new int[0];
        previousWidth = 0;
        previousHeight = 0;
        refreshCursor = 0;
    }

    @Override
    public void close() {
        writer.dispose();
    }

}
