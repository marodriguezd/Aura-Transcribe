package dev.notune.transcribe;

import java.util.LinkedHashSet;
import java.util.Set;

public final class SubtitleDisplayStabilizer {
    private String previousPartialHypothesis = "";
    private String lockedPrefix = "";
    private String lastAgreedPrefix = "";
    private int agreementCount = 0;
    private long firstVisibleSegmentId = 0L;
    private int firstVisibleCharOffset = 0;
    private long maxSegmentId = 0L;
    private final Set<Long> scrolledOffSegments = new LinkedHashSet<>();

    public SubtitleDisplayStabilizer() {
    }

    public String stabilize(String candidate) {
        if (candidate == null) candidate = "";
        if (previousPartialHypothesis.isEmpty()) {
            previousPartialHypothesis = candidate;
            return candidate;
        }

        String lcp = isCjkDominant(previousPartialHypothesis) && isCjkDominant(candidate)
                ? longestCommonPrefix(previousPartialHypothesis, candidate)
                : longestCommonWordPrefix(previousPartialHypothesis, candidate);

        if (!lcp.isEmpty() && lcp.length() > lockedPrefix.length()) {
            if (lcp.equals(lastAgreedPrefix)) {
                agreementCount++;
            } else {
                lastAgreedPrefix = lcp;
                agreementCount = 1;
            }
            if (agreementCount >= 2) {
                lockedPrefix = lcp;
                agreementCount = 0;
            }
        } else if (lcp.equals(lockedPrefix) && !lockedPrefix.isEmpty()) {
            lastAgreedPrefix = lcp;
        }

        String result;
        if (!lockedPrefix.isEmpty()) {
            int common = commonPrefixLength(candidate, lockedPrefix);
            if (candidate.startsWith(lockedPrefix)
                    || common * 5 >= lockedPrefix.length() * 3) {
                result = mergeLockedPrefixWithCandidate(lockedPrefix, candidate);
            } else {
                result = candidate;
            }
        } else {
            result = candidate;
        }

        previousPartialHypothesis = candidate;
        return result;
    }

    public String stabilizePartial(String candidate) {
        return stabilize(candidate);
    }

    public String update(String candidate) {
        return stabilize(candidate);
    }

    public String process(String candidate) {
        return stabilize(candidate);
    }

    public String apply(String candidate) {
        return stabilize(candidate);
    }

    public void resetUtterance() {
        previousPartialHypothesis = "";
        lockedPrefix = "";
        lastAgreedPrefix = "";
        agreementCount = 0;
    }

    public void reset() {
        resetUtterance();
    }

    public String getLockedPrefix() {
        return lockedPrefix;
    }

    public String getPreviousPartialHypothesis() {
        return previousPartialHypothesis;
    }

    public int getAgreementCount() {
        return agreementCount;
    }

    public static int commonPrefixLength(String a, String b) {
        if (a == null || b == null) return 0;
        int n = Math.min(a.length(), b.length());
        int i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) i++;

        while (i > 0 && Character.isWhitespace(a.charAt(i - 1))) i--;
        return i;
    }

    public static String longestCommonPrefix(String a, String b) {
        if (a == null || b == null) return "";
        int n = Math.min(a == null ? 0 : a.length(), b == null ? 0 : b.length());
        int i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) i++;
        return a.substring(0, i);
    }

    public static String longestCommonWordPrefix(String a, String b) {
        if (a == null || b == null) return "";
        String[] wa = a.trim().split("\\s+");
        String[] wb = b.trim().split("\\s+");
        if (a.trim().isEmpty() || b.trim().isEmpty()) return "";
        int n = Math.min(wa.length, wb.length);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (wa[i].equals(wb[i])) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(wa[i]);
            } else {
                break;
            }
        }
        return sb.toString();
    }

    public static String mergeLockedPrefixWithCandidate(String lockedPrefix, String candidate) {
        if (lockedPrefix == null || lockedPrefix.isEmpty()) {
            return candidate == null ? "" : candidate;
        }
        if (candidate == null) candidate = "";
        if (candidate.startsWith(lockedPrefix)) {
            return lockedPrefix + candidate.substring(lockedPrefix.length());
        }
        if (isCjkDominant(lockedPrefix) && isCjkDominant(candidate)) {
            return candidate.length() >= lockedPrefix.length()
                    ? lockedPrefix + candidate.substring(lockedPrefix.length())
                    : lockedPrefix;
        }
        String trimmedPrefix = lockedPrefix.trim();
        if (trimmedPrefix.isEmpty()) return candidate;
        String[] lockedWords = trimmedPrefix.split("\\s+");
        String trimmedCandidate = candidate.trim();
        if (trimmedCandidate.isEmpty()) return lockedPrefix;
        String[] candWords = trimmedCandidate.split("\\s+");
        if (candWords.length <= lockedWords.length) {
            return lockedPrefix;
        }
        StringBuilder sb = new StringBuilder(trimmedPrefix);
        for (int i = lockedWords.length; i < candWords.length; i++) {
            sb.append(' ').append(candWords[i]);
        }
        return sb.toString();
    }

    public static boolean isCjkDominant(String s) {
        if (s == null || s.isEmpty()) return false;
        int cjk = 0, total = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) continue;
            total++;
            if ((c >= 0x4E00 && c <= 0x9FFF)
                    || (c >= 0x3040 && c <= 0x30FF)
                    || (c >= 0xAC00 && c <= 0xD7AF)
                    || (c >= 0x3400 && c <= 0x4DBF)) {
                cjk++;
            }
        }
        return total > 0 && cjk * 2 >= total;
    }

    private static boolean isCjk(String s) {
        return isCjkDominant(s);
    }

    public static int withPartialAlpha(int baseTextColor) {
        int origAlpha = (baseTextColor >>> 24) & 0xFF;
        int partialAlpha = (origAlpha * 191) / 255;
        return (baseTextColor & 0x00FFFFFF) | (partialAlpha << 24);
    }

    public void registerSegment(long segmentId) {
        if (segmentId > maxSegmentId) maxSegmentId = segmentId;
    }

    public long nextSegmentId() {
        maxSegmentId++;
        return maxSegmentId;
    }

    public void advanceFirstVisibleSegmentIndex(int candidate) {
        if (candidate > firstVisibleSegmentId) {
            firstVisibleSegmentId = candidate;
        }
    }

    public void advanceFirstVisibleSegment(long candidate) {
        if (candidate > firstVisibleSegmentId) {
            firstVisibleSegmentId = candidate;
        }
    }

    public void advanceFirstVisibleCharOffset(int candidate) {
        if (candidate > firstVisibleCharOffset) {
            firstVisibleCharOffset = candidate;
        }
    }

    public long getFirstVisibleSegmentId() {
        return firstVisibleSegmentId;
    }

    public int getFirstVisibleSegmentIndex() {
        return (int) firstVisibleSegmentId;
    }

    public int getFirstVisibleCharOffset() {
        return firstVisibleCharOffset;
    }

    public void markScrolledOff(long segmentId) {
        scrolledOffSegments.add(segmentId);
    }

    public boolean isScrolledOff(long segmentId) {
        return scrolledOffSegments.contains(segmentId);
    }

    public Set<Long> getScrolledOffSegments() {
        return scrolledOffSegments;
    }

    public void resetWindow() {
        firstVisibleSegmentId = 0L;
        firstVisibleCharOffset = 0;
        maxSegmentId = 0L;
        scrolledOffSegments.clear();
    }
}
