package de.maxhenkel.voicechat.voice.client.screenshare.capture;

import com.sun.jna.Memory;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

public class WindowsCaptureBackend implements CaptureBackend {

    private static final int CAPTUREBLT = 0x40000000;

    private final Rectangle area;
    private final WinDef.HDC screenContext;
    private final WinDef.HDC memoryContext;
    private final WinDef.HBITMAP bitmap;
    private final WinNT.HANDLE previousObject;
    private final WinGDI.BITMAPINFO bitmapInfo;
    private final Memory pixelMemory;
    private final int[] pixels;

    public WindowsCaptureBackend(int displayIndex) throws CaptureException {
        List<Rectangle> displays = getDisplayBounds();
        if (displays.isEmpty()) {
            throw new CaptureException("message.voicechat.screen_share.no_display");
        }
        area = displays.get(Math.clamp(displayIndex, 0, displays.size() - 1));
        screenContext = User32.INSTANCE.GetDC(null);
        if (screenContext == null) {
            throw new CaptureException("message.voicechat.screen_share.capture_failed", "GetDC");
        }
        memoryContext = GDI32.INSTANCE.CreateCompatibleDC(screenContext);
        bitmap = GDI32.INSTANCE.CreateCompatibleBitmap(screenContext, area.width, area.height);
        if (memoryContext == null || bitmap == null) {
            releaseHandles(null);
            throw new CaptureException("message.voicechat.screen_share.capture_failed", "CreateCompatibleBitmap");
        }
        previousObject = GDI32.INSTANCE.SelectObject(memoryContext, bitmap);
        bitmapInfo = new WinGDI.BITMAPINFO();
        bitmapInfo.bmiHeader.biWidth = area.width;
        bitmapInfo.bmiHeader.biHeight = -area.height;
        bitmapInfo.bmiHeader.biPlanes = 1;
        bitmapInfo.bmiHeader.biBitCount = 32;
        bitmapInfo.bmiHeader.biCompression = WinGDI.BI_RGB;
        pixelMemory = new Memory((long) area.width * area.height * Integer.BYTES);
        pixels = new int[area.width * area.height];
    }

    public static List<Rectangle> getDisplayBounds() {
        List<Rectangle> displays = new ArrayList<>();
        User32.INSTANCE.EnumDisplayMonitors(null, null, new WinUser.MONITORENUMPROC() {
            @Override
            public int apply(WinUser.HMONITOR monitor, WinDef.HDC context, WinDef.RECT rect, WinDef.LPARAM data) {
                displays.add(new Rectangle(rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top));
                return 1;
            }
        }, new WinDef.LPARAM(0L));
        return displays;
    }

    @Override
    public RawFrame grab() throws CaptureException {
        if (!GDI32.INSTANCE.BitBlt(memoryContext, 0, 0, area.width, area.height, screenContext, area.x, area.y, GDI32.SRCCOPY | CAPTUREBLT)) {
            throw new CaptureException("message.voicechat.screen_share.capture_failed", "BitBlt");
        }
        int lines = GDI32.INSTANCE.GetDIBits(memoryContext, bitmap, 0, area.height, pixelMemory, bitmapInfo, WinGDI.DIB_RGB_COLORS);
        if (lines != area.height) {
            throw new CaptureException("message.voicechat.screen_share.capture_failed", "GetDIBits");
        }
        pixelMemory.read(0L, pixels, 0, pixels.length);
        return new RawFrame(pixels, area.width, area.height, area.width);
    }

    @Override
    public void close() {
        releaseHandles(previousObject);
    }

    private void releaseHandles(WinNT.HANDLE restoreObject) {
        if (memoryContext != null && restoreObject != null) {
            GDI32.INSTANCE.SelectObject(memoryContext, restoreObject);
        }
        if (bitmap != null) {
            GDI32.INSTANCE.DeleteObject(bitmap);
        }
        if (memoryContext != null) {
            GDI32.INSTANCE.DeleteDC(memoryContext);
        }
        if (screenContext != null) {
            User32.INSTANCE.ReleaseDC(null, screenContext);
        }
    }

}
