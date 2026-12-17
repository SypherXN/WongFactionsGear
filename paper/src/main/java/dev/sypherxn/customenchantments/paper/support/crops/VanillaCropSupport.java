package dev.sypherxn.customenchantments.paper.support.crops;

import dev.sypherxn.customenchantments.paper.support.api.interfaces.CropSupport;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.type.Farmland;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class VanillaCropSupport extends CropSupport {

    @Override
    public boolean isCropGrown(final BlockState blockState) {
        return blockState.getBlockData() instanceof Ageable age && age.getAge() == age.getMaximumAge();
    }

    @Override
    public void hydrateCrop(final BlockState blockState) {
        if (blockState.getBlockData() instanceof Farmland farmland) {
            final int maximumMoisture = farmland.getMaximumMoisture();

            if (farmland.getMoisture() < maximumMoisture) {
                farmland.setMoisture(maximumMoisture);

                blockState.setBlockData(farmland);
                blockState.update(true);
            }
        }
    }

    @Override
    public void growCrop(final BlockState blockState) {
        if (blockState.getBlockData() instanceof Ageable age) {
            final int maximumAge = age.getMaximumAge();

            if (age.getAge() < maximumAge) {
                age.setAge(maximumAge);

                blockState.setBlockData(age);
                blockState.update(true);
            }
        }
    }
}