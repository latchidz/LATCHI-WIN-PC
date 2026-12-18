package com.latchi.winpc.next.core.rfb;

/**
 * Android key code → X11 keysym mapping for RFB KeyEvent messages. The integer
 * constants mirror android.view.KeyEvent values on purpose: this class lives in
 * core/ (no Android dependencies) so the host test-suite can verify the mapping.
 * Returns -1 for unmapped codes; the Android layer then tries unicode chars.
 */
public final class RfbKeys {
    private RfbKeys() {}

    // Mirrored android.view.KeyEvent constants (stable public API values).
    static final int KEYCODE_DPAD_UP = 19, KEYCODE_DPAD_DOWN = 20, KEYCODE_DPAD_LEFT = 21, KEYCODE_DPAD_RIGHT = 22;
    static final int KEYCODE_A = 29, KEYCODE_Z = 54;
    static final int KEYCODE_ALT_LEFT = 57, KEYCODE_ALT_RIGHT = 58;
    static final int KEYCODE_SHIFT_LEFT = 59, KEYCODE_SHIFT_RIGHT = 60;
    static final int KEYCODE_TAB = 61, KEYCODE_SPACE = 62, KEYCODE_ENTER = 66, KEYCODE_DEL = 67;
    static final int KEYCODE_PAGE_UP = 92, KEYCODE_PAGE_DOWN = 93;
    static final int KEYCODE_ESCAPE = 111, KEYCODE_FORWARD_DEL = 112;
    static final int KEYCODE_CTRL_LEFT = 113, KEYCODE_CTRL_RIGHT = 114;
    static final int KEYCODE_META_LEFT = 117, KEYCODE_META_RIGHT = 118;
    static final int KEYCODE_MOVE_HOME = 122, KEYCODE_MOVE_END = 123, KEYCODE_INSERT = 124;
    static final int KEYCODE_F1 = 131, KEYCODE_F12 = 142;
    static final int KEYCODE_NUMPAD_0 = 144;

    /** X11 keysym for a mirrored Android key code, or -1 when unmapped. */
    public static long keysymForKeyCode(int code) {
        if (code >= KEYCODE_A && code <= KEYCODE_Z) return 'a' + (code - KEYCODE_A);
        if (code >= 7 && code <= 16) return '0' + (code - 7); // KEYCODE_0..9 = 7..16
        if (code >= KEYCODE_F1 && code <= KEYCODE_F12) return 0xFFBE + (code - KEYCODE_F1);
        switch (code) {
            case KEYCODE_ENTER: return 0xFF0D;
            case KEYCODE_TAB: return 0xFF09;
            case KEYCODE_ESCAPE: return 0xFF1B;
            case KEYCODE_SPACE: return 0x20;
            case KEYCODE_DEL: return 0xFF08;          // Backspace
            case KEYCODE_FORWARD_DEL: return 0xFFFF;  // Delete
            case KEYCODE_DPAD_UP: return 0xFF52;
            case KEYCODE_DPAD_DOWN: return 0xFF54;
            case KEYCODE_DPAD_LEFT: return 0xFF51;
            case KEYCODE_DPAD_RIGHT: return 0xFF53;
            case KEYCODE_SHIFT_LEFT: return 0xFFE1;
            case KEYCODE_SHIFT_RIGHT: return 0xFFE2;
            case KEYCODE_CTRL_LEFT: return 0xFFE3;
            case KEYCODE_CTRL_RIGHT: return 0xFFE4;
            case KEYCODE_ALT_LEFT: return 0xFFE9;
            case KEYCODE_ALT_RIGHT: return 0xFFEA;
            case KEYCODE_META_LEFT: return 0xFFEB;    // Win/Super
            case KEYCODE_META_RIGHT: return 0xFFEC;
            case KEYCODE_MOVE_HOME: return 0xFF50;
            case KEYCODE_MOVE_END: return 0xFF57;
            case KEYCODE_PAGE_UP: return 0xFF55;
            case KEYCODE_PAGE_DOWN: return 0xFF56;
            case KEYCODE_INSERT: return 0xFF63;
            default: return -1;
        }
    }

    /** Keysym for a printable character (Latin-1 chars map directly; basic punctuation). */
    public static long keysymForChar(char c) {
        if (c >= 0x20 && c <= 0x7E) return c;
        if (c >= 0xA0 && c <= 0xFF) return c;
        return -1;
    }
}
