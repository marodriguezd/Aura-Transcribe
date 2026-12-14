package com.marodriguezd.auratranscribe;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Selection and removal of orphaned download temp files.
 *
 * <p>A download writes its bytes to {@code <model>.gguf.part} and only
 * the owning job ever deletes or promotes that file. If the process
 * dies mid-download (kill, reboot, OOM) the temp file is left behind
 * in {@code models/} or {@code llm_models/} forever: the Models list
 * only shows {@code *.gguf}, so nothing surfaces it and nothing
 * reclaims the space — up to the full size of a model. This sweep is
 * the startup counterpart: every {@code .part} file that no job of the
 * queue about to run owns is an orphan by construction, because a
 * download's temp file is only ever touched by its own job and jobs
 * run one at a time in a single process.
 *
 * <p>Only names ending exactly in {@code .part} match. The manual
 * import's temp files ({@code <name>.part<timestamp>}, written by
 * {@code ModelsActivity}) deliberately do not: an import can be in
 * flight while a download starts, and its temp file is not this
 * sweep's to take.
 */
final class OrphanPartSweep {

    static final String PART_SUFFIX = ".part";

    private OrphanPartSweep() {}

    /** True for the temp name a download job writes to. */
    static boolean isPartFile(String fileName) {
        return fileName != null && fileName.endsWith(PART_SUFFIX);
    }

    /**
     * The orphaned temp files in {@code dir}: regular files named
     * {@code *.part} whose name is not in {@code activePartNames} (the
     * temp names of the jobs about to run). A missing or unreadable
     * directory has no orphans.
     */
    static List<File> orphanParts(File dir, Set<String> activePartNames) {
        List<File> orphans = new ArrayList<>();
        if (dir == null) return orphans;
        File[] entries = dir.listFiles();
        if (entries == null) return orphans;
        for (File entry : entries) {
            if (!entry.isFile()) continue;
            String name = entry.getName();
            if (!isPartFile(name)) continue;
            if (activePartNames != null && activePartNames.contains(name)) continue;
            orphans.add(entry);
        }
        return orphans;
    }

    /** Deletes every orphan in {@code dir}; returns the bytes reclaimed. */
    static long sweep(File dir, Set<String> activePartNames) {
        long reclaimed = 0;
        for (File orphan : orphanParts(dir, activePartNames)) {
            long size = orphan.length();
            if (orphan.delete()) reclaimed += size;
        }
        return reclaimed;
    }
}
