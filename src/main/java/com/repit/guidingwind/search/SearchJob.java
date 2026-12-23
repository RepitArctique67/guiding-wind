package com.repit.guidingwind.search;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * A search that advances in small steps. A step must be short (one candidate) so the job can be
 * time-sliced on the server thread, or looped on a background thread.
 */
public interface SearchJob {

    /** Does one unit of work. Returns true when the job is finished. */
    boolean step();

    /** Result once finished, or null if nothing was found. */
    @Nullable
    BlockPos result();

    /** Current search radius in blocks, for progress messages. */
    int radius();
}
