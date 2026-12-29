package bridge;

/** Numeric bounds shared by the Java 17 and Java 21 targets. */
final class Numbers {
    private Numbers() {}
    static double clamp(double value,double min,double max) { return Math.max(min,Math.min(value,max)); }
    static int clamp(int value,int min,int max) { return Math.max(min,Math.min(value,max)); }
}
