package de.maxhenkel.voicechat.screenshare;

import de.maxhenkel.voicechat.voice.common.ScreenFramePacket;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class ScreenTileDecoder implements AutoCloseable {

    private static final long UNIT_TIMEOUT_NANOS = 1_000_000_000L;
    private static final int MAX_PENDING_UNITS = 256;
    private static final int HEADER_SIZE = 13;

    private final int maxWidth;
    private final int maxHeight;
    private final ImageReader reader;
    private final Map<Integer, PendingUnit> pendingUnits;
    private final Object canvasLock;
    private int[] canvas;
    private int[] tileSequences;
    private int width;
    private int height;
    private boolean dirty;
    private boolean keyframeRequested;
    private int completedUnits;
    private int lostUnits;

    public ScreenTileDecoder(int maxWidth, int maxHeight) {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("jpeg");
        if (!readers.hasNext()) {
            throw new IllegalStateException("No JPEG decoder available");
        }
        this.reader = readers.next();
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.pendingUnits = new HashMap<>();
        this.canvasLock = new Object();
        this.canvas = new int[0];
        this.tileSequences = new int[0];
    }

    public void accept(ScreenFramePacket fragment, long nowNanos) {
        if (!fragment.isValid()) {
            return;
        }
        expirePending(nowNanos);
        if (fragment.getFragmentCount() == 1) {
            decodeUnit(fragment.getData());
            return;
        }
        PendingUnit unit = pendingUnits.get(fragment.getFrameId());
        if (unit == null || unit.parts.length != fragment.getFragmentCount()) {
            if (pendingUnits.size() >= MAX_PENDING_UNITS) {
                evictOldest();
            }
            unit = new PendingUnit(fragment.getFragmentCount(), nowNanos);
            pendingUnits.put(fragment.getFrameId(), unit);
        }
        if (unit.parts[fragment.getFragmentIndex()] == null) {
            unit.parts[fragment.getFragmentIndex()] = fragment.getData();
            unit.received++;
            unit.totalSize += fragment.getData().length;
        }
        if (unit.received == unit.parts.length) {
            pendingUnits.remove(fragment.getFrameId());
            decodeUnit(unit.assemble());
        }
    }

    private void expirePending(long nowNanos) {
        Iterator<PendingUnit> iterator = pendingUnits.values().iterator();
        while (iterator.hasNext()) {
            if (nowNanos - iterator.next().createdNanos > UNIT_TIMEOUT_NANOS) {
                iterator.remove();
                lostUnits++;
            }
        }
    }

    private void evictOldest() {
        Integer oldestKey = null;
        long oldestTime = Long.MAX_VALUE;
        for (Map.Entry<Integer, PendingUnit> entry : pendingUnits.entrySet()) {
            if (entry.getValue().createdNanos < oldestTime) {
                oldestTime = entry.getValue().createdNanos;
                oldestKey = entry.getKey();
            }
        }
        if (oldestKey != null) {
            pendingUnits.remove(oldestKey);
            lostUnits++;
        }
    }

    private void decodeUnit(byte[] unit) {
        if (unit.length <= HEADER_SIZE) {
            return;
        }
        try {
            DataInputStream header = new DataInputStream(new ByteArrayInputStream(unit, 0, HEADER_SIZE));
            int frameSequence = header.readInt();
            int frameWidth = header.readUnsignedShort();
            int frameHeight = header.readUnsignedShort();
            int tileX = header.readUnsignedShort();
            int tileY = header.readUnsignedShort();
            boolean keyframe = header.readBoolean();
            if (frameWidth <= 0 || frameHeight <= 0 || frameWidth > maxWidth || frameHeight > maxHeight) {
                return;
            }
            int tilesX = (frameWidth + ScreenTileEncoder.TILE_SIZE - 1) / ScreenTileEncoder.TILE_SIZE;
            int tilesY = (frameHeight + ScreenTileEncoder.TILE_SIZE - 1) / ScreenTileEncoder.TILE_SIZE;
            if (tileX >= tilesX || tileY >= tilesY) {
                return;
            }
            int startX = tileX * ScreenTileEncoder.TILE_SIZE;
            int startY = tileY * ScreenTileEncoder.TILE_SIZE;
            int tileWidth = Math.min(ScreenTileEncoder.TILE_SIZE, frameWidth - startX);
            int tileHeight = Math.min(ScreenTileEncoder.TILE_SIZE, frameHeight - startY);

            BufferedImage image = readJpeg(unit);
            if (image == null || image.getWidth() != tileWidth || image.getHeight() != tileHeight) {
                return;
            }

            synchronized (canvasLock) {
                if (frameWidth != width || frameHeight != height) {
                    width = frameWidth;
                    height = frameHeight;
                    canvas = new int[frameWidth * frameHeight];
                    Arrays.fill(canvas, 0xFF000000);
                    tileSequences = new int[tilesX * tilesY];
                    Arrays.fill(tileSequences, Integer.MIN_VALUE);
                    if (!keyframe) {
                        keyframeRequested = true;
                    }
                }
                int tileIndex = tileY * tilesX + tileX;
                int lastSequence = tileSequences[tileIndex];
                if (lastSequence != Integer.MIN_VALUE && frameSequence - lastSequence < 0) {
                    return;
                }
                tileSequences[tileIndex] = frameSequence;
                image.getRGB(0, 0, tileWidth, tileHeight, canvas, startY * frameWidth + startX, frameWidth);
                dirty = true;
            }
            completedUnits++;
        } catch (IOException | RuntimeException e) {
            lostUnits++;
        }
    }

    private BufferedImage readJpeg(byte[] unit) throws IOException {
        try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(unit, HEADER_SIZE, unit.length - HEADER_SIZE))) {
            reader.setInput(input, true, true);
            return reader.read(0);
        } finally {
            reader.setInput(null);
        }
    }

    public boolean copyIfDirty(PixelSink sink) {
        synchronized (canvasLock) {
            if (!dirty || width <= 0 || height <= 0) {
                return false;
            }
            sink.accept(canvas, width, height);
            dirty = false;
            return true;
        }
    }

    public int getWidth() {
        synchronized (canvasLock) {
            return width;
        }
    }

    public int getHeight() {
        synchronized (canvasLock) {
            return height;
        }
    }

    public boolean pollKeyframeRequest() {
        synchronized (canvasLock) {
            boolean requested = keyframeRequested;
            keyframeRequested = false;
            return requested;
        }
    }

    public int pollLossPermille() {
        int total = completedUnits + lostUnits;
        int loss = total == 0 ? 0 : lostUnits * 1000 / total;
        completedUnits = 0;
        lostUnits = 0;
        return loss;
    }

    @Override
    public void close() {
        reader.dispose();
        pendingUnits.clear();
    }

    @FunctionalInterface
    public interface PixelSink {
        void accept(int[] argb, int width, int height);
    }

    private static class PendingUnit {
        private final byte[][] parts;
        private final long createdNanos;
        private int received;
        private int totalSize;

        private PendingUnit(int count, long createdNanos) {
            this.parts = new byte[count][];
            this.createdNanos = createdNanos;
        }

        private byte[] assemble() {
            byte[] result = new byte[totalSize];
            int offset = 0;
            for (byte[] part : parts) {
                System.arraycopy(part, 0, result, offset, part.length);
                offset += part.length;
            }
            return result;
        }
    }

}
