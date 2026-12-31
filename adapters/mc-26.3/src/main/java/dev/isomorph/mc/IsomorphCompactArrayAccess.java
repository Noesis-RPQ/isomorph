package dev.isomorph.mc;

public interface IsomorphCompactArrayAccess {
    void isomorph$setLogicalSize(int size);
    int isomorph$capacity();
    float[] isomorph$contents();
    boolean isomorph$isScratch();
    Object isomorph$getVoronoi();
    void isomorph$setVoronoi(Object cert);
}
