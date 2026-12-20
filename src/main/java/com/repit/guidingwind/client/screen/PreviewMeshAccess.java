package com.repit.guidingwind.client.screen;

/** Lets other client parts build a block mesh the way the book's previews do. */
public final class PreviewMeshAccess {
    public static com.mojang.blaze3d.vertex.VertexBuffer build(java.util.List<Long> voxels) {
        return PreviewMesh.build(voxels);
    }

    private PreviewMeshAccess() {}
}
