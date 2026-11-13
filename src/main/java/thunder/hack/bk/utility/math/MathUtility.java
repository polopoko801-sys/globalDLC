package thunder.hack.bk.utility.math;

public final class MathUtility {
    private MathUtility() {
    }

    public static float interpolate(float from, float to, float amount) {
        return from + (to - from) * amount;
    }

    public static double interpolate(double from, double to, double amount) {
        return from + (to - from) * amount;
    }
}
