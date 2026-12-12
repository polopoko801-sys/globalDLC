import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.OutputStream;
import java.util.stream.IntStream;

/**
 * Renders the wallpaper clips the client ships with, natively - no stock footage, so the resolution is whatever
 * the renderer is asked for instead of whatever a stock site happened to upload.
 *
 * <p>Two families:
 * <ul>
 *   <li><b>blackhole</b> - a Schwarzschild black hole: the accretion disk, the lensed arcs above and below it
 *       and a star field. Light paths are integrated with the standard photon-orbit approximation
 *       ({@code a = -1.5 h^2 r / |r|^5}), so the ring, the secondary image of the disk and the shadow are all
 *       the actual geometry rather than a painted glow.</li>
 *   <li><b>plasma</b> - flowing silk, computed per pixel from warped sine fields. Every animating term is a
 *       {@code sin(2*pi*t + phase)} of the loop parameter, so the clip loops without a seam.</li>
 * </ul>
 *
 * <p>Frames are piped straight into ffmpeg as raw RGB; nothing is written to disk in between.
 *
 * <pre>
 *   java tools/SceneGen.java blackhole gold  out.mp4
 *   java tools/SceneGen.java plasma    rose  out.mp4
 *   java tools/SceneGen.java still     blackhole gold 0.25 preview.png
 * </pre>
 */
public final class SceneGen {
    static final int W = 2560, H = 1440, FPS = 30, SECONDS = 3;
    static final int FRAMES = FPS * SECONDS;
    private static final double TAU = Math.PI * 2.0;

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("usage: SceneGen <blackhole|plasma> <variant> <out.mp4>");
            System.out.println("       SceneGen still <scene> <variant> <0..1> <out.png>");
            return;
        }
        String mode = args[0];

        if (mode.equals("still")) {
            String scene = args[1], variant = args[2];
            double at = Double.parseDouble(args[3]);
            Scene s = create(scene, variant);
            byte[] rgb = new byte[W * H * 3];
            s.render(at, rgb);
            BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < H; y++)
                for (int x = 0; x < W; x++) {
                    int i = (y * W + x) * 3;
                    img.setRGB(x, y, ((rgb[i] & 0xff) << 16) | ((rgb[i + 1] & 0xff) << 8) | (rgb[i + 2] & 0xff));
                }
            ImageIO.write(img, "png", new File(args[4]));
            System.out.println("wrote " + args[4]);
            return;
        }

        Scene scene = create(args[0], args[1]);
        File out = new File(args[2]);
        Process ffmpeg = new ProcessBuilder(
                ffmpeg(), "-y", "-v", "error",
                "-f", "rawvideo", "-pixel_format", "rgb24",
                "-video_size", W + "x" + H, "-framerate", String.valueOf(FPS),
                "-i", "pipe:0",
                "-c:v", "libx264", "-preset", "slow", "-crf", "16",
                "-profile:v", "high", "-pix_fmt", "yuv420p",
                "-movflags", "+faststart", out.getAbsolutePath())
                .redirectErrorStream(true)
                .start();

        Thread drain = new Thread(() -> {
            try (var in = ffmpeg.getInputStream()) {
                in.transferTo(OutputStream.nullOutputStream());
            } catch (Exception ignored) {
            }
        });
        drain.setDaemon(true);
        drain.start();

        byte[] rgb = new byte[W * H * 3];
        try (OutputStream stdin = ffmpeg.getOutputStream()) {
            long start = System.currentTimeMillis();
            for (int f = 0; f < FRAMES; f++) {
                scene.render((double) f / FRAMES, rgb);
                stdin.write(rgb);
                if (f % 15 == 0) {
                    long ms = System.currentTimeMillis() - start;
                    System.out.printf("%s frame %d/%d  %.1fs%n", args[1], f, FRAMES, ms / 1000.0);
                }
            }
        }
        int code = ffmpeg.waitFor();
        System.out.println((code == 0 ? "done " : "ffmpeg failed (" + code + ") ") + out);
    }

    private static String ffmpeg() {
        String local = System.getenv("FFMPEG");
        return local != null && !local.isBlank() ? local : "ffmpeg";
    }

    private static Scene create(String scene, String variant) {
        return switch (scene) {
            case "blackhole" -> new BlackHole(variant);
            case "plasma" -> new Plasma(variant);
            default -> throw new IllegalArgumentException("unknown scene " + scene);
        };
    }

    interface Scene {
        void render(double t, byte[] rgb);
    }

    /* ================================================================== */
    /* Black hole                                                          */
    /* ================================================================== */

    static final class BlackHole implements Scene {
        /** Gold like the film, ice blue, and a violet one - three moods of the same object. */
        final double[] innerColor, midColor, outerColor;
        final double camDist, elevation, fov, diskInner, diskOuter, spin, exposure;
        final double starBrightness;
        final String variant;
        /**
         * How many identical sectors the disk texture has. This is what makes a one-way rotation loop: after
         * a turn of 360/symmetry degrees the pattern is exactly the one it started with, so the last frame
         * flows into the first without reversing direction.
         */
        final int symmetry = 4;

        BlackHole(String variant) {
            this.variant = variant;
            switch (variant) {
                case "ice" -> {
                    innerColor = new double[]{1.00, 0.98, 0.95};
                    midColor = new double[]{0.55, 0.80, 1.00};
                    outerColor = new double[]{0.16, 0.30, 0.85};
                    camDist = 15.5;
                    elevation = 0.13;
                    fov = 0.62;
                    diskInner = 2.55;
                    diskOuter = 10.5;
                    spin = 1;
                    exposure = 1.15;
                    starBrightness = 1.15;
                }
                case "violet" -> {
                    innerColor = new double[]{1.00, 0.93, 1.00};
                    midColor = new double[]{0.85, 0.35, 0.95};
                    outerColor = new double[]{0.30, 0.08, 0.55};
                    camDist = 13.5;
                    elevation = 0.23;
                    fov = 0.70;
                    diskInner = 2.6;
                    diskOuter = 12.0;
                    spin = 1;
                    exposure = 1.25;
                    starBrightness = 0.9;
                }
                default -> { // gold
                    innerColor = new double[]{1.00, 0.97, 0.88};
                    midColor = new double[]{1.00, 0.62, 0.18};
                    outerColor = new double[]{0.55, 0.16, 0.02};
                    camDist = 16.0;
                    elevation = 0.10;
                    fov = 0.60;
                    diskInner = 2.5;
                    diskOuter = 10.0;
                    spin = 1;
                    exposure = 1.15;
                    starBrightness = 1.0;
                }
            }
        }

        @Override
        public void render(double t, byte[] rgb) {
            // Camera fixed: a pendulum would look like the black hole changing direction every loop, which is
            // the one thing this must not do. The disk turns, the observer does not.
            double azimuth = 0;
            double[] cam = {
                    camDist * Math.cos(elevation) * Math.sin(azimuth),
                    camDist * Math.sin(elevation),
                    camDist * Math.cos(elevation) * Math.cos(azimuth)
            };
            double[] fwd = norm(new double[]{-cam[0], -cam[1], -cam[2]});
            double[] right = norm(cross(fwd, new double[]{0, 1, 0}));
            double[] up = cross(right, fwd);
            double tanFov = Math.tan(fov / 2.0);
            double aspect = (double) W / H;
            // One quarter turn per loop, and the texture repeats every quarter turn - so the motion is always
            // forward and the seam is invisible.
            double rot = TAU * spin * t / symmetry;

            IntStream.range(0, H).parallel().forEach(y -> {
                double ndcY = 1.0 - 2.0 * (y + 0.5) / H;
                for (int x = 0; x < W; x++) {
                    double ndcX = 2.0 * (x + 0.5) / W - 1.0;
                    double[] dir = norm(new double[]{
                            fwd[0] + right[0] * ndcX * tanFov * aspect + up[0] * ndcY * tanFov,
                            fwd[1] + right[1] * ndcX * tanFov * aspect + up[1] * ndcY * tanFov,
                            fwd[2] + right[2] * ndcX * tanFov * aspect + up[2] * ndcY * tanFov
                    });
                    double[] c = trace(cam, dir, rot);
                    int i = (y * W + x) * 3;
                    rgb[i] = clamp8(c[0]);
                    rgb[i + 1] = clamp8(c[1]);
                    rgb[i + 2] = clamp8(c[2]);
                }
            });
        }

        private double[] trace(double[] cam, double[] dir, double rot) {
            double[] p = cam.clone();
            double[] d = dir.clone();
            double[] h = cross(p, d);
            double h2 = dot(h, h);
            double[] color = new double[3];
            double[] prev = p.clone();

            for (int step = 0; step < 220; step++) {
                double r2 = dot(p, p);
                double r = Math.sqrt(r2);
                if (r < 1.0) break;                       // inside the horizon: nothing comes back
                if (r > 26.0 && dot(p, d) > 0.0) {        // escaped: sky
                    double[] sky = sky(d);
                    color[0] += sky[0];
                    color[1] += sky[1];
                    color[2] += sky[2];
                    break;
                }

                // Step grows with distance: fine near the photon sphere, coarse once the ray is on its way out,
                // which is what lets it actually leave the scene inside the step budget.
                double dt = 0.05 * Math.min(7.0, Math.max(0.35, r * 0.55));
                double k = -1.5 * h2 / (r2 * r2 * r);
                double[] acc = {p[0] * k, p[1] * k, p[2] * k};

                prev[0] = p[0];
                prev[1] = p[1];
                prev[2] = p[2];
                d[0] += acc[0] * dt;
                d[1] += acc[1] * dt;
                d[2] += acc[2] * dt;
                p[0] += d[0] * dt;
                p[1] += d[1] * dt;
                p[2] += d[2] * dt;

                if (prev[1] * p[1] < 0.0) {
                    double u = prev[1] / (prev[1] - p[1]);
                    double ix = prev[0] + (p[0] - prev[0]) * u;
                    double iz = prev[2] + (p[2] - prev[2]) * u;
                    double rr = Math.hypot(ix, iz);
                    if (rr > diskInner && rr < diskOuter) {
                        double[] e = disk(rr, Math.atan2(iz, ix), rot, norm(d));
                        color[0] += e[0];
                        color[1] += e[1];
                        color[2] += e[2];
                    }
                }
            }

            return finish(color);
        }

        /** One crossing of the disk: surface brightness, turbulence, Doppler beaming and redshift. */
        private double[] disk(double r, double ang, double rot, double[] dir) {
            double a = ang + rot;
            // The texture is sampled in the four-fold frame: cos(4a) makes a quarter turn land on the same
            // pattern, which is what lets the clip loop in one direction instead of playing there and back.
            double ca = Math.cos(a * symmetry), sa = Math.sin(a * symmetry);

            // Texture in a frame that rotates with the disk; four octaves of value noise, periodic in angle.
            double n = 0.46 * noise(ca * 1.6 + 7.0, sa * 1.6 + 3.0, r * 1.15)
                    + 0.30 * noise(ca * 4.0 + 1.0, sa * 4.0 + 5.0, r * 4.2)
                    + 0.16 * noise(ca * 9.5 + 2.0, sa * 9.5 + 9.0, r * 9.5)
                    + 0.08 * noise(ca * 20.0 + 4.0, sa * 20.0 + 2.0, r * 21.0);
            // fine filaments: the disk is not a smooth sheet, it is gas on slightly different orbits
            double filaments = 0.5 + 0.5 * Math.sin(a * 29.0 * symmetry + n * 9.0 + r * 3.0);
            n = (0.30 + 1.30 * n) * (0.88 + 0.16 * filaments * filaments);

            // Soft edges so the disk fades out instead of ending on a circle.
            double fadeIn = smooth(diskInner, diskInner + 0.55, r);
            double fadeOut = 1.0 - smooth(diskOuter - 2.4, diskOuter, r);
            double radial = Math.pow(diskInner / r, 1.35);
            double bright = fadeIn * fadeOut * radial * n;

            // Keplerian orbital velocity, beaming towards the observer on the approaching side.
            double v = Math.min(0.62, Math.sqrt(0.5 / Math.max(1.2, r - 0.6)));
            // Orbital direction at this point in SPACE, not in the rotating texture: beaming belongs to the
            // geometry, so it must not move with the pattern or the bright side would jump at the loop.
            double[] tangent = {-Math.sin(ang), 0.0, Math.cos(ang)};
            double cos = dot(tangent, dir);
            double beam = Math.pow(1.0 / Math.max(0.25, 1.0 - v * cos), 2.6);
            bright *= beam * 0.55;

            // Gravitational redshift: redder and dimmer close in.
            double shift = Math.sqrt(Math.max(0.0, 1.0 - 1.0 / Math.max(1.0, r)));
            double hot = Math.clamp((diskOuter - r) / (diskOuter - diskInner), 0.0, 1.0);
            hot = Math.pow(hot, 0.75);

            double[] col;
            if (hot > 0.62) col = mix(midColor, innerColor, (hot - 0.62) / 0.38);
            else col = mix(outerColor, midColor, hot / 0.62);

            double redshift = 0.75 + 0.25 * shift;
            return new double[]{
                    col[0] * bright * redshift,
                    col[1] * bright * redshift * (0.92 + 0.08 * shift),
                    col[2] * bright * redshift * (0.82 + 0.18 * shift)
            };
        }

        /** Stars and a faint nebula behind the lensed sky. */
        private double[] sky(double[] d) {
            double theta = Math.atan2(d[2], d[0]);
            double phi = Math.asin(Math.clamp(d[1], -1.0, 1.0));
            double u = (theta / TAU + 0.5) * 260.0;
            double v = (phi / Math.PI + 0.5) * 130.0;

            int cu = (int) Math.floor(u), cv = (int) Math.floor(v);
            double best = 0.0;
            double tint = 0.0;
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    double h1 = hash(cu + dx, cv + dy, 11);
                    double h2 = hash(cu + dx, cv + dy, 37);
                    double h3 = hash(cu + dx, cv + dy, 71);
                    if (h3 < 0.985) continue;
                    double px = cu + dx + h1, py = cv + dy + h2;
                    double dist = (u - px) * (u - px) + (v - py) * (v - py);
                    double s = Math.exp(-dist * 34.0) * Math.pow(h3, 10.0) * 0.9;
                    if (s > best) {
                        best = s;
                        tint = h1;
                    }
                }

            double nebula = 0.55 * noise(d[0] * 2.2, d[1] * 2.2, d[2] * 2.2)
                    + 0.45 * noise(d[0] * 6.5 + 3.0, d[1] * 6.5, d[2] * 6.5 + 1.0);
            nebula = Math.pow(nebula, 3.2) * 0.10;

            double warm = 0.75 + 0.5 * tint;
            return new double[]{
                    (best * starBrightness + nebula * 0.8) * (0.85 + 0.3 * warm),
                    (best * starBrightness + nebula * 0.85) * 1.0,
                    (best * starBrightness + nebula) * (1.1 - 0.2 * warm)
            };
        }

        /** Exposure, a filmic shoulder and gamma - the disk should clip to white only in its hottest core. */
        private double[] finish(double[] c) {
            double[] out = new double[3];
            for (int i = 0; i < 3; i++) {
                double x = c[i] * exposure;
                x = (x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14);
                out[i] = Math.pow(Math.clamp(x, 0.0, 1.0), 1.0 / 2.2);
            }
            return out;
        }
    }

    /* ================================================================== */
    /* Plasma                                                              */
    /* ================================================================== */

    static final class Plasma implements Scene {
        final boolean light;
        final double[] c1, c2, c3;
        final double scale, speed;

        Plasma(String variant) {
            if (variant.equals("azure")) {
                light = false;
                c1 = new double[]{0.05, 0.20, 0.85};
                c2 = new double[]{0.35, 0.80, 1.00};
                c3 = new double[]{0.75, 0.30, 0.95};
                scale = 1.0;
                speed = 1.0;
            } else { // rose: the glossy pink/orange silk
                light = true;
                c1 = new double[]{1.00, 0.20, 0.55};
                c2 = new double[]{1.00, 0.55, 0.10};
                c3 = new double[]{0.65, 0.05, 0.55};
                scale = 1.05;
                speed = 1.0;
            }
        }

        @Override
        public void render(double t, byte[] rgb) {
            double aspect = (double) W / H;
            double phase = TAU * speed * t;
            IntStream.range(0, H).parallel().forEach(y -> {
                double ny = 1.0 - 2.0 * (y + 0.5) / H;
                for (int x = 0; x < W; x++) {
                    double nx = (2.0 * (x + 0.5) / W - 1.0) * aspect;
                    double[] c = shade(nx * scale, ny * scale, phase, x, y);
                    int i = (y * W + x) * 3;
                    rgb[i] = clamp8(c[0]);
                    rgb[i + 1] = clamp8(c[1]);
                    rgb[i + 2] = clamp8(c[2]);
                }
            });
        }

        private double[] shade(double x, double y, double phase, int px, int py) {
            // Domain warp: the sheets are drawn in curved coordinates, which is what turns straight stripes into
            // the sweeping folds of fabric. Every time term is a sine of the loop phase, so the last frame flows
            // into the first instead of cutting.
            double wx = x + 0.80 * Math.sin(1.10 * y + phase + 0.45 * Math.sin(phase * 2.0 + 1.30 * x))
                    + 0.38 * Math.sin(2.20 * y - phase * 2.0)
                    + 0.16 * Math.sin(4.10 * y + 1.7 * x + phase * 3.0);
            double wy = y + 0.80 * Math.cos(1.00 * x - phase + 0.45 * Math.cos(phase * 2.0 + 1.15 * y))
                    + 0.38 * Math.cos(2.05 * x + phase * 2.0)
                    + 0.16 * Math.sin(3.80 * x - 1.4 * y - phase * 3.0);
            double warp = 0.62 * Math.sin(phase + 0.95 * y + 0.55 * Math.sin(phase * 2.0 + 0.85 * x))
                    + 0.38 * Math.cos(phase * 2.0 + 1.25 * x - 0.65 * Math.sin(phase + 1.15 * y));

            // Three overlapping sheets of silk, each with its own direction, speed and colour. They stack the
            // way ink does - each one only hides part of what is under it - which is what gives the folds
            // their translucency instead of looking like three separate blobs.
            double[][] palette = {c1, c2, c3};
            double[] dirX = {1.35, -0.85, 1.70};
            double[] dirY = {0.95, 1.60, -1.20};
            double[] offset = {0.0, 1.9, 3.4};
            double[] speed = {1, 2, 3};
            double[] weight = {1.0, 0.78, 0.62};

            double transmittance = 1.0;
            double mass = 0.0;
            double folds = 0.0;
            double[] tone = new double[3];

            for (int s = 0; s < 3; s++) {
                double v = dirX[s] * wx + dirY[s] * wy + 0.85 * warp + offset[s];
                double wave = Math.sin(v + phase * speed[s]);
                // A broad band with soft shoulders: fabric, not a line.
                double cover = Math.pow(Math.clamp((wave + 0.30) / 1.30, 0.0, 1.0), 2.4) * weight[s];
                // Threads running through the sheet: what makes it read as silk rather than as fog.
                double threads = 0.5 + 0.5 * Math.sin(v * 6.5 + 2.4 * warp + phase * speed[s] * 1.0);
                cover *= 0.72 + 0.28 * Math.pow(threads, 3.0);
                // A faint vein rides the crest of each sheet - a highlight in the fabric, not a drawn line.
                double vein = Math.pow(Math.max(0.0, Math.sin(v * 9.0 + phase * speed[s] * 1.0 + 2.0 * warp)), 5.0);
                cover += 0.05 * vein * weight[s];
                cover = Math.clamp(cover, 0.0, 1.0);

                // Each sheet shifts through the palette along its length, so a single ribbon runs pink into
                // orange into magenta instead of holding one flat colour.
                double slide = 0.5 + 0.5 * Math.sin(0.62 * wx - 0.44 * wy + phase * (s + 1));
                double[] sheetTone = mix(palette[s], palette[(s + 1) % 3], slide * 0.65);

                tone[0] += sheetTone[0] * cover;
                tone[1] += sheetTone[1] * cover;
                tone[2] += sheetTone[2] * cover;
                mass += cover;
                // The crest of a sheet catches the light: a crease, brighter than the sheet around it.
                folds += Math.pow(cover, 4.0);
                transmittance *= 1.0 - cover * 0.92;
            }

            double ink = 1.0 - transmittance;
            if (mass > 1e-6) {
                tone[0] /= mass;
                tone[1] /= mass;
                tone[2] /= mass;
            }

            double[] col = new double[3];
            if (light) {
                // White paper: the sheets tint it and the creases lift back towards white.
                double density = smooth(0.0, 0.88, ink);
                for (int i = 0; i < 3; i++) col[i] = 1.0 - (1.0 - tone[i]) * density;
                double sheen = Math.clamp(folds * 0.40, 0.0, 0.65);
                for (int i = 0; i < 3; i++) col[i] += (1.0 - col[i]) * sheen;

                double vig = 1.0 - 0.10 * (px / (double) W - 0.5) * (px / (double) W - 0.5)
                        - 0.10 * (py / (double) H - 0.5) * (py / (double) H - 0.5);
                for (int i = 0; i < 3; i++) col[i] *= vig;
            } else {
                // Dark ground: the sheets glow, brightest along their creases.
                double glow = 0.55 * ink + 1.30 * folds;
                for (int i = 0; i < 3; i++) col[i] = tone[i] * glow;
                col[0] += 0.010;
                col[1] += 0.008;
                col[2] += 0.035 + 0.30 * folds;
            }

            // 8-bit dither: without it the wide soft gradients band badly on a screen
            double dither = (hash(px, py, 5) - 0.5) / 255.0;
            for (int i = 0; i < 3; i++) col[i] += dither;
            return col;
        }
    }

    /* ================================================================== */
    /* Math                                                                */
    /* ================================================================== */

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double[] norm(double[] a) {
        double l = Math.sqrt(dot(a, a));
        if (l < 1e-9) return new double[]{0, 0, 1};
        return new double[]{a[0] / l, a[1] / l, a[2] / l};
    }

    private static double[] mix(double[] a, double[] b, double k) {
        double t = Math.clamp(k, 0.0, 1.0);
        return new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
    }

    private static double smooth(double edge0, double edge1, double x) {
        double t = Math.clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static byte clamp8(double v) {
        return (byte) Math.clamp(Math.round(v * 255.0), 0, 255);
    }

    /** Deterministic 0..1 hash, used for stars and dither - never for the look of a shape. */
    private static double hash(int x, int y, int salt) {
        double v = Math.sin(x * 127.1 + y * 311.7 + salt * 74.7) * 43758.5453;
        return v - Math.floor(v);
    }

    /** Smooth 3D value noise in 0..1. */
    private static double noise(double x, double y, double z) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y), zi = (int) Math.floor(z);
        double xf = x - xi, yf = y - yi, zf = z - zi;
        double u = xf * xf * (3 - 2 * xf), v = yf * yf * (3 - 2 * yf), w = zf * zf * (3 - 2 * zf);

        double c000 = hash(xi, yi, zi), c100 = hash(xi + 1, yi, zi);
        double c010 = hash(xi, yi + 1, zi), c110 = hash(xi + 1, yi + 1, zi);
        double c001 = hash(xi, yi, zi + 1), c101 = hash(xi + 1, yi, zi + 1);
        double c011 = hash(xi, yi + 1, zi + 1), c111 = hash(xi + 1, yi + 1, zi + 1);

        double x00 = c000 + (c100 - c000) * u, x10 = c010 + (c110 - c010) * u;
        double x01 = c001 + (c101 - c001) * u, x11 = c011 + (c111 - c011) * u;
        double y0 = x00 + (x10 - x00) * v, y1 = x01 + (x11 - x01) * v;
        return y0 + (y1 - y0) * w;
    }
}
