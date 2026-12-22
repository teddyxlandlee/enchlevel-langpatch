package xland.mcmod.enchlevellangpatch.mixin.stub;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Hook for {@code ForgeI18n} class of Forge 1.13+.
 */
@Pseudo // since at most one target is valid on runtime
@Mixin(targets = {
        "net.minecraftforge.fml.ForgeI18n",         // 1.13.2 - 1.16.5
        "net.minecraftforge.fmllegacy.ForgeI18n",   // 1.17.1
        "net.minecraftforge.common.ForgeI18n",      // 1.18 - Modern

        "net.neoforged.neoforge.common.I18nExtension",  // FancyModLoader  <3.0.23
        "net.neoforged.fml.i18n.FMLTranslations",       // FancyModLoader >=3.0.24, not likely to get patched
})
public abstract class MixinForgeI18n {
}
