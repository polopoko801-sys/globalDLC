package thunder.hack.lyrics3d.systems.event.impl.render;

import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * What the lyrics renderer needs from a 3D frame: the camera, the projection and the pose matrix.
 *
 * <p>The original listens to its own render event; this is a plain carrier so the engine does not depend on a
 * particular event bus. The module builds one per frame from our render hook.
 */
public final class Render3DEvent {
    private final MatrixStack matrices;
    private final Matrix4f projection;
    private final Vec3d cameraPos;
    private final Quaternionf cameraRotation;

    public Render3DEvent(MatrixStack matrices, Matrix4f projection, Vec3d cameraPos, Quaternionf cameraRotation) {
        this.matrices = matrices;
        this.projection = projection;
        this.cameraPos = cameraPos;
        this.cameraRotation = cameraRotation;
    }

    public MatrixStack getMatrices() {
        return matrices;
    }

    public Matrix4f getPositionMatrix() {
        return matrices.peek().getPositionMatrix();
    }

    public Matrix4f getProjectionMatrix() {
        return projection;
    }

    public Vec3d getCameraPos() {
        return cameraPos;
    }

    public Quaternionf getCameraRotation() {
        return cameraRotation;
    }
}
