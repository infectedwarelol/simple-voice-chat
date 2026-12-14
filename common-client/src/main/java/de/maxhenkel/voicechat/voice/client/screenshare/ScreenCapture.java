package de.maxhenkel.voicechat.voice.client.screenshare;

import com.sun.jna.Platform;
import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.screenshare.FrameScaler;
import de.maxhenkel.voicechat.voice.client.screenshare.capture.CaptureBackend;
import de.maxhenkel.voicechat.voice.client.screenshare.capture.CaptureException;
import de.maxhenkel.voicechat.voice.client.screenshare.capture.MacCaptureBackend;
import de.maxhenkel.voicechat.voice.client.screenshare.capture.PortalCaptureBackend;
import de.maxhenkel.voicechat.voice.client.screenshare.capture.WindowsCaptureBackend;
import de.maxhenkel.voicechat.voice.client.screenshare.capture.X11CaptureBackend;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.awt.Rectangle;
import java.util.List;
import java.util.function.BooleanSupplier;

public class ScreenCapture implements AutoCloseable {

    private final CaptureBackend backend;
    @Nullable
    private final Rectangle region;
    private final FrameScaler scaler;

    private ScreenCapture(CaptureBackend backend, @Nullable Rectangle region) {
        this.backend = backend;
        this.region = region;
        this.scaler = new FrameScaler();
    }

    public static ScreenCapture open(ScreenCaptureSource source, int displayIndex, @Nullable Rectangle region, BooleanSupplier cancelled) throws CaptureException {
        String unsupportedKey = getUnsupportedKey(source);
        if (unsupportedKey != null) {
            throw new CaptureException(unsupportedKey);
        }
        Rectangle cropRegion = null;
        if (source == ScreenCaptureSource.REGION) {
            if (region == null || region.x < 0 || region.y < 0 || region.width <= 0 || region.height <= 0) {
                throw new CaptureException("message.voicechat.screen_share.invalid_region");
            }
            cropRegion = new Rectangle(region);
        }
        try {
            return new ScreenCapture(openBackend(source, displayIndex, cancelled), cropRegion);
        } catch (LinkageError e) {
            Voicechat.LOGGER.error("Failed to load native screen capture", e);
            throw new CaptureException("message.voicechat.screen_share.native_unavailable", String.valueOf(e.getMessage()));
        }
    }

    private static CaptureBackend openBackend(ScreenCaptureSource source, int displayIndex, BooleanSupplier cancelled) throws CaptureException {
        if (Platform.isWindows()) {
            return new WindowsCaptureBackend(displayIndex);
        }
        if (Platform.isMac()) {
            return new MacCaptureBackend(displayIndex);
        }
        if (usesSystemPicker()) {
            return new PortalCaptureBackend(source == ScreenCaptureSource.WINDOW, cancelled);
        }
        return new X11CaptureBackend(displayIndex);
    }

    public static boolean usesSystemPicker() {
        return Platform.isX11() && !Platform.isMac() && PortalCaptureBackend.isWaylandSession();
    }

    @Nullable
    public static Component getUnsupportedReason(ScreenCaptureSource source) {
        String key = getUnsupportedKey(source);
        return key == null ? null : Component.translatable(key);
    }

    @Nullable
    private static String getUnsupportedKey(ScreenCaptureSource source) {
        if (!Platform.isWindows() && !Platform.isMac() && !Platform.isX11()) {
            return "message.voicechat.screen_share.unsupported_platform";
        }
        if (source == ScreenCaptureSource.WINDOW && !usesSystemPicker()) {
            return "message.voicechat.screen_share.unsupported_window";
        }
        return null;
    }

    public static List<Rectangle> getDisplayBounds() {
        try {
            if (Platform.isWindows()) {
                return WindowsCaptureBackend.getDisplayBounds();
            }
            if (Platform.isMac()) {
                return MacCaptureBackend.getDisplayBounds();
            }
            if (usesSystemPicker()) {
                return List.of();
            }
            return X11CaptureBackend.getDisplayBounds();
        } catch (LinkageError | RuntimeException e) {
            Voicechat.LOGGER.warn("Failed to list displays: {}", e.getMessage());
            return List.of();
        }
    }

    public CapturedFrame capture(int maxWidth, int maxHeight, double scaleFactor) throws CaptureException {
        CaptureBackend.RawFrame frame = backend.grab();
        int cropX = 0;
        int cropY = 0;
        int cropWidth = frame.width();
        int cropHeight = frame.height();
        if (region != null) {
            Rectangle visible = region.intersection(new Rectangle(0, 0, frame.width(), frame.height()));
            if (visible.isEmpty()) {
                throw new CaptureException("message.voicechat.screen_share.invalid_region");
            }
            cropX = visible.x;
            cropY = visible.y;
            cropWidth = visible.width;
            cropHeight = visible.height;
        }
        int[] size = FrameScaler.fitSize(cropWidth, cropHeight, maxWidth, maxHeight, scaleFactor);
        int[] pixels = scaler.scale(frame.argb(), frame.stride(), cropX, cropY, cropWidth, cropHeight, size[0], size[1]);
        return new CapturedFrame(pixels, size[0], size[1]);
    }

    @Override
    public void close() {
        backend.close();
    }

    public record CapturedFrame(int[] argb, int width, int height) {
    }

}
