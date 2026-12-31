package dev.isomorph.mc;

import java.lang.reflect.Method;

public final class IsomorphPlatform {
    private static final int LOADER_UNKNOWN = 0;
    private static final int LOADER_FABRIC = 1;
    private static final int LOADER_NEOFORGE = 2;

    private static volatile int loaderKind = LOADER_UNKNOWN;
    private static Object fabricLoader;
    private static Method fabricIsLoaded;
    private static Method neoModListGet;
    private static Method neoModListIsLoaded;
    private static Method neoLoadingGet;
    private static Method neoLoadingGetModFile;

    private IsomorphPlatform() {}

    public static boolean isModLoaded(String id) {
        if (id == null || id.isEmpty()) return false;
        int kind = loaderKind;
        if (kind == LOADER_UNKNOWN) {
            kind = detect();
        }
        try {
            if (kind == LOADER_FABRIC) {
                return (boolean) fabricIsLoaded.invoke(fabricLoader, id);
            }
            if (kind == LOADER_NEOFORGE) {
                if (neoModListGet != null) {
                    Object ml = neoModListGet.invoke(null);
                    if (ml != null) {
                        return (boolean) neoModListIsLoaded.invoke(ml, id);
                    }
                }
                if (neoLoadingGet != null) {
                    Object lml = neoLoadingGet.invoke(null);
                    if (lml != null) {
                        return neoLoadingGetModFile.invoke(lml, id) != null;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static String loaderName() {
        int kind = loaderKind;
        if (kind == LOADER_UNKNOWN) kind = detect();
        return switch (kind) {
            case LOADER_FABRIC -> "fabric";
            case LOADER_NEOFORGE -> "neoforge";
            default -> "unknown";
        };
    }

    private static synchronized int detect() {
        if (loaderKind != LOADER_UNKNOWN) return loaderKind;
        ClassLoader cl = IsomorphPlatform.class.getClassLoader();
        try {
            Class<?> flCls = Class.forName("net.fabricmc.loader.api.FabricLoader", false, cl);
            fabricLoader = flCls.getMethod("getInstance").invoke(null);
            fabricIsLoaded = flCls.getMethod("isModLoaded", String.class);
            loaderKind = LOADER_FABRIC;
            return LOADER_FABRIC;
        } catch (Throwable ignored) {
        }
        try {
            Class<?> mlCls = Class.forName("net.neoforged.fml.ModList", false, cl);
            neoModListGet = mlCls.getMethod("get");
            neoModListIsLoaded = mlCls.getMethod("isLoaded", String.class);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> lmlCls = Class.forName("net.neoforged.fml.loading.LoadingModList", false, cl);
            neoLoadingGet = lmlCls.getMethod("get");
            neoLoadingGetModFile = lmlCls.getMethod("getModFileById", String.class);
        } catch (Throwable ignored) {
        }
        if (neoModListGet != null || neoLoadingGet != null) {
            loaderKind = LOADER_NEOFORGE;
            return LOADER_NEOFORGE;
        }
        return LOADER_UNKNOWN;
    }
}
