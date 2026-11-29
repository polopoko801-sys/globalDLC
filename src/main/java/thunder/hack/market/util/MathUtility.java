package thunder.hack.market.util;

/**
 * Trygonometria i interpolacja w tej samej postaci, w jakiej używał ich BK (tablica sin/cos
 * zamiast wywołań Math), żeby przeniesione efekty liczyły te same wartości.
 */
public final class MathUtility {
    private static final int TABLE_SIZE = 65536;
    private static final double[] TRIG_TABLE = new double[TABLE_SIZE];

    static {
        for (int i = 0; i < TABLE_SIZE; i++) {
            TRIG_TABLE[i] = Math.sin(i * Math.PI * 2 / TABLE_SIZE);
        }
    }

    public static double sin(double radians) {
        int index = (int) (radians * 10430.378350470453) & 65535;
        return TRIG_TABLE[index];
    }

    public static double cos(double radians) {
        int index = (int) (radians * 10430.378350470453 + 16384.0) & 65535;
        return TRIG_TABLE[index];
    }

    public static float random(double min, double max) {
        return (float) (min + (max - min) * Math.random());
    }

    public static double cubicBezier(double t, double p0, double p1, double p2, double p3) {
        return Math.pow(1.0 - t, 3.0) * p0 + 3.0 * t * Math.pow(1.0 - t, 2.0) * p1
                + 3.0 * Math.pow(t, 2.0) * (1.0 - t) * p2 + Math.pow(t, 3.0) * p3;
    }

    public static float interpolate(double oldValue, double newValue, double interpolationValue) {
        return (float) (oldValue + (newValue - oldValue) * interpolationValue);
    }

    public static float angleDifference(float angle1, float angle2) {
        float diff = (angle1 - angle2) % 360.0F;
        if (diff < -180.0F) diff += 360.0F;
        if (diff > 180.0F) diff -= 360.0F;
        return diff;
    }

    public static int levenshtein(String a, String b) {
        int[] costs = new int[b.length() + 1];
        for (int j = 0; j < costs.length; j++) costs[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            costs[0] = i;
            int nw = i - 1;
            for (int j = 1; j <= b.length(); j++) {
                int cj = Math.min(1 + Math.min(costs[j], costs[j - 1]),
                        a.charAt(i - 1) == b.charAt(j - 1) ? nw : nw + 1);
                nw = costs[j];
                costs[j] = cj;
            }
        }
        return costs[b.length()];
    }

    private MathUtility() {
    }
}
