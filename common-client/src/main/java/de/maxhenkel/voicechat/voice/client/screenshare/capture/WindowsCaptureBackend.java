package de.maxhenkel.voicechat.voice.client.screenshare.capture;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.win32.W32APIOptions;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

public class WindowsCaptureBackend implements CaptureBackend {

    private static final int CAPTUREBLT = 0x40000000;
    private static final int CURSOR_SHOWING = 1;
    private static final int DI_NORMAL = 3;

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
        drawCursor();
        int lines = GDI32.INSTANCE.GetDIBits(memoryContext, bitmap, 0, area.height, pixelMemory, bitmapInfo, WinGDI.DIB_RGB_COLORS);
        if (lines != area.height) {
            throw new CaptureException("message.voicechat.screen_share.capture_failed", "GetDIBits");
        }
        pixelMemory.read(0L, pixels, 0, pixels.length);
        return new RawFrame(pixels, area.width, area.height, area.width);
    }

    private void drawCursor() {
        CursorUser32.CURSORINFO cursorInfo = new CursorUser32.CURSORINFO();
        cursorInfo.cbSize = cursorInfo.size();
        if (!CursorUser32.INSTANCE.GetCursorInfo(cursorInfo) || (cursorInfo.flags & CURSOR_SHOWING) == 0 || cursorInfo.hCursor == null) {
            return;
        }
        WinDef.HICON icon = new WinDef.HICON(cursorInfo.hCursor);
        WinGDI.ICONINFO iconInfo = new WinGDI.ICONINFO();
        int hotspotX = 0;
        int hotspotY = 0;
        if (User32.INSTANCE.GetIconInfo(icon, iconInfo)) {
            hotspotX = iconInfo.xHotspot;
            hotspotY = iconInfo.yHotspot;
            if (iconInfo.hbmMask != null) {
                GDI32.INSTANCE.DeleteObject(iconInfo.hbmMask);
            }
            if (iconInfo.hbmColor != null) {
                GDI32.INSTANCE.DeleteObject(iconInfo.hbmColor);
            }
        }
        CursorUser32.INSTANCE.DrawIconEx(memoryContext, cursorInfo.x - hotspotX - area.x, cursorInfo.y - hotspotY - area.y, icon, 0, 0, 0, null, DI_NORMAL);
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

    interface CursorUser32 extends Library {

        CursorUser32 INSTANCE = Native.load("user32", CursorUser32.class, W32APIOptions.DEFAULT_OPTIONS);

        boolean GetCursorInfo(CURSORINFO cursorInfo);

        boolean DrawIconEx(WinDef.HDC context, int x, int y, WinDef.HICON icon, int width, int height, int step, Pointer brush, int flags);

        @Structure.FieldOrder({"cbSize", "flags", "hCursor", "x", "y"})
        class CURSORINFO extends Structure {
            public int cbSize;
            public int flags;
            public Pointer hCursor;
            public int x;
            public int y;
        }
    }

}
