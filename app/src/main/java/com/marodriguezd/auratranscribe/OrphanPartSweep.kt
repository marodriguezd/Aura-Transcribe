package com.marodriguezd.auratranscribe

import java.io.File

/**
 * Selection and removal of orphaned download temp files.
 *
 * A download writes its bytes to `<model>.gguf.part` and only
 * the owning job ever deletes or promotes that file. If the process
 * dies mid-download (kill, reboot, OOM) the temp file is left behind
 * in `models/` or `llm_models/` forever: the Models list
 * only shows `*.gguf`, so nothing surfaces it and nothing
 * reclaims the space — up to the full size of a model. This sweep is
 * the startup counterpart: every `.part` file that no job of the
 * queue about to run owns is an orphan by construction, because a
 * download's temp file is only ever touched by its own job and jobs
 * run one at a time in a single process.
 *
 * Only names ending exactly in `.part` match. The manual
 * import's temp files (`<name>.part<timestamp>`, written by
 * `ModelsActivity`) deliberately do not: an import can be in
 * flight while a download starts, and its temp file is not this
 * sweep's to take.
 */
object OrphanPartSweep {
    const val PART_SUFFIX = ".part"

    /** True for the temp name a download job writes to. */
    @JvmStatic
    fun isPartFile(fileName: String?): Boolean {
        return fileName != null && fileName.endsWith(PART_SUFFIX)
    }

    /**
     * The orphaned temp files in `dir`: regular files named
     * `*.part` whose name is not in `activePartNames` (the
     * temp names of the jobs about to run). A missing or unreadable
     * directory has no orphans.
     */
    @JvmStatic
    fun orphanParts(dir: File?, activePartNames: Set<String>?): List<File> {
        val orphans = ArrayList<File>()
        if (dir == null) return orphans
        val entries = dir.listFiles() ?: return orphans
        for (entry in entries) {
            if (!entry.isFile) continue
            val name = entry.name
            if (!isPartFile(name)) continue
            if (activePartNames != null && activePartNames.contains(name)) continue
            orphans.add(entry)
        }
        return orphans
    }

    /** Deletes every orphan in `dir`; returns the bytes reclaimed. */
    @JvmStatic
    fun sweep(dir: File?, activePartNames: Set<String>?): Long {
        var reclaimed: Long = 0
        for (orphan in orphanParts(dir, activePartNames)) {
            val size = orphan.length()
            if (orphan.delete()) reclaimed += size
        }
        return reclaimed
    }
}
