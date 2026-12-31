package dev.isomorph.mc;

public final class IsomorphModules {
    public static final boolean REPLACED = loaded("sodium") || loaded("iris") || loaded("vulkanmod")
            || loaded("nvidium") || loaded("voxy") || loaded("embeddium");
    public static final boolean MICRON = loaded("micron");
    public static final boolean IMMEDIATE = loaded("immediatelyfast");
    public static final boolean GUI = enabled("gui");
    public static final boolean ENTITIES = enabled("entities");
    public static final boolean LIGHT = enabled("light");
    public static final boolean PARTICLES = enabled("particles");
    public static final boolean BITSTORAGE = enabled("bitstorage");
    public static final boolean TEXT = enabled("text");
    public static final boolean BLAZE3D = !loaded("vulkanmod") && enabled("blaze3d");

    private IsomorphModules() {}

    private static boolean loaded(String id) { return IsomorphPlatform.isModLoaded(id); }
    private static boolean enabled(String name) {
        return Boolean.parseBoolean(System.getProperty("isomorph.module." + name, "true"));
    }
}
