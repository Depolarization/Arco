package g;

import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;

import java.lang.reflect.Method;

public final class GrantAutoStart {
    public static void main(String[] args) throws Exception {
        String pkg = args.length > 0 ? args[0] : "com.gimw.arco";
        int action = args.length > 1 ? Integer.parseInt(args[1]) : 1;
        String authority = "com.lbe.security.miui.permmgr";

        Class<?> amCls = Class.forName("android.app.ActivityManager");
        Method getService = amCls.getMethod("getService");
        Object am = getService.invoke(null);
        Class<?> iamCls = Class.forName("android.app.IActivityManager");

        IBinder token = new android.os.Binder();
        Method getExternal = iamCls.getMethod("getContentProviderExternal",
                String.class, int.class, IBinder.class, String.class);
        Object holder = getExternal.invoke(am, authority, 0, token, "*cmd*");
        if (holder == null) {
            throw new IllegalStateException("holder null");
        }
        Object provider = holder.getClass().getField("provider").get(holder);
        if (provider == null) {
            throw new IllegalStateException("provider null");
        }
        try {
            Bundle b = new Bundle();
            b.putLong("extra_permission", 0x4000L);
            b.putInt("extra_action", action);
            b.putStringArray("extra_package", new String[] { pkg });
            b.putInt("extra_flags", 1);

            String callingPackage = Process.myUid() == 0 ? "root"
                    : Process.myUid() == 2000 ? "com.android.shell" : null;
            Class<?> icpCls = Class.forName("android.content.IContentProvider");
            Method call = icpCls.getMethod("call",
                    String.class, String.class, String.class, String.class, Bundle.class);
            Object result = call.invoke(provider, callingPackage, authority, "6", null, b);
            System.out.println("result=" + result);
        } finally {
            Method remove = iamCls.getMethod("removeContentProviderExternalAsUser",
                    String.class, IBinder.class, int.class);
            remove.invoke(am, authority, token, 0);
        }
    }
}
