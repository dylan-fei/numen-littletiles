package team.creative.littletiles;

/**
 * Offline test fixture only. LittleGrid.configure reads this logger on startup.
 * The full mod bootstrap creates NeoForge network channels before ModList exists
 * in a standalone JVM. The grid, selections, shapes and boxes use the actual JAR.
 */
public final class LittleTiles {
    public static final org.apache.logging.log4j.Logger LOGGER =
        org.apache.logging.log4j.LogManager.getLogger("LittleGridTest");
}
