package com.repit.guidingwind.client.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import java.util.List;

/** Lets other client parts build and draw a block mesh the way the book's previews do. */
public final class PreviewMeshAccess {
    public static VertexBuffer build(List<Long> voxels) {
        return PreviewMesh.build(voxels);
    }

    /** Draws it where the pose stands; nothing when it is null. */
    public static void draw(VertexBuffer mesh, PoseStack pose) {
        PreviewMesh.draw(mesh, pose);
    }

    private PreviewMeshAccess() {}
}
