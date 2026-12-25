package pers.XiaoShadiao.skydiao.utils.web;

import com.mojang.blaze3d.platform.InputConstants;

/**
 * GLFW 按键到 CDP Input.dispatchKeyEvent 字段的映射。
 */
final class WebKeyMap {

    static final class KeyInfo {
        final String key;
        final String code;
        final int vk;

        KeyInfo(String key, String code, int vk) {
            this.key = key;
            this.code = code;
            this.vk = vk;
        }
    }

    private WebKeyMap() {
    }

    /**
     * 只取 Windows 虚拟键码，供 CEF 的 SendKeyEvent 使用。
     */
    static int vk(int glfwKey) {
        KeyInfo info = map(glfwKey, 0);
        return info == null ? 0 : info.vk;
    }

    static KeyInfo map(int glfwKey, int glfwModifiers) {
        boolean shift = (glfwModifiers & 1) != 0;

        if (glfwKey >= InputConstants.KEY_A && glfwKey <= InputConstants.KEY_Z) {
            int index = glfwKey - InputConstants.KEY_A;
            char upper = (char) ('A' + index);
            char lower = (char) ('a' + index);
            // 26.3 的 key() 是扫描码，Windows 虚拟键码需要另算
            return new KeyInfo(shift ? String.valueOf(upper) : String.valueOf(lower),
                    "Key" + upper, upper);
        }
        if (glfwKey >= InputConstants.KEY_1 && glfwKey <= InputConstants.KEY_0) {
            int digit = (glfwKey - InputConstants.KEY_1 + 1) % 10;
            char ch = (char) ('0' + digit);
            return new KeyInfo(String.valueOf(ch), "Digit" + ch, ch);
        }
        if (glfwKey >= InputConstants.KEY_F1 && glfwKey <= InputConstants.KEY_F12) {
            int index = glfwKey - InputConstants.KEY_F1 + 1;
            return new KeyInfo("F" + index, "F" + index, 111 + index);
        }

        switch (glfwKey) {
            case InputConstants.KEY_SPACE:
                return new KeyInfo(" ", "Space", 32);
            case InputConstants.KEY_RETURN:
                return new KeyInfo("Enter", "Enter", 13);
            case InputConstants.KEY_BACKSPACE:
                return new KeyInfo("Backspace", "Backspace", 8);
            case InputConstants.KEY_TAB:
                return new KeyInfo("Tab", "Tab", 9);
            case InputConstants.KEY_ESCAPE:
                return new KeyInfo("Escape", "Escape", 27);
            case InputConstants.KEY_DELETE:
                return new KeyInfo("Delete", "Delete", 46);
            case InputConstants.KEY_INSERT:
                return new KeyInfo("Insert", "Insert", 45);
            case InputConstants.KEY_LEFT:
                return new KeyInfo("ArrowLeft", "ArrowLeft", 37);
            case InputConstants.KEY_UP:
                return new KeyInfo("ArrowUp", "ArrowUp", 38);
            case InputConstants.KEY_RIGHT:
                return new KeyInfo("ArrowRight", "ArrowRight", 39);
            case InputConstants.KEY_DOWN:
                return new KeyInfo("ArrowDown", "ArrowDown", 40);
            case InputConstants.KEY_HOME:
                return new KeyInfo("Home", "Home", 36);
            case InputConstants.KEY_END:
                return new KeyInfo("End", "End", 35);
            case InputConstants.KEY_PAGEUP:
                return new KeyInfo("PageUp", "PageUp", 33);
            case InputConstants.KEY_PAGEDOWN:
                return new KeyInfo("PageDown", "PageDown", 34);
            case InputConstants.KEY_LSHIFT:
                return new KeyInfo("Shift", "ShiftLeft", 16);
            case InputConstants.KEY_RSHIFT:
                return new KeyInfo("Shift", "ShiftRight", 16);
            case InputConstants.KEY_LCONTROL:
                return new KeyInfo("Control", "ControlLeft", 17);
            case InputConstants.KEY_RCONTROL:
                return new KeyInfo("Control", "ControlRight", 17);
            case InputConstants.KEY_LALT:
                return new KeyInfo("Alt", "AltLeft", 18);
            case InputConstants.KEY_RALT:
                return new KeyInfo("Alt", "AltRight", 18);
            case InputConstants.KEY_COMMA:
                return new KeyInfo(",", "Comma", 188);
            case InputConstants.KEY_PERIOD:
                return new KeyInfo(".", "Period", 190);
            case InputConstants.KEY_SLASH:
                return new KeyInfo("/", "Slash", 191);
            case InputConstants.KEY_SEMICOLON:
                return new KeyInfo(";", "Semicolon", 186);
            case InputConstants.KEY_APOSTROPHE:
                return new KeyInfo("'", "Quote", 222);
            case InputConstants.KEY_LBRACKET:
                return new KeyInfo("[", "BracketLeft", 219);
            case InputConstants.KEY_RBRACKET:
                return new KeyInfo("]", "BracketRight", 221);
            case InputConstants.KEY_BACKSLASH:
                return new KeyInfo("\\", "Backslash", 220);
            case InputConstants.KEY_MINUS:
                return new KeyInfo("-", "Minus", 189);
            case InputConstants.KEY_EQUALS:
                return new KeyInfo("=", "Equal", 187);
            case InputConstants.KEY_GRAVE:
                return new KeyInfo("`", "Backquote", 192);
            default:
                return null;
        }
    }
}
