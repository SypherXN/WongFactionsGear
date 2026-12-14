package dev.sypherxn.customenchantments.paper.support.claim.plotsquared;

import dev.sypherxn.customenchantments.paper.api.constants.Support;
import com.ryderbelserion.fusion.core.api.registry.mods.objects.Mod;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class PlotSquaredImpl extends Mod {

    public PlotSquaredImpl() {
        super(Support.plotsquared);
    }

    @Override
    public Mod init() {
        if (isEnabled()) {
            new PlotSquaredSupport().init();
        }

        return this;
    }
}