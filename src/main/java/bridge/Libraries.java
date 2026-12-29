package bridge;

import com.dwinovo.numen.api.NumenApi;
import java.lang.reflect.*;

/** Numen renamed the grouped registration overload in 0.1.8. Resolve once, independent of loader. */
final class Libraries {
    private static final Method METHOD=find();
    private static Method find() {
        for(String name:new String[]{"library","api"}) {
            try { return NumenApi.class.getMethod(name,String.class,String.class,Class.class); }
            catch(NoSuchMethodException missing) { /* Try the earlier SDK. */ }
        }
        throw new IllegalStateException("Numen lacks grouped Lua registration");
    }
    static void register(NumenApi api,String name,String description,Class<?> functions) {
        try { METHOD.invoke(api,name,description,functions); }
        catch(InvocationTargetException failure) { throw new IllegalStateException("Cannot register "+name,failure.getCause()); }
        catch(IllegalAccessException inaccessible) { throw new IllegalStateException(inaccessible); }
    }
}
