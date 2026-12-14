package de.maxhenkel.voicechat.voice.client.screenshare;

import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.awt.AWTException;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ScreenCapture {

    private final Robot robot;
    private final Rectangle area;
    private BufferedImage scaledImage;

    private ScreenCapture(Robot robot, Rectangle area) {
        this.robot = robot;
        this.area = area;
    }

    public static ScreenCapture create(ScreenCaptureSource source, int displayIndex, @Nullable Rectangle region) throws CaptureException {
        Component unsupported = getUnsupportedReason(source);
        if (unsupported != null) {
            throw new CaptureException(unsupported);
        }
        GraphicsDevice[] devices = getDevices();
        if (devices.length == 0) {
            throw new CaptureException(Component.translatable("message.voicechat.screen_share.no_display"));
        }
        GraphicsDevice device = devices[Math.clamp(displayIndex, 0, devices.length - 1)];
        Rectangle bounds = device.getDefaultConfiguration().getBounds();
        Rectangle area;
        if (source == ScreenCaptureSource.REGION) {
            if (region == null || region.width <= 0 || region.height <= 0) {
                throw new CaptureException(Component.translatable("message.voicechat.screen_share.invalid_region"));
            }
            area = new Rectangle(bounds.x + region.x, bounds.y + region.y, region.width, region.height).intersection(bounds);
            if (area.isEmpty()) {
                throw new CaptureException(Component.translatable("message.voicechat.screen_share.invalid_region"));
            }
        } else {
            area = bounds;
        }
        try {
            return new ScreenCapture(new Robot(device), area);
        } catch (AWTException | SecurityException | IllegalArgumentException e) {
            throw new CaptureException(Component.translatable("message.voicechat.screen_share.capture_failed", e.getMessage()));
        }
    }

    @Nullable
    public static Component getUnsupportedReason(ScreenCaptureSource source) {
        if (source == ScreenCaptureSource.WINDOW) {
            return Component.translatable("message.voicechat.screen_share.unsupported_window");
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            return Component.translatable("message.voicechat.screen_share.unsupported_macos");
        }
        if (isWayland()) {
            return Component.translatable("message.voicechat.screen_share.unsupported_wayland");
        }
        if (GraphicsEnvironment.isHeadless()) {
            return Component.translatable("message.voicechat.screen_share.unsupported_headless");
        }
        return null;
    }

    private static boolean isWayland() {
        String sessionType = System.getenv("XDG_SESSION_TYPE");
        return "wayland".equalsIgnoreCase(sessionType) || (System.getenv("WAYLAND_DISPLAY") != null && System.getenv("DISPLAY") == null);
    }

    private static GraphicsDevice[] getDevices() {
        try {
            return GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        } catch (RuntimeException e) {
            return new GraphicsDevice[0];
        }
    }

    public static List<Rectangle> getDisplayBounds() {
        if (GraphicsEnvironment.isHeadless()) {
            return List.of();
        }
        List<Rectangle> bounds = new ArrayList<>();
        for (GraphicsDevice device : getDevices()) {
            bounds.add(device.getDefaultConfiguration().getBounds());
        }
        return bounds;
    }

    public CapturedFrame capture(int maxWidth, int maxHeight, double scaleFactor) {
        BufferedImage capture = robot.createScreenCapture(area);
        double scale = Math.min(1D, Math.min((double) maxWidth / area.width, (double) maxHeight / area.height)) * Math.clamp(scaleFactor, 0.1D, 1D);
        int width = Math.max(1, (int) Math.round(area.width * scale));
        int height = Math.max(1, (int) Math.round(area.height * scale));
        if (scaledImage == null || scaledImage.getWidth() != width || scaledImage.getHeight() != height) {
            scaledImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        }
        Graphics2D graphics = scaledImage.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(capture, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        capture.flush();
        return new CapturedFrame(((DataBufferInt) scaledImage.getRaster().getDataBuffer()).getData(), width, height);
    }

    public Rectangle getArea() {
        return new Rectangle(area);
    }

    public record CapturedFrame(int[] argb, int width, int height) {
    }

    public static class CaptureException extends Exception {

        private final Component reason;

        public CaptureException(Component reason) {
            super(reason.getString());
            this.reason = reason;
        }

        public Component getReason() {
            return reason;
        }
    }

}
