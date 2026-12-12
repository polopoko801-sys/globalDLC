package thunder.hack.utility.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.MatrixUtil;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * BK's {@code ScissorUtility}, ported with their stack semantics: every push intersects the new rectangle
 * with the one already active, so a nested panel can never draw outside its parent, and {@link #pop()}
 * restores the previous rectangle instead of switching clipping off.
 *
 * <p>Only the {@link MatrixStack} overloads are gone - 1.21.11's GUI pose is a {@code Matrix3x2f}, so the
 * rectangle is transformed by a {@link Matrix4f} here, which is what every caller in this client has.
 */
public final class ScissorUtility {
    private static final Deque<ScissorRect> STACK = new ArrayDeque<>();

    private static void apply(ScissorRect rect) {
        var window = MinecraftClient.getInstance().getWindow();
        int height = window.getFramebufferHeight();
        double scale = window.getScaleFactor();
        float left = rect.x * (float) scale;
        float top = rect.y * (float) scale;
        float right = (rect.x + rect.w) * (float) scale;
        float bottom = (rect.y + rect.h) * (float) scale;
        int sx = (int) Math.floor(left);
        int sy = (int) Math.floor(height - Math.ceil(bottom) + 0.5);
        int sw = (int) Math.max(0f, (int) Math.ceil(right) - sx);
        int sh = (int) Math.max(0f, (int) Math.ceil(bottom) - (int) Math.floor(top) - 1f);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(sx, sy, sw, sh);
    }

    public static void push(float x, float y, float width, float height) {
        push(new ScissorRect(x, y, width, height));
    }

    public static void push(Matrix4f transform, float x, float y, float width, float height) {
        ScissorRect rect = new ScissorRect(x, y, width, height);
        if (transform != null) rect = rect.transform(transform);
        push(rect);
    }

    private static void push(ScissorRect rect) {
        if (!STACK.isEmpty()) rect = intersect(STACK.peek(), rect);
        STACK.push(rect);
        apply(rect);
    }

    public static void pop() {
        if (!STACK.isEmpty()) STACK.pop();
        if (!STACK.isEmpty()) apply(STACK.peek());
        else GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    public static boolean isScissorEnabled() {
        return !STACK.isEmpty();
    }

    public static void clear() {
        STACK.clear();
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    public static int getStackSize() {
        return STACK.size();
    }

    private static ScissorRect intersect(ScissorRect a, ScissorRect b) {
        float left = Math.max(a.left(), b.left());
        float top = Math.max(a.top(), b.top());
        float right = Math.min(a.right(), b.right());
        float bottom = Math.min(a.bottom(), b.bottom());
        return new ScissorRect(left, top, Math.max(0f, right - left), Math.max(0f, bottom - top));
    }

    public static final class ScissorRect {
        final float x, y, w, h;

        ScissorRect(float x, float y, float w, float h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        float left() {
            return x;
        }

        float top() {
            return y;
        }

        float right() {
            return x + w;
        }

        float bottom() {
            return y + h;
        }

        private ScissorRect transform(Matrix4f matrix) {
            if (MatrixUtil.isIdentity(matrix)) return new ScissorRect(x, y, w, h);
            Vector3f a = new Vector3f(x, y, 0f);
            Vector3f b = new Vector3f(x + w, y + h, 0f);
            matrix.transformPosition(a);
            matrix.transformPosition(b);
            return new ScissorRect(a.x, a.y, b.x - a.x, b.y - a.y);
        }
    }

    private ScissorUtility() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }
}
