package thunder.hack.features.modules.waypoints;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import thunder.hack.core.Managers;
import thunder.hack.core.manager.world.WayPointManager;
import thunder.hack.features.modules.Module;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.Bind;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.Render3DEngine;

import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * BKClient's Waypoints: saved locations per server and dimension, drawn as liquid-glass cards with the name, live
 * distance and a ring marker on the spot. AddKey (or enabling it with no points) opens the "add here" window.
 */
public final class Waypoints extends Module {
    public Waypoints() {
        super("Waypoints", Category.WAYPOINTS);
    }

    public final Setting<Bind> addKey = new Setting<>("AddKey", new Bind(-1, false, false));
    private final Setting<Float> scale = new Setting<>("Scale", 1f, 0.5f, 2f);
    private final Setting<Boolean> line = new Setting<>("Line", true);
    private final Setting<Boolean> legacy = new Setting<>("CommandPoints", true);

    private String activeScope = "", activeDimension = "";
    private List<WaypointStore.Point> visible = List.of();
    private long appearedAt;
    private boolean readError, keyWasDown;

    /** The world a point belongs to: the singleplayer save or the server address. Empty outside a world. */
    public static String scope() {
        if (mc.world == null) return "";
        if (mc.getServer() != null)
            return "local:" + mc.getServer().getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize();
        var server = mc.getCurrentServerEntry();
        return server == null ? "" : "server:" + server.address.strip().toLowerCase(Locale.ROOT);
    }

    public static String dimension() {
        return mc.world == null ? "" : mc.world.getRegistryKey().getValue().toString();
    }

    /** Re-read the points on the next frame (after adding / removing one). */
    public void refresh() {
        activeScope = "";
        readError = false;
    }

    public void openManager() {
        if (mc.player == null || scope().isEmpty()) {
            if (mc.player != null) mc.player.sendMessage(Text.literal("Waypoints: join a world first."), false);
            return;
        }
        mc.setScreen(new WaypointScreen(this, mc.currentScreen));
    }

    @Override
    public void onEnable() {
        refresh();
    }

    @Override
    public void onDisable() {
        visible = List.of();
        activeScope = "";
    }

    @Override
    public void onUpdate() {
        boolean down = mc.currentScreen == null && isKeyPressed(addKey);
        if (down && !keyWasDown) openManager();
        keyWasDown = down;
    }

    @Override
    public void onRender2D(DrawContext context) {
        if (fullNullCheck()) {
            visible = List.of();
            activeScope = "";
            return;
        }
        String scope = scope(), dimension = dimension();
        if (scope.isEmpty()) return;
        if (!scope.equals(activeScope) || !dimension.equals(activeDimension)) {
            activeScope = scope;
            activeDimension = dimension;
            appearedAt = System.nanoTime();
            try {
                visible = WaypointStore.INSTANCE.list(scope, dimension);
            } catch (IOException failure) {
                visible = List.of();
                if (!readError) mc.player.sendMessage(Text.literal("Waypoints: could not read saved points."), false);
                readError = true;
            }
        }

        List<Marker> markers = new ArrayList<>();
        for (WaypointStore.Point p : visible)
            if (p.visible()) markers.add(new Marker(new Vec3d(p.x(), p.y(), p.z()), p.name(), new Color(p.color(), true)));
        if (legacy.getValue()) addCommandPoints(markers);

        float tickDelta = mc.getRenderTickCounter().getTickProgress(true);
        Vec3d eye = mc.player.getLerpedPos(tickDelta);
        // near markers last, so distant labels never cover the closest destination
        markers.sort(Comparator.comparingDouble((Marker m) -> eye.squaredDistanceTo(m.pos())).reversed());
        for (Marker m : markers) draw(context, m.pos(), m.name(), m.color(), eye);
    }

    /** Points made with the old ".waypoint add" command, so they do not vanish with the old module. */
    private void addCommandPoints(List<Marker> list) {
        String dimPath = mc.world.getRegistryKey().getValue().getPath();
        for (WayPointManager.WayPoint wp : Managers.WAYPOINT.getWayPoints()) {
            if (wp.getName() == null || !dimPath.equals(wp.getDimension())) continue;
            boolean sp = mc.isInSingleplayer();
            if (sp != wp.getServer().equals("SinglePlayer")) continue;
            if (!sp && (mc.getNetworkHandler().getServerInfo() == null
                    || !mc.getNetworkHandler().getServerInfo().address.contains(wp.getServer()))) continue;
            list.add(new Marker(new Vec3d(wp.getX(), wp.getY(), wp.getZ()), wp.getName(), new Color(0xFF8AB4FF, true)));
        }
    }

    private record Marker(Vec3d pos, String name, Color color) {
    }

    private void draw(DrawContext context, Vec3d position, String name, Color accent, Vec3d eye) {
        Vec3d projected = Render3DEngine.worldSpaceToScreenSpace(position);
        if (projected.z <= 0 || projected.z >= 1) return; // behind the camera
        float sw = mc.getWindow().getScaledWidth(), sh = mc.getWindow().getScaledHeight();
        float sx = (float) projected.x, sy = (float) projected.y;
        if (sx < 0 || sx > sw || sy < 0 || sy > sh) return;

        double meters = eye.distanceTo(position);
        // shrink with distance around the projected spot, keeping a readable lower bound (BK's curve)
        float s = (float) (0.45 + 0.25 / (1 + meters / 40.0)) * 2f * scale.getValue();
        sx /= s;
        sy /= s;
        sw /= s;
        sh /= s;

        float alpha = MathHelper.clamp((System.nanoTime() - appearedAt) / 280_000_000.0F, 0, 1);
        alpha = 1 - (1 - alpha) * (1 - alpha) * (1 - alpha);
        String distance = Math.round(meters) + " m";
        var titleFont = FontRenderers.sf_bold_mini;
        var distanceFont = FontRenderers.sf_medium_mini;
        float width = Math.min(Math.min(160, sw - 10), Math.max(80, 49 + Math.max(titleFont.getStringWidth(name), distanceFont.getStringWidth(distance))));
        float x = MathHelper.clamp(sx - width / 2, 5, Math.max(5, sw - width - 5));
        float y = MathHelper.clamp(sy - 54 + 5 * (1 - alpha), 5, Math.max(5, sh - 43));

        context.getMatrices().pushMatrix();
        try {
            context.getMatrices().scale(s, s);
            if (line.getValue())
                Render2DEngine.thickLine(context, x + width / 2, y + 38, sx, sy, 0.8f, alpha(accent, 85 * alpha));
            Render2DEngine.drawLiquidGlass(context, x, y, width, 38, 11, alpha);
            Render2DEngine.drawRoundSmooth(context, x, y, width, 38, 11, new Color(16, 20, 27, Math.round(145 * alpha)));
            Render2DEngine.drawRoundSmooth(context, x + 8, y + 8, 22, 22, 8, alpha(accent, 28 * alpha));
            ring(context, x + 19, y + 19, 5, accent, 235 * alpha);
            Render2DEngine.drawRoundSmooth(context, x + 17.5f, y + 17.5f, 3, 3, 1.5f, alpha(accent, 255 * alpha));
            String shown = name;
            while (shown.length() > 1 && titleFont.getStringWidth(shown) > width - 47) shown = shown.substring(0, shown.length() - 1);
            if (!shown.equals(name)) shown = shown.substring(0, Math.max(1, shown.length() - 1)) + "...";
            titleFont.drawString(context, shown, x + 38, y + 9, alpha(Color.WHITE, 245 * alpha));
            distanceFont.drawString(context, distance, x + 38, y + 23, alpha(Color.WHITE, 165 * alpha));
            ring(context, sx, sy, 4, accent, 210 * alpha);
            Render2DEngine.drawRoundSmooth(context, sx - 1.5f, sy - 1.5f, 3, 3, 1.5f, alpha(accent, 255 * alpha));
        } finally {
            context.getMatrices().popMatrix();
        }
    }

    /** BK's progress ring: 80% of a circle around the centre. */
    private static void ring(DrawContext context, float cx, float cy, float radius, Color accent, float a) {
        Color c = alpha(accent, a);
        Render2DEngine.drawArc(context, cx - radius, cy - radius, radius * 2, radius * 2, radius, 0.8f, 0f, 288f, c, c);
    }

    private static Color alpha(Color c, float a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), MathHelper.clamp(Math.round(a), 0, 255));
    }

    @Override
    public String getDisplayInfo() {
        return visible.isEmpty() ? null : String.valueOf(visible.size());
    }
}
