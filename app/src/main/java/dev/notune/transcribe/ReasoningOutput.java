package dev.notune.transcribe;

/** Drops the reasoning blocks a local model may emit before its answer. */
final class ReasoningOutput {
    private static final String OPEN_TAG = "\u003cthink\u003e";
    private static final String CLOSE_TAG = "\u003c/think\u003e";

    private ReasoningOutput() {}

    static String stripThinkBlocks(String input) {
        String lower = input.toLowerCase(java.util.Locale.ROOT);
        final String openTag = OPEN_TAG;
        final String closeTag = CLOSE_TAG;

        if (!lower.contains(openTag) && !lower.contains(closeTag)) return input;

        StringBuilder out = new StringBuilder(input.length());
        int cursor = 0;

        int firstClose = lower.indexOf(closeTag);
        if (firstClose >= 0) {
            int firstOpen = lower.indexOf(openTag);
            if (firstOpen < 0 || firstClose < firstOpen) cursor = firstClose + closeTag.length();
        }

        while (cursor < input.length()) {
            int openIdx = lower.indexOf(openTag, cursor);
            if (openIdx >= 0) {
                out.append(input, cursor, openIdx);
                int afterOpen = openIdx + openTag.length();
                int closeIdx = lower.indexOf(closeTag, afterOpen);
                if (closeIdx >= 0) {
                    cursor = closeIdx + closeTag.length();
                } else {
                    break;
                }
            } else {
                out.append(input, cursor, input.length());
                break;
            }
        }
        return out.toString();
    }
}
