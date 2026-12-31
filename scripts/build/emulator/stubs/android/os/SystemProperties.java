package android.os;

/** Only for compiling outside the Android tree. The phone uses its own copy. */
public class SystemProperties {
    public static String get(String key, String def) { throw new UnsupportedOperationException(); }
    public static boolean getBoolean(String key, boolean def) { throw new UnsupportedOperationException(); }
    public static void set(String key, String val) { throw new UnsupportedOperationException(); }
}
