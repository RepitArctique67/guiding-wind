package com.repit.guidingwind.client.screen;

import com.mojang.blaze3d.vertex.VertexBuffer;
import java.util.List;

/** Lets other client parts build a block mesh the way the book's previews do. */
public final class PreviewMeshAccess {
    public static VertexBuffer build(List<Long> voxels) {
        return PreviewMesh.build(voxels);
    }

    private PreviewMeshAccess() {}
}
