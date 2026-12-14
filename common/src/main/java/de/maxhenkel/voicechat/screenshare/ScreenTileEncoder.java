package de.maxhenkel.voicechat.screenshare;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class ScreenTileEncoder implements AutoCloseable {

    public static final int TILE_SIZE = 64;
    public static final int MAX_DIMENSION = 0xFFFF;
    private static final int REFRESH_TILES_PER_FRAME = 2;
    private static final int PARALLEL_THRESHOLD = 12;
    private static final int WORKER_COUNT = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 4);
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(WORKER_COUNT, runnable -> {
        Thread thread = new Thread(runnable, "VoiceChatScreenEncoder");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });

    private final TileWriter[] tileWriters;
    private int[] previousFrame;
    private int previousWidth;
    private int previousHeight;
    private int refreshCursor;
    private int[] pendingFrame;
    private int pendingWidth;
    private int pendingHeight;
    private int pendingRefreshCursor;
    private int[] tileIndices;

    public ScreenTileEncoder(float quality) {
        tileWriters = new TileWriter[WORKER_COUNT];
        for (int i = 0; i < tileWriters.length; i++) {
            tileWriters[i] = new TileWriter(quality);
        }
        previousFrame = new int[0];
        tileIndices = new int[0];
    }

    public void setQuality(float quality) {
        for (TileWriter tileWriter : tileWriters) {
            tileWriter.setQuality(quality);
        }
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

        if (tileIndices.length < tileCount) {
            tileIndices = new int[tileCount];
        }
        int selected = 0;
        for (int tileY = 0; tileY < tilesY; tileY++) {
            for (int tileX = 0; tileX < tilesX; tileX++) {
                int tileIndex = tileY * tilesX + tileX;
                int offsetFromRefresh = Math.floorMod(tileIndex - refreshStart, tileCount);
                boolean refresh = offsetFromRefresh < REFRESH_TILES_PER_FRAME;
                if (fullFrame || refresh || tileChanged(argb, width, height, tileX, tileY)) {
                    tileIndices[selected++] = tileIndex;
                }
            }
        }
        byte[][] encoded = new byte[selected][];
        if (selected < PARALLEL_THRESHOLD || tileWriters.length == 1) {
            encodeRange(tileWriters[0], argb, width, height, tilesX, frameSequence, fullFrame, 0, selected, encoded);
        } else {
            encodeParallel(argb, width, height, tilesX, frameSequence, fullFrame, selected, encoded);
        }
        List<byte[]> units = new ArrayList<>(selected);
        for (byte[] unit : encoded) {
            units.add(unit);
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

    private void encodeParallel(int[] argb, int width, int height, int tilesX, int frameSequence, boolean keyframe, int selected, byte[][] encoded) throws IOException {
        int chunk = (selected + tileWriters.length - 1) / tileWriters.length;
        List<Future<?>> futures = new ArrayList<>(tileWriters.length);
        for (int worker = 0; worker < tileWriters.length; worker++) {
            int from = worker * chunk;
            int to = Math.min(selected, from + chunk);
            if (from >= to) {
                break;
            }
            TileWriter tileWriter = tileWriters[worker];
            futures.add(EXECUTOR.submit(() -> {
                encodeRange(tileWriter, argb, width, height, tilesX, frameSequence, keyframe, from, to, encoded);
                return null;
            }));
        }
        try {
            for (Future<?> future : futures) {
                future.get();
            }
        } catch (InterruptedException e) {
            for (Future<?> future : futures) {
                future.cancel(true);
            }
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while encoding", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException ioException) {
                throw ioException;
            }
            throw new IOException("Failed to encode tile", e.getCause());
        }
    }

    private void encodeRange(TileWriter tileWriter, int[] argb, int width, int height, int tilesX, int frameSequence, boolean keyframe, int from, int to, byte[][] encoded) throws IOException {
        for (int i = from; i < to; i++) {
            int tileIndex = tileIndices[i];
            encoded[i] = tileWriter.encode(argb, width, height, tileIndex % tilesX, tileIndex / tilesX, frameSequence, keyframe);
        }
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
        for (TileWriter tileWriter : tileWriters) {
            tileWriter.close();
        }
    }

    private static final class TileWriter {

        private final ImageWriter writer;
        private final ImageWriteParam writeParam;
        private final BufferedImage tileImage;
        private final int[] tilePixels;
        private final ByteArrayOutputStream jpegBuffer;

        private TileWriter(float quality) {
            Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
            if (!writers.hasNext()) {
                throw new IllegalStateException("No JPEG encoder available");
            }
            writer = writers.next();
            writeParam = writer.getDefaultWriteParam();
            writeParam.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            setQuality(quality);
            tileImage = new BufferedImage(TILE_SIZE, TILE_SIZE, BufferedImage.TYPE_INT_RGB);
            tilePixels = ((DataBufferInt) tileImage.getRaster().getDataBuffer()).getData();
            jpegBuffer = new ByteArrayOutputStream(8192);
        }

        private void setQuality(float quality) {
            writeParam.setCompressionQuality(Math.clamp(quality, 0.05F, 1F));
        }

        private byte[] encode(int[] argb, int width, int height, int tileX, int tileY, int frameSequence, boolean keyframe) throws IOException {
            int startX = tileX * TILE_SIZE;
            int startY = tileY * TILE_SIZE;
            int tileWidth = Math.min(TILE_SIZE, width - startX);
            int tileHeight = Math.min(TILE_SIZE, height - startY);
            for (int y = 0; y < tileHeight; y++) {
                System.arraycopy(argb, (startY + y) * width + startX, tilePixels, y * TILE_SIZE, tileWidth);
            }
            BufferedImage image = tileWidth == TILE_SIZE && tileHeight == TILE_SIZE ? tileImage : tileImage.getSubimage(0, 0, tileWidth, tileHeight);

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

        private void close() {
            writer.dispose();
        }
    }

}
