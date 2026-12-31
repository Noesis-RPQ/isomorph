package dev.isomorph.mc;

import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;

public interface ModelPartAccess {
    List<ModelPart.Cube> isomorph$cubes();

    Map<String, ModelPart> isomorph$children();
}
