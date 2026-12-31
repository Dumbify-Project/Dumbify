package android.app.role;

import android.os.UserHandle;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Only for compiling outside the Android tree. The phone uses its own copy. */
public final class RoleManager {
    public static final String ROLE_HOME = "android.app.role.HOME";
    public void addRoleHolderAsUser(String role, String app, int flags, UserHandle user, Executor on, Consumer<Boolean> done) { throw new UnsupportedOperationException(); }
}
