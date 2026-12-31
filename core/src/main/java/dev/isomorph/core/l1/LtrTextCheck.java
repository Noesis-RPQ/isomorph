package dev.isomorph.core.l1;

import java.util.Objects;

public final class LtrTextCheck {
    public static final int LTR_LIMIT = 0x0590;

    private LtrTextCheck() {}

    public static boolean isStrictlyLtr(CharSequence s) {
        if (s == null) {
            return true;
        }
        if (s instanceof String str) {
            return isStrictlyLtr(str);
        }
        int len = s.length();
        int i = 0;
        int limit = len & ~3;
        for (; i < limit; i += 4) {
            char c0 = s.charAt(i);
            char c1 = s.charAt(i + 1);
            char c2 = s.charAt(i + 2);
            char c3 = s.charAt(i + 3);
            if ((c0 | c1 | c2 | c3) >= LTR_LIMIT) {
                if (c0 >= LTR_LIMIT || c1 >= LTR_LIMIT || c2 >= LTR_LIMIT || c3 >= LTR_LIMIT) {
                    return false;
                }
            }
        }
        for (; i < len; i++) {
            if (s.charAt(i) >= LTR_LIMIT) {
                return false;
            }
        }
        return true;
    }

    public static boolean isStrictlyLtr(String s) {
        if (s == null) {
            return true;
        }
        int len = s.length();
        int i = 0;
        int limit = len & ~3;
        for (; i < limit; i += 4) {
            char c0 = s.charAt(i);
            char c1 = s.charAt(i + 1);
            char c2 = s.charAt(i + 2);
            char c3 = s.charAt(i + 3);
            if ((c0 | c1 | c2 | c3) >= LTR_LIMIT) {
                if (c0 >= LTR_LIMIT || c1 >= LTR_LIMIT || c2 >= LTR_LIMIT || c3 >= LTR_LIMIT) {
                    return false;
                }
            }
        }
        for (; i < len; i++) {
            if (s.charAt(i) >= LTR_LIMIT) {
                return false;
            }
        }
        return true;
    }

    public static boolean isStrictlyLtr(char[] chars, int offset, int length) {
        if (chars == null) {
            return true;
        }
        Objects.checkFromIndexSize(offset, length, chars.length);
        int i = offset;
        int end = offset + length;
        int limit = offset + (length & ~3);
        for (; i < limit; i += 4) {
            char c0 = chars[i];
            char c1 = chars[i + 1];
            char c2 = chars[i + 2];
            char c3 = chars[i + 3];
            if ((c0 | c1 | c2 | c3) >= LTR_LIMIT) {
                if (c0 >= LTR_LIMIT || c1 >= LTR_LIMIT || c2 >= LTR_LIMIT || c3 >= LTR_LIMIT) {
                    return false;
                }
            }
        }
        for (; i < end; i++) {
            if (chars[i] >= LTR_LIMIT) {
                return false;
            }
        }
        return true;
    }

    public static boolean isStrictlyLtrCodePoint(int cp) {
        return cp >= 0 && cp < LTR_LIMIT;
    }
}
