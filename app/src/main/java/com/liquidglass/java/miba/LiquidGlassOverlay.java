package com.liquidglass.java.miba;

/** Marker for views that must not be recorded into the root backdrop. */
public interface LiquidGlassOverlay {
    /**
     * 自带显式背景板（setBackdrop）的玻璃不依赖窗口录制，
     * 捕获时不应该被隐藏/恢复，否则会出现闪烁或长时间透明。
     */
    default boolean hasExplicitBackdrop() { return false; }
}
